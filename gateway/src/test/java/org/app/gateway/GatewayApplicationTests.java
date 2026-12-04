package org.app.gateway;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.support.TestPropertySourceUtils;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@org.springframework.test.context.ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = GatewayApplicationTests.Environment.class)
class GatewayApplicationTests {
    private static final String ISSUER = "https://user.example.test";
    private static final String AUDIENCE = "mobile-and-admin";
    private static final AtomicReference<Captured> userLast = new AtomicReference<>();
    private static final AtomicReference<Captured> accountLast = new AtomicReference<>();
    private static HttpServer userServer;
    private static HttpServer accountServer;
    private static HttpServer transactionServer;
    private static final AtomicReference<Captured> transactionLast = new AtomicReference<>();
    private static KeyPair signingKeys;
    private static Path publicKeyFile;

    @LocalServerPort int gatewayPort;
    private final HttpClient http = HttpClient.newHttpClient();

    static class Environment implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override public void initialize(ConfigurableApplicationContext context) {
            try {
                startUpstreams();
                KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
                generator.initialize(2048);
                signingKeys = generator.generateKeyPair();
                publicKeyFile = Files.createTempFile("gateway-public-test-", ".pem");
                Files.writeString(publicKeyFile, pem("PUBLIC KEY", signingKeys.getPublic().getEncoded()));
                publicKeyFile.toFile().setReadable(false, false);
                publicKeyFile.toFile().setReadable(true, true);
                TestPropertySourceUtils.addInlinedPropertiesToEnvironment(context,
                        "USER_SERVICE_URL=http://127.0.0.1:" + userServer.getAddress().getPort(),
                        "TRANSACTION_SERVICE_URL=http://127.0.0.1:" + transactionServer.getAddress().getPort(),
                        "ACCOUNT_SERVICE_URL=http://127.0.0.1:" + accountServer.getAddress().getPort(),
                        "gateway.security.public-key=file:" + publicKeyFile,
                        "gateway.security.issuer=" + ISSUER,
                        "gateway.security.audience=" + AUDIENCE,
                        "spring.servlet.multipart.max-file-size=10MB",
                        "spring.servlet.multipart.max-request-size=21MB");
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        }
    }

    @BeforeAll static void ensureBackendReset() { userLast.set(null); accountLast.set(null); }

    @AfterAll static void stopUpstreams() throws IOException {
        if (userServer != null) userServer.stop(0);
        if (transactionServer != null) transactionServer.stop(0);
        if (accountServer != null) accountServer.stop(0);
        if (publicKeyFile != null) Files.deleteIfExists(publicKeyFile);
    }

    @Test void stripsExternalPrefixAndPreservesQueryAuthorizationAndBody() throws Exception {
        byte[] body = "{\"amount\":12.50}".getBytes(StandardCharsets.UTF_8);
        String token = signedToken();
        HttpResponse<byte[]> response = send("POST", "/api/transaction/transfers?source=mobile&expand=true", body,
                "application/json", token, true);
        assertEquals(202, response.statusCode());
        Captured captured = transactionLast.get();
        assertEquals("/transfers?source=mobile&expand=true", captured.pathAndQuery());
        assertArrayEquals(body, captured.body());
        assertEquals("Bearer " + token, captured.header("Authorization"));
        assertNull(captured.header("X-User-Id"));
        assertNull(captured.header("X-User-Email"));
        assertNull(captured.header("X-Internal-Token"));
    }

    @Test void routesTransfersAndDocumentsTransaction() throws Exception {
        var token = signedToken();
        assertEquals(401, send("GET","/api/transaction/transfers/id",new byte[0],null,null,false).statusCode());
        assertEquals(202, send("GET","/api/transaction/transfers/id",new byte[0],null,token,true).statusCode());
        assertEquals("/transfers/id",transactionLast.get().pathAndQuery());
        assertEquals("Bearer "+token,transactionLast.get().header("Authorization"));
        assertNull(transactionLast.get().header("X-Internal-Token"));
        assertEquals(403, send("GET","/api/transaction/internal/accounts",new byte[0],null,token,false).statusCode());
        assertEquals(200, send("GET","/openapi/transaction",new byte[0],null,null,false).statusCode());
        assertEquals("/v3/api-docs",transactionLast.get().pathAndQuery());
    }

