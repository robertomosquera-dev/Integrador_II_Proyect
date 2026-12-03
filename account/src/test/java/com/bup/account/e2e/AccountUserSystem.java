package com.bup.account.e2e;

import com.bup.account.config.PostgreSqlTestConfiguration;
import com.bup.account.support.security.TestAuth;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Explicit cross-process runner. Invoke with -Dtest=AccountUserSystem; intentionally outside normal suites. */
class AccountUserSystem {
    private static final Path ROOT = Path.of(System.getProperty("user.dir")).getParent();
    private static final Path USER = ROOT.resolve("user_service");
    private static final String ISSUER = TestAuth.ISSUER;
    private static final String AUDIENCE = TestAuth.AUDIENCE;
    private static final String ADMIN_EMAIL = "account-e2e-admin@example.com";
    private static final String ADMIN_PASSWORD = "E2eAdminPassword123!";
    private static final String USER_PASSWORD = "E2eUserPassword123!";
    private static final Pattern CARD = Pattern.compile("\\d{16}");

    @Test
    void registration_recovery_and_transfer_over_real_http() throws Exception {
        Map<String, Path> assets = requiredAssets();
        Path face = assets.get("ACCOUNT_E2E_FACE");
        Path liveVideo = assets.get("ACCOUNT_E2E_LIVE_VIDEO");

        String internalToken = UUID.randomUUID().toString();
        Path temp = Files.createTempDirectory("account-user-e2e-");
        PostgreSQLContainer<?> accountDb = PostgreSqlTestConfiguration.newPostgresContainer();
        PostgreSQLContainer<?> userDb = new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName("user_service_test").withUsername("postgres").withPassword("user-test-only");
        GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
        Process account = null;
        Process user = null;
        Process gateway = null;
        RequestHeaderCaptureProxy directCaptureProxy = null;
        RequestHeaderCaptureProxy gatewayCaptureProxy = null;
        try {
            accountDb.start();
            userDb.start();
            redis.start();
            Path privateKey = temp.resolve("user-private.pem");
            Path publicKey = temp.resolve("user-public.pem");
            writeKeys(privateKey, publicKey);

            Map<String, String> userEnv = userEnvironment(userDb, redis, privateKey, publicKey, internalToken);
            runPython(userEnv, schemaAndPermissionSeed());
            Map<String, String> regressionEnv = new HashMap<>(userEnv);
            regressionEnv.put("DB_NAME", "user_service");
            runUserRegressions(regressionEnv, temp.resolve("user-regressions.log"));
            var accountEnv = accountEnvironment(accountDb, internalToken, TestAuth.PUBLIC_KEY);

            int accountPort = freePort();
            int userPort = freePort();
            accountEnv.put("ACCOUNT_PORT", Integer.toString(accountPort));
            accountEnv.put("ACCOUNT_OUTBOX_DISPATCH_ENABLED", "false");
            account = startAccount(accountEnv, temp.resolve("account.log"));
            awaitHttp("http://127.0.0.1:" + accountPort + "/v3/api-docs", account);

            userEnv.put("ACCOUNT_BASE_URL", "http://127.0.0.1:" + accountPort);
            userEnv.put("USER_SERVICE_ROOT_PATH", "/api/user");
            userEnv.put("ACCOUNT_CONNECT_TIMEOUT_SECONDS", "1");
            userEnv.put("ACCOUNT_READ_TIMEOUT_SECONDS", "2");
            userEnv.put("USER_SERVICE_PORT", Integer.toString(userPort));
            user = startUser(userEnv, userPort, temp.resolve("user.log"));
            awaitHttp("http://127.0.0.1:" + userPort + "/docs", user);

            String userUrl = "http://127.0.0.1:" + userPort;
            String accountUrl = "http://127.0.0.1:" + accountPort;
            directCaptureProxy = new RequestHeaderCaptureProxy(userPort);
            gatewayCaptureProxy = new RequestHeaderCaptureProxy(userPort);
            int gatewayPort = freePort();
            Map<String, String> gatewayEnv = new HashMap<>();
            gatewayEnv.put("GATEWAY_PORT", Integer.toString(gatewayPort));
            gatewayEnv.put("USER_SERVICE_URL", gatewayCaptureProxy.baseUrl());
            gatewayEnv.put("ACCOUNT_SERVICE_URL", accountUrl);
            gatewayEnv.put("GATEWAY_SECURITY_PUBLIC_KEY", "file:" + publicKey);
            gatewayEnv.put("GATEWAY_SECURITY_ISSUER", ISSUER);
            gatewayEnv.put("GATEWAY_SECURITY_AUDIENCE", AUDIENCE);
            gateway = startGateway(gatewayEnv, temp.resolve("gateway.log"));
            String gatewayUrl = "http://127.0.0.1:" + gatewayPort;
            awaitHttp(gatewayUrl + "/swagger-ui/index.html", gateway);

            HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(java.time.Duration.ofSeconds(5)).build();
            HttpClient gatewayHttp = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(5)).build();
            String userApi = gatewayUrl + "/api/user";
            String accountApi = gatewayUrl + "/api/account";

            // The transparent relay records only framing headers; the HTTP request reaches real Uvicorn unchanged.
            UserData directRegistration;
            try {
                directRegistration = register(http, directCaptureProxy.baseUrl(), face, liveVideo, 9);
            } catch (org.opentest4j.AssertionFailedError failure) {
                throw new org.opentest4j.AssertionFailedError(failure.getMessage()
                        + "; sanitized direct-to-Uvicorn framing=" + directCaptureProxy.awaitRegistrationHeaders());
            }
            assertEquals("READY", directRegistration.registered().get("accountProvisioningStatus"));

            UserData first;
            try {
                first = register(gatewayHttp, userApi, face, liveVideo, 1);
            } catch (org.opentest4j.AssertionFailedError failure) {
                throw new org.opentest4j.AssertionFailedError(failure.getMessage()
                        + "; sanitized Gateway-to-Uvicorn framing=" + gatewayCaptureProxy.awaitRegistrationHeaders());
            }
            assertEquals("READY", first.registered().get("accountProvisioningStatus"));
            Map<String, String> multipartTransport = gatewayCaptureProxy.awaitRegistrationHeaders();
            assertTrue(multipartTransport.getOrDefault("content-type", "").startsWith("multipart/form-data;")
                            && multipartTransport.get("content-type").contains("boundary="),
                    "Gateway must preserve multipart Content-Type and boundary: " + multipartTransport);
            assertFalse(multipartTransport.containsKey("content-length")
                            && multipartTransport.containsKey("transfer-encoding"),
                    "Gateway must not send conflicting multipart framing headers: " + multipartTransport);
            System.out.println("Real Uvicorn registration framing: HTTP/1.1, "
                    + "transfer-encoding=" + multipartTransport.getOrDefault("transfer-encoding", "absent")
                    + ", HTTP2-Settings=" + multipartTransport.getOrDefault("http2-settings", "absent")
                    + ", Upgrade=" + multipartTransport.getOrDefault("upgrade", "absent"));
            assertGatewayOpenApi(gatewayHttp, gatewayUrl);
            activate(http, userApi, first.id(), userEnv);
            Token firstToken = login(http, userApi, first, USER_PASSWORD);
            assertEquals("READY", firstToken.provisioning());
            Token firstFaceToken = loginFace(http, userApi, first, face, liveVideo);
            assertEquals("READY", firstFaceToken.provisioning());
            Map<String, Object> firstSummary = getJson(http, accountApi + "/accounts/me/summary", firstToken.value(), 200);
            assertSummary(firstSummary, "0.0000");
            var firstProducts = list(http, accountApi + "/products", firstToken.value(), 200);
            assertEquals(1, firstProducts.size());
            assertInitialProduct(firstProducts.getFirst());

            Token firstRepeat = login(http, userApi, first, USER_PASSWORD);
            assertEquals("READY", firstRepeat.provisioning());
            assertInitialAccountCounts(accountEnv, first.id());

            stop(account);
            account = null;
            UserData second = register(http, userApi, face, liveVideo, 2);
            assertEquals("PENDING", second.registered().get("accountProvisioningStatus"));
            assertUserPersisted(userEnv, second.id());
            activate(http, userApi, second.id(), userEnv);

            account = startAccount(accountEnv, temp.resolve("account-restarted.log"));
            awaitHttp("http://127.0.0.1:" + accountPort + "/v3/api-docs", account);
            Token secondToken = login(http, userApi, second, USER_PASSWORD);
            assertEquals("READY", secondToken.provisioning());
            Token secondRepeat = login(http, userApi, second, USER_PASSWORD);
            assertEquals("READY", secondRepeat.provisioning());
            assertInitialAccountCounts(accountEnv, first.id());
            assertInitialAccountCounts(accountEnv, second.id());

            String adminToken = loginAdmin(http, userApi);
            var productA = list(http, accountApi + "/products", firstToken.value(), 200).getFirst();
            var productB = list(http, accountApi + "/products", secondToken.value(), 200).getFirst();
            assertTrue(CARD.matcher(String.valueOf(productA.get("cardNumber"))).matches(), "Own product response must include source cardNumber");
            assertTrue(CARD.matcher(String.valueOf(productB.get("cardNumber"))).matches());

            var funded = postJson(http, accountApi + "/admin/products/" + productA.get("id") + "/credit",
                    adminToken, "{\"amount\":1000.00}", 200);
        assertDecimal("1000.00", funded.get("balance"));

            String key = UUID.randomUUID().toString();
            String request = """
                    {"productAccountNumber":"%s","destinationCip":"%s","destinationAccountNumber":"%s","amount":250.00}
                    """.formatted(productA.get("cardNumber"), productB.get("cip"), productB.get("cardNumber"));
            Map<String, Object> transfer = postTransfer(http, accountApi, firstToken.value(), key, request, 200);
            Object operationId = transfer.get("operationId");
            assertNotNull(operationId);

            assertSummary(getJson(http, accountApi + "/accounts/me/summary", firstToken.value(), 200), "750.00");
            assertSummary(getJson(http, accountApi + "/accounts/me/summary", secondToken.value(), 200), "250.00");
            assertHistoryAndDetail(http, accountApi, firstToken.value(), (String) productA.get("id"), operationId.toString(), "DEBIT");
            assertHistoryAndDetail(http, accountApi, secondToken.value(), (String) productB.get("id"), operationId.toString(), "CREDIT");

            Map<String, Object> replay = postTransfer(http, accountApi, firstToken.value(), key, request, 200);
            assertEquals(operationId, replay.get("operationId"));
            assertSummary(getJson(http, accountApi + "/accounts/me/summary", firstToken.value(), 200), "750.00");
            assertSummary(getJson(http, accountApi + "/accounts/me/summary", secondToken.value(), 200), "250.00");

            getJson(http, accountApi + "/products/" + productB.get("id"), firstToken.value(), 409);
            send(http, accountApi + "/products/" + productA.get("id") + "/history", "GET", null,
                    null, null, 401);
            send(http, accountApi + "/admin/transactions", "GET", firstToken.value(),
                    null, null, 403);
            assertInitialAccountCounts(accountEnv, first.id());
            assertInitialAccountCounts(accountEnv, second.id());
            assertTransferPersistence(accountEnv, operationId.toString());
        } finally {
            if (directCaptureProxy != null) directCaptureProxy.close();
            if (gatewayCaptureProxy != null) gatewayCaptureProxy.close();
            stop(user);
            stop(account);
            stop(gateway);
            redis.stop();
            userDb.stop();
            accountDb.stop();
            deleteTree(temp);
        }
    }

    @Test
    void transactionTransfer() throws Exception {
        Path temp = Files.createTempDirectory("transaction-e2e-");
        Process account = null, transaction = null, gateway = null;
        try (var accountDb = PostgreSqlTestConfiguration.newPostgresContainer();
                var transactionDb = new PostgreSQLContainer<>("postgres:16-alpine")) {
            accountDb.start();
            transactionDb.start();
            int accountPort = freePort();
            String accountUrl = "http://127.0.0.1:" + accountPort;
            var accountEnv =
                    accountEnvironment(
                            accountDb, UUID.randomUUID().toString(), TestAuth.PUBLIC_KEY);
            accountEnv.put("ACCOUNT_PORT", String.valueOf(accountPort));
            accountEnv.put("ACCOUNT_OUTBOX_DISPATCH_ENABLED", "false");
            account = startAccount(accountEnv, temp.resolve("account.log"));
            awaitHttp(accountUrl + "/v3/api-docs", account);

            int transactionPort = freePort();
            String transactionUrl = "http://127.0.0.1:" + transactionPort;
            var txEnv =
                    Map.of(
                            "TRANSACTION_DB_URL",
                            transactionDb.getJdbcUrl(),
                            "TRANSACTION_DB_USERNAME",
                            transactionDb.getUsername(),
                            "TRANSACTION_DB_PASSWORD",
                            transactionDb.getPassword(),
                            "TRANSACTION_PORT",
                            String.valueOf(transactionPort),
                            "ACCOUNT_SERVICE_URL",
                            accountUrl,
                            "TRANSACTION_JWT_PUBLIC_KEY",
                            TestAuth.PUBLIC_KEY,
                            "TRANSACTION_JWT_ISSUER",
                            ISSUER,
                            "TRANSACTION_JWT_AUDIENCE",
                            AUDIENCE);
            transaction =
                    startProcess(
                            java.util.List.of(
                                    "java",
                                    "-jar",
                                    ROOT.resolve(
                                                    "Transaction/target/Transaction-0.0.1-SNAPSHOT.jar")
                                            .toString()),
                            ROOT,
                            txEnv,
                            temp.resolve("transaction.log"));
            awaitHttp(transactionUrl + "/v3/api-docs", transaction);
            int gatewayPort = freePort();
            var gatewayEnv =
                    Map.of(
                            "GATEWAY_PORT",
                            String.valueOf(gatewayPort),
                            "ACCOUNT_SERVICE_URL",
                            accountUrl,
                            "TRANSACTION_SERVICE_URL",
                            transactionUrl,
                            "GATEWAY_SECURITY_PUBLIC_KEY",
                            TestAuth.PUBLIC_KEY,
                            "GATEWAY_SECURITY_ISSUER",
                            ISSUER,
                            "GATEWAY_SECURITY_AUDIENCE",
                            AUDIENCE);
            gateway = startGateway(gatewayEnv, temp.resolve("gateway.log"));
            String base = "http://127.0.0.1:" + gatewayPort;
            awaitHttp(base + "/swagger-ui/index.html", gateway);
            HttpClient http = HttpClient.newHttpClient();
            var spec = getJson(http, base + "/openapi/transaction", null, 200);
            assertTrue(((Map<?, ?>) spec.get("paths")).containsKey("/transfers"));
            assertEquals(
                    "/api/transaction",
                    ((java.util.List<Map<String, Object>>) spec.get("servers"))
                            .getFirst()
                            .get("url"));
            String accounts = base + "/api/account", transfers = base + "/api/transaction";
            String sender = TestAuth.token(UUID.randomUUID(), false),
                    recipient = TestAuth.token(UUID.randomUUID(), false);
            for (String user : java.util.List.of(sender, recipient))
                send(http, accounts + "/accounts", "POST", user, null, null, 201);
            var source = list(http, accounts + "/products", sender, 200).getFirst();
            var dest = list(http, accounts + "/products", recipient, 200).getFirst();
            postJson(
                    http,
                    accounts + "/admin/products/" + source.get("id") + "/credit",
                    TestAuth.token(TestAuth.ADMIN, true),
                    "{\"amount\":1000}",
                    200);
            String body =
                    """
                    {"productAccountNumber":"%s","destinationAccountNumber":"%s","destinationCip":"%s","amount":250,"currency":"PEN"}
                    """
                            .formatted(
                                    source.get("cardNumber"),
                                    dest.get("cardNumber"),
                                    dest.get("cip"));
            String key = UUID.randomUUID().toString();
            var created = postTransfer(http, transfers, sender, key, body, 201);
            String operation = (String) created.get("operationId");
            assertNotNull(operation);
            assertEquals("COMPLETED", created.get("status"));
            var verifiedDestination = getJson(http, accounts + "/products/destinations/" + dest.get("cip"), sender, 200);
            var recent = list(http, transfers + "/transfers/recipients/recent", sender, 200);
            assertEquals(1, recent.size());
            assertEquals(dest.get("cip"), recent.getFirst().get("destinationCip"));
            assertEquals(dest.get("cardNumber"), recent.getFirst().get("destinationAccountNumber"));
            assertEquals(verifiedDestination.get("ownerFullName"), recent.getFirst().get("ownerFullName"));
            assertNotNull(recent.getFirst().get("ownerFullName"));
            assertEquals(true, recent.getFirst().get("available"));
            assertNotNull(recent.getFirst().get("lastTransferAt"));
            assertEquals(created, postTransfer(http, transfers, sender, key, body, 200));
            assertEquals(recent, list(http, transfers + "/transfers/recipients/recent", sender, 200));
            assertEquals(
                    created,
                    getJson(
                            http,
                            transfers + "/transfers/" + created.get("transferId"),
                            sender,
                            200));
            assertSummary(getJson(http, accounts + "/accounts/me/summary", sender, 200), "750");
            assertSummary(getJson(http, accounts + "/accounts/me/summary", recipient, 200), "250");
            assertHistoryAndDetail(
                    http, accounts, sender, (String) source.get("id"), operation, "DEBIT");
            assertHistoryAndDetail(
                    http, accounts, recipient, (String) dest.get("id"), operation, "CREDIT");
        } finally {
            stop(gateway);
            stop(transaction);
            stop(account);
            deleteTree(temp);
        }
    }

    private static Map<String, Path> requiredAssets() {
        Map<String, Path> paths = Map.of(
                "ACCOUNT_E2E_FACE", Path.of(System.getenv().getOrDefault("ACCOUNT_E2E_FACE", USER.resolve("test/face.jpg").toString())),
                "ACCOUNT_E2E_LIVE_VIDEO", Path.of(System.getenv().getOrDefault("ACCOUNT_E2E_LIVE_VIDEO", USER.resolve("test/face-live.mp4").toString())));
        var missing = paths.entrySet().stream().filter(entry -> !Files.isRegularFile(entry.getValue()) || size(entry.getValue()) == 0)
                .map(entry -> entry.getValue() + " (env " + entry.getKey() + ")").toList();
        assertTrue(missing.isEmpty(), "Missing authorized external biometric fixtures: " + missing);
        Map<String, Path> absolute = new HashMap<>();
        paths.forEach((key, path) -> absolute.put(key, path.toAbsolutePath()));
        return absolute;
    }

    private static long size(Path path) {
        try { return Files.size(path); } catch (IOException ignored) { return 0; }
    }

    private static void writeKeys(Path privateKey, Path publicKey) throws IOException {
        var pair = TestAuth.KEYS;
        Files.writeString(privateKey, pem("PRIVATE KEY", pair.getPrivate().getEncoded()));
        Files.writeString(publicKey, pem("PUBLIC KEY", pair.getPublic().getEncoded()));
        try {
            Files.setPosixFilePermissions(privateKey, EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
        } catch (UnsupportedOperationException ignored) { }
    }

    private static String pem(String name, byte[] bytes) {
        return "-----BEGIN " + name + "-----\n" + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(bytes)
                + "\n-----END " + name + "-----\n";
    }

    private static Map<String, String> userEnvironment(PostgreSQLContainer<?> db, GenericContainer<?> redis,
                                                        Path privateKey, Path publicKey, String internalToken) {
        Map<String, String> env = new HashMap<>();
        env.put("DB_USER", db.getUsername()); env.put("DB_PASSWORD", db.getPassword());
        env.put("DB_HOST", db.getHost()); env.put("DB_PORT", Integer.toString(db.getMappedPort(5432)));
        env.put("DB_NAME", db.getDatabaseName()); env.put("ISSUER", ISSUER); env.put("AUDIENCE", AUDIENCE);
        env.put("ACCESS_TOKEN_MINUTES", "5"); env.put("USER_JWT_PRIVATE_KEY_PATH", privateKey.toString());
        env.put("USER_JWT_PUBLIC_KEY_PATH", publicKey.toString()); env.put("ACCOUNT_INTERNAL_TOKEN", internalToken);
        env.put("REDIS_HOST", redis.getHost()); env.put("REDIS_PORT", Integer.toString(redis.getMappedPort(6379)));
        env.put("APP_ENV", "development"); env.put("DEVICE_CHANGE_EXPOSE_CODE", "false");
        return env;
    }

    private static Map<String, String> accountEnvironment(PostgreSQLContainer<?> db, String internalToken, String publicKey) {
        Map<String, String> env = new HashMap<>();
        env.put("SPRING_PROFILES_ACTIVE", "dev"); env.put("DB_ACCOUNT_HOST", db.getHost());
        env.put("DB_ACCOUNT_PORT", Integer.toString(db.getMappedPort(5432)));
        env.put("DB_ACCOUNT_USERNAME", db.getUsername()); env.put("DB_ACCOUNT_PASSWORD", db.getPassword());
        env.put("ACCOUNT_JWT_PUBLIC_KEY", publicKey); env.put("ACCOUNT_JWT_ISSUER", ISSUER);
        env.put("ACCOUNT_JWT_AUDIENCE", AUDIENCE); env.put("ACCOUNT_INTERNAL_TOKEN", internalToken);
        env.put("KAFKA_BOOTSTRAP_SERVERS", "127.0.0.1:1"); env.put("SPRING_KAFKA_ADMIN_AUTO_CREATE", "false");
        return env;
    }

    private static String schemaAndPermissionSeed() {
        return """
                from main import app
                from database import Base, engine, SessionLocal
                from permissions.models import PermissionEntity, PermissionTarget
                from admins.models import AdminEntity, AdminPermissionEntity, AdminStatus
                from security.passwords import hash_password
                from uuid import uuid4
                Base.metadata.create_all(engine)
                with SessionLocal.begin() as session:
                    permissions = {}
                    for name, target in [
                        ('users.read', PermissionTarget.USER), ('users.update', PermissionTarget.USER),
                        ('users.status.update', PermissionTarget.USER), ('admins.read', PermissionTarget.ADMIN),
                        ('users.status.manage', PermissionTarget.ADMIN)]:
                        row = PermissionEntity(id=uuid4(), name=name, target=target)
                        session.add(row); permissions[name] = row
                    admin = AdminEntity(names='Prueba', surnames='E2E', email='account-e2e-admin@example.com',
                        password_hash=hash_password('E2eAdminPassword123!'), status=AdminStatus.ACTIVE)
                    session.add(admin); session.flush()
                    session.add_all([AdminPermissionEntity(admin_id=admin.id, permission_id=permissions[name].id)
                        for name in ('admins.read', 'users.status.manage')])
                """;
    }

    private static Process startAccount(Map<String, String> env, Path log) throws IOException {
        String jar = System.getProperty("account.e2e.jar", ROOT.resolve("account/target/account-0.0.1-SNAPSHOT.jar").toString());
        return startProcess(java.util.List.of("java", "-jar", jar), ROOT, env, log);
    }

    private static Process startUser(Map<String, String> env, int port, Path log) throws IOException {
        env.put("USER_SERVICE_PORT", Integer.toString(port));
        return startProcess(java.util.List.of(USER.resolve(".venv/bin/python").toString(), "-B", "-m", "uvicorn",
                "main:app", "--host", "127.0.0.1", "--port", Integer.toString(port)), USER, env, log);
    }

    private static Process startGateway(Map<String, String> env, Path log) throws IOException {
        String jar = System.getProperty("gateway.e2e.jar", ROOT.resolve("gateway/target/gateway-0.0.1-SNAPSHOT.jar").toString());
        return startProcess(java.util.List.of("java", "-jar", jar), ROOT, env, log);
    }

    private static Process startProcess(java.util.List<String> command, Path cwd, Map<String, String> env, Path log) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command).directory(cwd.toFile()).redirectErrorStream(true)
                .redirectOutput(log.toFile());
        builder.environment().putAll(env);
        return builder.start();
    }

    private static void runPython(Map<String, String> env, String script) throws Exception {
        Process process = startProcess(java.util.List.of(USER.resolve(".venv/bin/python").toString(), "-B", "-c", script),
                USER, env, Files.createTempFile("account-e2e-seed", ".log"));
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "User Service schema/permission setup timed out");
        assertEquals(0, process.exitValue(), "User Service test schema/permission setup failed");
    }

    private static void runUserRegressions(Map<String, String> env, Path log) throws Exception {
        var command = java.util.List.of(USER.resolve(".venv/bin/python").toString(), "-B", "-m", "pytest", "-q", "-rs",
                "test/test_account_client.py", "test/test_account_provisioning.py", "test/test_auth_service.py",
                "test/test_auth_router.py", "test/test_register_user_integration.py", "test/test_login_lockout.py",
                "test/test_liveness_services.py", "test/test_device_change.py", "test/test_user_activation.py");
        Process process = startProcess(command, USER, env, log);
        assertTrue(process.waitFor(240, TimeUnit.SECONDS), "User Service regression suite timed out");
        var lines = Files.readAllLines(log);
        String failed = lines.stream().filter(line -> line.startsWith("FAILED "))
                .map(line -> line.substring("FAILED ".length()).split(" - ", 2)[0]).collect(java.util.stream.Collectors.joining(", "));
        String summary = lines.stream().filter(line -> line.matches(".*\\d+ passed.*"))
                .reduce((first, second) -> second).orElse("User Service regression summary unavailable");
        System.out.println(summary);
        assertEquals(0, process.exitValue(), "User Service regression test ids failed: " + failed);
    }

    private static int freePort() throws IOException {
        try (var socket = new java.net.ServerSocket(0)) { return socket.getLocalPort(); }
    }

    private static void awaitHttp(String url, Process process) throws Exception {
        HttpClient client = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(1)).build();
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
        while (System.nanoTime() < until && process.isAlive()) {
            try {
                var response = client.send(HttpRequest.newBuilder(URI.create(url)).GET().build(), HttpResponse.BodyHandlers.discarding());
                if (response.statusCode() < 500) return;
            } catch (IOException ignored) { }
            Thread.sleep(250);
        }
        fail("Service did not become ready: " + url + "; exit=" + (process.isAlive() ? "running" : process.exitValue()));
    }

    private static void stop(Process process) throws InterruptedException {
        if (process == null || !process.isAlive()) return;
        process.descendants().forEach(ProcessHandle::destroy);
        process.destroy();
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly(); process.waitFor(5, TimeUnit.SECONDS);
        }
    }

    private record UserData(String id, String document, String email, String mac, Map<String, Object> registered) { }
    private record Token(String value, String provisioning) { }

    @SuppressWarnings("unchecked")
    private static UserData register(HttpClient http, String base, Path face, Path video, int index) throws Exception {
        String boundary = "----account-e2e-" + UUID.randomUUID();
        String email = "account-e2e-user-" + index + "@example.com";
        String document = "700000000" + index;
        String mac = "account-e2e-device-" + index;
        String json = """
                {"names":"Usuario","surnames":"Prueba %d","email":"%s","password":"%s","phone":"90000000%d","mac_address":"%s","document":"%s"}
                """.formatted(index, email, USER_PASSWORD, index, mac, document);
        var body = new ByteArrayOutputStream();
        part(body, boundary, "request", null, null, json.getBytes(StandardCharsets.UTF_8));
        part(body, boundary, "face", "face.jpg", "image/jpeg", Files.readAllBytes(face));
        part(body, boundary, "face_video", "capture.mp4", "video/mp4", Files.readAllBytes(video));
        body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        var response = send(http, base + "/auth/register/user", "POST", null, body.toByteArray(),
                "multipart/form-data; boundary=" + boundary, 201);
        Map<String, Object> data = json(response.body());
        return new UserData(String.valueOf(data.get("id")), document, email, mac, data);
    }

    private static void part(ByteArrayOutputStream out, String boundary, String name, String filename,
                             String type, byte[] contents) throws IOException {
        out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\""
                + (filename == null ? "" : "; filename=\"" + filename + "\"")
                + "\r\n" + (type == null ? "" : "Content-Type: " + type + "\r\n") + "\r\n")
                .getBytes(StandardCharsets.UTF_8));
        out.write(contents); out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private static void activate(HttpClient http, String base, String userId, Map<String, String> env) throws Exception {
        Path output = Files.createTempFile("account-e2e-code", ".log");
        Process process = startProcess(java.util.List.of(USER.resolve(".venv/bin/python").toString(), "-B", "-c", """
                from sqlalchemy import select
                from database import SessionLocal
                from users.models import UserCodeVerificationEntity
                with SessionLocal() as session:
                    code = session.scalars(select(UserCodeVerificationEntity.code).where(
                        UserCodeVerificationEntity.user_id == __import__('uuid').UUID('%s'))).one()
                    print(code)
                """.formatted(userId)), USER, env, output);
        assertTrue(process.waitFor(20, TimeUnit.SECONDS)); assertEquals(0, process.exitValue());
        String code = Files.readString(output).trim();
        assertFalse(code.isBlank(), "Activation code must come from the isolated test email/DB seam");
        send(http, base + "/auth/users/" + userId + "/verify?code=" + code, "PATCH", null, null, null, 204);
    }

    private static void assertUserPersisted(Map<String, String> env, String userId) throws Exception {
        String script = """
                from database import SessionLocal
                from users.models import UserEntity
                from uuid import UUID
                with SessionLocal() as session:
                    user = session.get(UserEntity, UUID('%s'))
                    print('confirmed' if user is not None else 'missing')
                """.formatted(userId);
        assertEquals("confirmed", runPythonOutput(env, script));
    }

    private static void assertInitialAccountCounts(Map<String, String> env, String userId) throws Exception {
        String script = """
                import json
                import os
                import psycopg
                with psycopg.connect(host=os.environ['DB_ACCOUNT_HOST'], port=os.environ['DB_ACCOUNT_PORT'],
                    user=os.environ['DB_ACCOUNT_USERNAME'], password=os.environ['DB_ACCOUNT_PASSWORD'], dbname='account_service') as c:
                    with c.cursor() as q:
                        q.execute('SELECT id FROM accounts WHERE user_id=%%s', ('%s',)); row=q.fetchone()
                        assert row is not None
                        account_id=row[0]
                        q.execute('SELECT count(*) FROM products WHERE account_id=%%s', (account_id,)); products=q.fetchone()[0]
                        q.execute('SELECT count(*) FROM account_status_history WHERE account_id=%%s', (account_id,)); history=q.fetchone()[0]
                        q.execute("SELECT count(*) FROM account_event_outbox WHERE event_type='ACCOUNT_STATUS_CHANGED' AND correlation_id=%%s", (str(account_id),)); events=q.fetchone()[0]
                        print(json.dumps([products,history,events]))
                """.formatted(userId);
        Map<String, String> accountOnly = new HashMap<>(env);
        assertEquals("[1, 1, 1]", runPythonOutput(accountOnly, script));
    }

    private static void assertTransferPersistence(Map<String, String> env, String operationId) throws Exception {
        String script = """
                import os, psycopg
                with psycopg.connect(host=os.environ['DB_ACCOUNT_HOST'], port=os.environ['DB_ACCOUNT_PORT'], user=os.environ['DB_ACCOUNT_USERNAME'], password=os.environ['DB_ACCOUNT_PASSWORD'], dbname='account_service') as c:
                    with c.cursor() as q:
                        q.execute("SELECT count(*) FROM account_movements WHERE operation_id=%%s AND operation_type='TRANSFER'", ('%s',))
                        assert q.fetchone()[0] == 2
                        q.execute("SELECT count(*) FROM account_event_outbox WHERE correlation_id=%%s AND event_type='TRANSFER_COMPLETED'", ('%s',))
                        assert q.fetchone()[0] == 1
                """.formatted(operationId, operationId);
        runPython(env, script);
    }

    private static String runPythonOutput(Map<String, String> env, String script) throws Exception {
        Path log = Files.createTempFile("account-e2e-query", ".log");
        Process process = startProcess(java.util.List.of(USER.resolve(".venv/bin/python").toString(), "-B", "-c", script), USER, env, log);
        assertTrue(process.waitFor(30, TimeUnit.SECONDS));
        String output = Files.readString(log).trim();
        assertEquals(0, process.exitValue(), "Isolated test database assertion failed");
        return output;
    }

    private static Token login(HttpClient http, String base, UserData user, String password) throws Exception {
        Map<String, Object> data = postJson(http, base + "/auth/login/credentials/user", null,
                "{\"document\":\"" + user.document() + "\",\"password\":\"" + password + "\",\"mac_id\":\"" + user.mac() + "\"}", 200);
        return new Token(String.valueOf(data.get("access_token")), String.valueOf(data.get("accountProvisioningStatus")));
    }

    private static Token loginFace(HttpClient http, String base, UserData user, Path face, Path video) throws Exception {
        String boundary = "----account-e2e-face-" + UUID.randomUUID();
        var body = new ByteArrayOutputStream();
        part(body, boundary, "mac_id", null, "text/plain", user.mac().getBytes(StandardCharsets.UTF_8));
        part(body, boundary, "face", "face.jpg", "image/jpeg", Files.readAllBytes(face));
        part(body, boundary, "face_video", "capture.mp4", "video/mp4", Files.readAllBytes(video));
        body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        Map<String, Object> data = json(send(http, base + "/auth/login/face", "POST", null, body.toByteArray(),
                "multipart/form-data; boundary=" + boundary, 200).body());
        return new Token(String.valueOf(data.get("access_token")), String.valueOf(data.get("accountProvisioningStatus")));
    }

    @SuppressWarnings("unchecked")
    private static void assertGatewayOpenApi(HttpClient http, String gatewayUrl) throws Exception {
        Map<String, Object> config = getJson(http, gatewayUrl + "/v3/api-docs/swagger-config", null, 200);
        var urls = (java.util.List<Map<String, Object>>) config.get("urls");
        Map<String, String> selectedSpecs = urls.stream().collect(java.util.stream.Collectors.toMap(
                row -> String.valueOf(row.get("name")), row -> String.valueOf(row.get("url"))));
        assertEquals(Map.of("User Service", "/openapi/user", "Account", "/openapi/account", "Transaction", "/openapi/transaction"), selectedSpecs);

        Map<String, Object> user = getJson(http, gatewayUrl + "/openapi/user", null, 200);
        Map<String, Object> account = getJson(http, gatewayUrl + "/openapi/account", null, 200);
        assertEquals("/api/user", ((java.util.List<Map<String, Object>>) user.get("servers")).getFirst().get("url"));
        assertEquals("/api/account", ((java.util.List<Map<String, Object>>) account.get("servers")).getFirst().get("url"));
        assertFalse(((Map<String, Object>) account.get("paths")).containsKey("/internal/accounts/{userId}"));
        assertTrue(((Map<String, Object>) user.get("components")).containsKey("securitySchemes"));
        assertTrue(((Map<String, Object>) account.get("components")).containsKey("securitySchemes"));
    }

    private static String loginAdmin(HttpClient http, String base) throws Exception {
        Map<String, Object> data = postJson(http, base + "/auth/login/credentials/admin", null,
                "{\"email\":\"" + ADMIN_EMAIL + "\",\"password\":\"" + ADMIN_PASSWORD + "\"}", 200);
        return String.valueOf(data.get("access_token"));
    }

    private static Map<String, Object> postTransfer(HttpClient http, String base, String bearer, String key,
                                                     String request, int status) throws Exception {
        return json(send(http, base + "/transfers", "POST", bearer, request.getBytes(StandardCharsets.UTF_8),
                "application/json", status, Map.of("Idempotency-Key", key)).body());
    }

    private static Map<String, Object> postJson(HttpClient http, String url, String bearer, String request, int status) throws Exception {
        return json(send(http, url, "POST", bearer, request.getBytes(StandardCharsets.UTF_8), "application/json", status).body());
    }

    private static Map<String, Object> getJson(HttpClient http, String url, String bearer, int status) throws Exception {
        return json(send(http, url, "GET", bearer, null, null, status).body());
    }

    private static java.util.List<Map<String, Object>> list(HttpClient http, String url, String bearer, int status) throws Exception {
        Object parsed = Json.parse(send(http, url, "GET", bearer, null, null, status).body());
        assertInstanceOf(java.util.List.class, parsed); return (java.util.List<Map<String, Object>>) parsed;
    }

    private static void assertHistoryAndDetail(HttpClient http, String base, String bearer, String productId,
                                               String operationId, String direction) throws Exception {
        Map<String, Object> page = getJson(http, base + "/products/" + productId + "/history?page=0&size=20", bearer, 200);
        assertEquals(20, ((Number) page.get("size")).intValue());
        var content = (java.util.List<Map<String, Object>>) page.get("content");
        Map<String, Object> movement = content.stream().filter(row -> operationId.equals(row.get("operationId"))).findFirst().orElseThrow();
        assertEquals(direction, movement.get("direction")); assertDecimal("250.0000", movement.get("amount"));
        var detail = getJson(http, base + "/products/" + productId + "/movements/" + operationId, bearer, 200);
        assertEquals(operationId, detail.get("operationId")); assertEquals(direction, detail.get("direction"));
        assertDecimal("250.0000", detail.get("amount"));
    }

    private static void assertInitialProduct(Map<String, Object> product) {
        assertEquals("SAVINGS", product.get("type")); assertEquals("Cuenta bancaria", product.get("alias"));
        assertEquals("PEN", product.get("currency")); assertDecimal("0.0000", product.get("balance"));
        assertTrue(CARD.matcher(String.valueOf(product.get("cardNumber"))).matches());
    }

    private static void assertSummary(Map<String, Object> summary, String balance) {
        assertEquals("ACTIVE", summary.get("status")); assertEquals("PEN", summary.get("currency"));
        assertDecimal(balance, summary.get("totalBalance"));
        assertEquals(1, ((Number) summary.get("productsCount")).intValue());
    }

    private static void assertDecimal(String expected, Object actual) {
        assertNotNull(actual);
        assertEquals(0, new java.math.BigDecimal(expected).compareTo(new java.math.BigDecimal(actual.toString())));
    }

    private static HttpResponse<String> send(HttpClient client, String url, String method, String bearer,
                                               byte[] body, String contentType, int expected) throws Exception {
        return send(client, url, method, bearer, body, contentType, expected, Map.of());
    }

    private static HttpResponse<String> send(HttpClient client, String url, String method, String bearer,
                                               byte[] body, String contentType, int expected,
                                               Map<String, String> headers) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create(url)).timeout(java.time.Duration.ofSeconds(20));
        if (bearer != null) builder.header("Authorization", "Bearer " + bearer);
        if (contentType != null) builder.header("Content-Type", contentType);
        headers.forEach(builder::header);
        if (body == null) builder.method(method, HttpRequest.BodyPublishers.noBody());
        else builder.method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        var response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        String category = safeErrorCategory(response.body());
        String responseType = response.headers().firstValue("Content-Type").orElse("absent").split(";", 2)[0];
        String responder = response.headers().firstValue("Server").orElse("unknown");
        assertEquals(expected, response.statusCode(), method + " " + URI.create(url).getPath()
                + " returned an unexpected status (" + category + ", content-type=" + responseType
                + ", responder=" + responder + ")");
        return response;
    }

    private static String safeErrorCategory(String responseBody) {
        String message = responseBody.toLowerCase(java.util.Locale.ROOT);
        if (message.contains("invalid http request") || message.contains("invalid request line")) return "upstream_http_parser";
        if (message.contains("prueba de vida") || message.contains("liveness")) return "pad_rejected";
        if (message.contains("video") && (message.contains("inválido") || message.contains("limite") || message.contains("límite"))) {
            return "liveness_video_validation";
        }
        if (message.contains("rostro") || message.contains("face")) return "face_processing";
        try {
            Object parsed = Json.parse(responseBody);
            if (parsed instanceof Map<?, ?> object && object.get("detail") instanceof java.util.List<?> details) {
                String fields = details.stream().filter(Map.class::isInstance).map(Map.class::cast)
                        .map(error -> error.get("loc")).filter(java.util.List.class::isInstance)
                        .map(java.util.List.class::cast).map(loc -> loc.isEmpty() ? "" : String.valueOf(loc.getLast()))
                        .filter(field -> java.util.Set.of("request", "face", "face_video", "names", "surnames",
                                "email", "password", "phone", "mac_address", "document", "document_type").contains(field))
                        .distinct().collect(java.util.stream.Collectors.joining(","));
                return "request_validation_fields=" + (fields.isBlank() ? "unclassified" : fields);
            }
        } catch (RuntimeException ignored) { }
        if (message.contains("multipart") || message.contains("request") || message.contains("field required")) {
            String fields = java.util.stream.Stream.of("request", "face", "face_video")
                    .filter(field -> message.contains("\"" + field + "\"")).collect(java.util.stream.Collectors.joining(","));
            return "request_validation_fields=" + (fields.isBlank() ? "unknown" : fields);
        }
        if (message.contains("account") || message.contains("cuenta")) return "account_response";
        return "service_response";
    }

    private static Map<String, Object> json(String source) { return (Map<String, Object>) Json.parse(source); }

    private static void deleteTree(Path path) throws IOException {
        if (!Files.exists(path)) return;
        try (var paths = Files.walk(path)) { paths.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete()); }
    }

    /** Tiny JSON reader for the known API responses; avoids adding an HTTP/JSON test framework. */
    private static final class Json {
        private static final tools.jackson.databind.ObjectMapper MAPPER = new tools.jackson.databind.ObjectMapper();
        static Object parse(String value) {
            try { return MAPPER.readValue(value, Object.class); }
            catch (Exception e) { throw new IllegalStateException("Invalid service JSON response", e); }
        }
    }
}