    @Test void forwardsMultipartWithoutChangingItsPayload() throws Exception {
        String boundary = "e2e-boundary";
        byte[] prefix = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"request\"\r\n\r\n{}\r\n"
                + "--" + boundary + "\r\nContent-Disposition: form-data; name=\"face_video\"; filename=\"sample.mp4\"\r\n"
                + "Content-Type: video/mp4\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1);
        byte[] suffix = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.ISO_8859_1);
        byte[] body = new byte[3 * 1024 * 1024 + prefix.length + suffix.length];
        System.arraycopy(prefix, 0, body, 0, prefix.length);
        java.util.Arrays.fill(body, prefix.length, body.length - suffix.length, (byte) 'v');
        System.arraycopy(suffix, 0, body, body.length - suffix.length, suffix.length);
        var response = send("POST", "/api/user/auth/register/user", body,
                "multipart/form-data; boundary=" + boundary, null, true);
        assertEquals(201, response.statusCode());
        assertEquals("/auth/register/user", userLast.get().pathAndQuery());
        assertArrayEquals(body, userLast.get().body());
        assertTrue(userLast.get().header("Content-Type").startsWith("multipart/form-data"));
        assertTrue(userLast.get().header("Content-Type").contains(boundary));
        assertNull(userLast.get().header("Upgrade"), "HTTP/2 cleartext upgrade must not be sent to the HTTP/1.1 upstream");
        assertNull(userLast.get().header("HTTP2-Settings"), "HTTP/2 settings must not be sent to the HTTP/1.1 upstream");
        assertFalse(userLast.get().header("Connection") != null
                && userLast.get().header("Connection").toLowerCase(java.util.Locale.ROOT).contains("upgrade"));
        assertNull(userLast.get().header("X-User-Id"));
        assertNull(userLast.get().header("X-Internal-Token"));
    }

    @Test void requiresValidJwtOnPrivateRoutesAndForwardsValidBearer() throws Exception {
        assertEquals(401, send("GET", "/api/user/auth/sessions/users", new byte[0], null, null, false).statusCode());
        assertEquals(401, send("GET", "/api/account/accounts/me/summary", new byte[0], null, null, false).statusCode());
        assertEquals(401, send("GET", "/api/account/accounts/me/summary", new byte[0], null, "not-a-jwt", false).statusCode());
        assertEquals(401, send("GET", "/api/account/accounts/me/summary", new byte[0], null,
                signedToken("https://wrong.example.test", AUDIENCE, Instant.now().plusSeconds(300), List.of("users.read")), false).statusCode());
        assertEquals(401, send("GET", "/api/account/accounts/me/summary", new byte[0], null,
                signedToken(ISSUER, "other-audience", Instant.now().plusSeconds(300), List.of("users.read")), false).statusCode());
        assertEquals(401, send("GET", "/api/account/accounts/me/summary", new byte[0], null,
                signedToken(ISSUER, AUDIENCE, Instant.now().minusSeconds(10), List.of("users.read")), false).statusCode());
        String valid = signedToken();
        int signatureStart = valid.lastIndexOf('.') + 1;
        char signatureFirstChar = valid.charAt(signatureStart);
        String invalidSignature = valid.substring(0, signatureStart)
                + (signatureFirstChar == 'A' ? 'B' : 'A') + valid.substring(signatureStart + 1);
        assertEquals(401, send("GET", "/api/account/accounts/me/summary", new byte[0], null, invalidSignature, false).statusCode());
        assertEquals(401, send("GET", "/api/account/accounts/me/summary", new byte[0], null,
                signedToken(ISSUER, AUDIENCE, Instant.now().plusSeconds(300), "users.read"), false).statusCode());
        String token = signedToken();
        var response = send("GET", "/api/account/accounts/me/summary", new byte[0], null, token, true);
        assertEquals(202, response.statusCode());
        assertEquals("Bearer " + token, accountLast.get().header("Authorization"));
    }

    @Test void blocksInternalRoutesEvenForAuthenticatedCallers() throws Exception {
        accountLast.set(null);
        userLast.set(null);
        assertEquals(403, send("PUT", "/api/account/internal/accounts/" + UUID.randomUUID(), new byte[0],
                "application/json", signedToken(), false).statusCode());
        assertEquals(403, send("PUT", "/api/user/internal/accounts/" + UUID.randomUUID(), new byte[0],
                "application/json", signedToken(), false).statusCode());
        assertEquals(403, send("PUT", "/internal/accounts/" + UUID.randomUUID(), new byte[0],
                "application/json", signedToken(), false).statusCode());
        assertNull(accountLast.get());
        assertNull(userLast.get());
    }

    @Test void servesOneSwaggerUiAndBothServiceSpecificationsWithGatewayServers() throws Exception {
        assertEquals(200, send("GET", "/swagger-ui/index.html", new byte[0], null, null, false).statusCode());
        String config = new String(send("GET", "/v3/api-docs/swagger-config", new byte[0], null, null, false).body(), StandardCharsets.UTF_8);
        assertTrue(config.contains("\"name\":\"User Service\""));
        assertTrue(config.contains("\"url\":\"/openapi/user\""));
        assertTrue(config.contains("\"name\":\"Account\""));
        assertTrue(config.contains("\"url\":\"/openapi/transaction\""));
        assertTrue(config.contains("\"url\":\"/openapi/account\""));
        String userSpec = new String(send("GET", "/openapi/user", new byte[0], null, null, false).body(), StandardCharsets.UTF_8);
        String accountSpec = new String(send("GET", "/openapi/account", new byte[0], null, null, false).body(), StandardCharsets.UTF_8);
        assertTrue(userSpec.contains("\"servers\":[{\"url\":\"/api/user\"}]"));
        assertTrue(accountSpec.contains("\"servers\":[{\"url\":\"/api/account\"}]"), accountSpec);
        assertFalse(userSpec.contains("/internal/accounts"));
        assertFalse(accountSpec.contains("/internal/accounts"));
    }

    @Test void docsAliasAndAuthorizationPersistence() throws Exception {
        var docs = send("GET", "/docs", new byte[0], null, null, false);
        assertEquals(302, docs.statusCode());
        assertEquals("/swagger-ui/index.html", docs.headers().firstValue("Location").orElseThrow());
        String config = new String(send("GET", "/v3/api-docs/swagger-config", new byte[0], null, null, false).body(), StandardCharsets.UTF_8);
        assertTrue(config.contains("\"persistAuthorization\":true"));
    }

    @Test void blocksDirectAccountExecutionWithoutCallingUpstream() throws Exception {
        accountLast.set(null);
        assertEquals(403, send("POST", "/api/account/transfers", "{}".getBytes(StandardCharsets.UTF_8),
                "application/json", signedToken(), false).statusCode());
        assertNull(accountLast.get());
    }

    @Test void notificationSendingAndInternalLookupAreNeverPublic() throws Exception {
        assertEquals(403,send("POST","/api/notification/notifications/welcome",new byte[0],null,signedToken(),false).statusCode());
        assertEquals(403,send("GET","/api/user/internal/notifications/recipients/"+UUID.randomUUID(),new byte[0],null,signedToken(),false).statusCode());
    }

    @Test void adminAssetsArePublicWithoutOpeningAdministrativeApis() throws Exception {
        for (String path : java.util.List.of("/admin/", "/admin/css/styles.css", "/admin/js/app.js"))
            assertEquals(200, send("GET",path,new byte[0],null,null,false).statusCode());
        assertEquals(401,send("GET","/api/user/admins/users",new byte[0],null,null,false).statusCode());
        assertEquals(401,send("POST","/api/account/admin/products/"+UUID.randomUUID()+"/credit",new byte[0],null,null,false).statusCode());
    }

    private HttpResponse<byte[]> send(String method, String path, byte[] body, String contentType,
                                     String token, boolean externalHeaders) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + gatewayPort + path))
                .timeout(java.time.Duration.ofSeconds(10));
        if (contentType != null) builder.header("Content-Type", contentType);
        if (token != null) builder.header("Authorization", token.startsWith("Bearer ") ? token : "Bearer " + token);
        if (externalHeaders) builder.header("X-User-Id", "spoofed-user")
                .header("X-User-Email", "spoofed@example.test").header("X-Internal-Token", "spoofed-internal");
        builder.method(method, body.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static String signedToken() throws JOSEException {
        return signedToken(ISSUER, AUDIENCE, Instant.now().plusSeconds(300), List.of("users.read", "users.update"));
    }

    private static String signedToken(String issuer, String audience, Instant expiry, Object permissions) throws JOSEException {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(issuer).audience(audience)
                .subject(UUID.fromString("bd5d4f7e-c0ae-4dc6-a15b-46a263be8cb5").toString())
                .issueTime(Date.from(now)).expirationTime(Date.from(expiry))
                .jwtID(UUID.randomUUID().toString()).claim("principal_type", "user")
                .claim("permissions", permissions)
                .claim("names", "Gateway Test").build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner((RSAPrivateKey) signingKeys.getPrivate()));
        return jwt.serialize();
    }

    private static void startUpstreams() throws IOException {
        userServer = server(userLast, 201, "User Service", "/api/user");
        transactionServer = server(transactionLast, 202, "Transaction", "/api/transaction");
        accountServer = server(accountLast, 202, "Account", "/api/account");
    }

    private static HttpServer server(AtomicReference<Captured> target, int status, String title, String serverUrl) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> respond(exchange, target, status, title, serverUrl));
        server.start();
        return server;
    }

    private static void respond(HttpExchange exchange, AtomicReference<Captured> target, int status, String title, String serverUrl) throws IOException {
        byte[] requestBody = exchange.getRequestBody().readAllBytes();
        target.set(new Captured(exchange.getRequestURI().toString(), requestBody, exchange.getRequestHeaders().entrySet()
                .stream().collect(java.util.stream.Collectors.toMap(e -> e.getKey().toLowerCase(), e -> e.getValue().getFirst(), (a,b)->a))));
        byte[] response;
        int responseStatus = status;
        if (exchange.getRequestURI().getPath().equals("/openapi.json") || exchange.getRequestURI().getPath().equals("/v3/api-docs")) {
            responseStatus = 200;
            response = ("{\"openapi\":\"3.1.0\",\"info\":{\"title\":\"" + title + "\",\"version\":\"test\"},"
                    + "\"servers\":[{\"url\":\"" + serverUrl + "\"}],\"paths\":{\"/example\":{\"post\":{\"requestBody\":{\"content\":{\"multipart/form-data\":{}}}}}}}")
                    .getBytes(StandardCharsets.UTF_8);
        } else response = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(responseStatus, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }

    private static String pem(String type, byte[] encoded) {
        return "-----BEGIN " + type + "-----\n" + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(encoded)
                + "\n-----END " + type + "-----\n";
    }

    private record Captured(String pathAndQuery, byte[] body, java.util.Map<String, String> headers) {
        String header(String name) { return headers.get(name.toLowerCase()); }
    }
}
