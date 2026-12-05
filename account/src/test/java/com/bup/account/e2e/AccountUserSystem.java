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
    private static final String TRANSFER_DESCRIPTION = "Pago del almuerzo";
    private static final Pattern CARD = Pattern.compile("\\d{16}");

    @Test
    void composePlatform() throws Exception {
        var assets = requiredAssets();
        String project = "bank-e2e-" + UUID.randomUUID();
        String bridge = command(java.util.List.of("docker", "network", "inspect", "bridge",
                "--format", "{{(index .IPAM.Config 0).Gateway}}"), Map.of());
        Path temp = Files.createTempDirectory("bank-compose-browser-");
        try (var resend = new ResendTestServer(bridge)) {
            var stack = new ComposeStack(project, resend.url(), freePort());
            try {
                stack.run("config", "--quiet");
                stack.run("up", "-d", "--build", "--wait", "--wait-timeout", "300");
                String gateway = stack.gateway();
                var http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
                assertGatewayOpenApi(http, gateway);
                String users = gateway + "/api/user";
                String accounts = gateway + "/api/account";
                var seed = """
                        from admins.service import AdminService
                        from admins.schemas import AdminRequest
                        from admins.repository import AdminRepository
                        from permissions.service import PermissionService
                        from permissions.repository import PermissionRepository
                        from database import SessionLocal
                        with SessionLocal.begin() as s:
                            AdminService(AdminRepository(s), PermissionService(PermissionRepository(s))).save_admin(
                                AdminRequest(names='Prueba', surnames='Compose', email='%s', password='%s',
                                             permissions=['admins.read','users.status.manage']))
                        """.formatted(ADMIN_EMAIL, ADMIN_PASSWORD);
                stack.run("exec", "-T", "user-service", "python", "-c", seed);
                var first = register(http, users, assets.get("ACCOUNT_E2E_FACE"), assets.get("ACCOUNT_E2E_LIVE_VIDEO"), 1);
                var second = register(http, users, assets.get("ACCOUNT_E2E_FACE"), assets.get("ACCOUNT_E2E_LIVE_VIDEO"), 2);
                var sessions = new HashMap<String, Token>();
                for (var user : java.util.List.of(first, second)) {
                    assertEquals("READY", user.registered().get("accountProvisioningStatus"));
                    var mail = resend.await(user.email(), "Tu código de verificación", 1);
                    var code = stack.sql("users_bank", "SELECT code FROM user_code_verification WHERE user_id='" + user.id() + "'");
                    assertFalse(code.isBlank());
                    assertTrue(mail.path("html").asString().contains(code));
                    Token session = verifyRegistration(http, users, user, code);
                    assertEquals("READY", session.provisioning());
                    sessions.put(user.id(), session);
                    resend.await(user.email(), "Te damos la bienvenida a Banking Planning", 1);
                }
                String sender = sessions.get(first.id()).value();
                String recipient = sessions.get(second.id()).value();
                var source = list(http, accounts + "/products", sender, 200).getFirst();
                var destination = list(http, accounts + "/products", recipient, 200).getFirst();
                assertInitialProduct(source);
                assertInitialProduct(destination);
                assertEquals(first.id(), getJson(http, users + "/users/me", sender, 200).get("id"));
                String operation = verifyRealtime(http, stack, gateway, sender, recipient, loginAdmin(http, users),
                        first.id(), source, destination, temp.resolve("browser.log"));
                assertTrue(resend.await(first.email(), "Transferencia completada", 1).path("html").asString().contains(operation));
                assertEquals("1", stack.sql("transaction", "SELECT count(*) FROM transfer_request"));
                assertEquals("2", stack.sql("account_service", "SELECT count(*) FROM accounts"));
                assertEquals("2", stack.sql("users_bank", "SELECT count(*) FROM user_notification_outbox WHERE event_type='USER_ACTIVATED'"));
                stack.run("down");
                stack.run("up", "-d", "--wait", "--wait-timeout", "300");
                gateway = stack.gateway();
                assertRecoveredInbox(http, gateway + "/api/notification/notifications", sender, operation);
                assertRecoveredInbox(http, gateway + "/api/notification/notifications", recipient, operation);
                assertGatewayOpenApi(http, gateway);
                assertSummary(getJson(http, gateway + "/api/account/accounts/me/summary", sender, 200), "750");
                assertSummary(getJson(http, gateway + "/api/account/accounts/me/summary", recipient, 200), "250");
                assertEquals("1", stack.sql("transaction", "SELECT count(*) FROM transfer_request"));
                assertEquals("7", stack.sql("users_bank", "SELECT count(*) FROM permissions"));
                assertEquals("5", stack.sql("notification_service", "SELECT count(*) FROM notification_delivery WHERE status='SENT'"));
                System.out.println("Compose validated: browser, registration, JWT, STOMP privacy and expiry, replay, ledger, Kafka delivery and restart");
            } finally {
                stack.run("down");
                // Only volumes created by this randomly named test project contain its fixtures.
                for (String volume : command(java.util.List.of("docker", "volume", "ls", "-q", "--filter",
                        "label=com.docker.compose.project=" + project), Map.of()).lines().toList()) {
                    command(java.util.List.of("docker", "volume", "rm", volume), Map.of());
                }
                deleteTree(temp);
            }
        }
    }

    private static String verifyRealtime(HttpClient http, ComposeStack stack, String gateway, String sender,
            String recipient, String admin, String owner, Map<String, Object> source,
            Map<String, Object> destination, Path browserLog) throws Exception {
        String inbox = gateway + "/api/notification/notifications";
        String accounts = gateway + "/api/account";
        send(http, inbox + "/me", "GET", null, null, null, 401);
        send(http, inbox + "/me", "GET", admin, null, null, 403);
        send(http, inbox + "/me?size=101", "GET", sender, null, null, 400);
        send(http, gateway + "/api/notification/send", "POST", admin, null, null, 403);
        assertThrows(java.util.concurrent.CompletionException.class, () -> http.newWebSocketBuilder()
                .subprotocols("v12.stomp").header("Origin", "https://untrusted.example")
                .buildAsync(URI.create(gateway.replaceFirst("^http", "ws") + "/ws/account"), new java.net.http.WebSocket.Listener() {}).join());
        String wsAccount = "/ws/account", wsNotice = "/ws/notifications";
        try (var bad = new StompProbe(http, gateway, wsNotice)) {
            bad.send("CONNECT\naccept-version:1.2\nAuthorization:Bearer invalid\n\n");
            bad.expectPolicyClose();
        }
        try (var bad = new StompProbe(http, gateway, wsAccount)) {
            bad.send("SUBSCRIBE\nid:before\ndestination:/user/queue/movements\n\n");
            bad.expectPolicyClose();
        }
        try (var bad = new StompProbe(http, gateway, wsAccount)) {
            bad.connect(sender);
            bad.send("SUBSCRIBE\nid:forbidden\ndestination:/topic/global\n\n");
            bad.expectPolicyClose();
        }
        try (var bad = new StompProbe(http, gateway, wsAccount)) {
            bad.connect(sender);
            bad.send("SEND\ndestination:/app/admin/products/observe\n\n{}");
            bad.expectPolicyClose();
        }
        verifySocketLifetime(http, stack, gateway, owner);
        try (var debit = new StompProbe(http, gateway, wsAccount);
                var credit = new StompProbe(http, gateway, wsAccount);
                var observed = new StompProbe(http, gateway, wsAccount);
                var notices = new StompProbe(http, gateway, wsNotice)) {
            debit.connect(sender);
            debit.subscribe("/user/queue/movements", "debit");
            credit.connect(recipient);
            credit.subscribe("/user/queue/movements", "credit");
            observed.connect(admin);
            observed.subscribe("/user/queue/admin-movements", "observed");
            observed.observe(source.get("id").toString());
            notices.connect(sender);
            notices.subscribe("/user/queue/notifications", "notices");

            runAdminBrowser(Map.of("mode", "admin-compose", "gateway", gateway, "email", ADMIN_EMAIL,
                    "password", ADMIN_PASSWORD, "target", owner, "productId", source.get("id")), browserLog);
            var funding = movement(debit, source.get("id"), "CREDIT");
            assertEquals(funding, movement(observed, source.get("id"), "CREDIT"));
            assertEquals(funding.get("operationId"), notice(notices).get("operationId"));
            credit.expectQuiet();

            String operation = verifyTransferHttp(http, gateway, sender, recipient, source, destination);
            var sent = movement(debit, source.get("id"), "DEBIT");
            assertEquals(operation, sent.get("operationId"));
            assertEquals("250.0000", sent.get("amount"));
            assertEquals("750.0000", sent.get("balanceAfter"));
            assertEquals(sent, movement(observed, source.get("id"), "DEBIT"));
            assertEquals(operation, movement(credit, destination.get("id"), "CREDIT").get("operationId"));
            var notice = notice(notices);
            assertEquals(operation, notice.get("operationId"));
            String noticeId = notice.get("id").toString();
            assertNull(notice.get("userId"));
            send(http, inbox + "/" + noticeId + "/read", "PATCH", recipient, null, null, 404);
            var read = json(send(http, inbox + "/" + noticeId + "/read", "PATCH", sender, null, null, 200).body());
            assertNotNull(read.get("readAt"));
            assertEquals(read, json(send(http, inbox + "/" + noticeId + "/read", "PATCH", sender, null, null, 200).body()));
            var observedHistory = getJson(http, accounts + "/admin/users/" + owner + "/products/"
                    + source.get("id") + "/history", admin, 200);
            assertTrue(observedHistory.get("content").toString().contains(operation));

            try (var reconnected = new StompProbe(http, gateway, wsNotice)) {
                reconnected.connect(recipient);
                reconnected.subscribe("/user/queue/notifications", "recover");
                assertRecoveredInbox(http, inbox, recipient, operation);
            }

            String replay = stack.sql("account_service", """
                    SELECT jsonb_set(payload, '{eventId}', to_jsonb(gen_random_uuid()))::text
                    FROM account_event_outbox WHERE event_type='PRODUCT_MOVEMENT_CREATED'
                    AND payload->>'movementId'='%s'
                    """.formatted(sent.get("movementId")));
            assertFalse(replay.isBlank());
            stack.run("exec", "-T", "kafka", "bash", "-ec",
                    "printf '%s\\n' \"$1\" | /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:29092 --topic account.movements.created",
                    "replay", replay);
            assertEquals(sent, movement(debit, source.get("id"), "DEBIT"));
            notices.expectQuiet();
            credit.expectQuiet();
            assertRecoveredInbox(http, inbox, sender, operation);
            return operation;
        }
    }

    private static void verifySocketLifetime(HttpClient http, ComposeStack stack, String gateway, String userId) throws Exception {
        String shortToken = stack.run("exec", "-T", "user-service", "python", "-c", """
                from datetime import datetime, timedelta, timezone
                from uuid import UUID
                from security.keys import load_private_key
                from security.tokens import create_access_token
                import jwt
                now = datetime.now(timezone.utc)
                token = create_access_token(UUID('%s'), 'user', 'Prueba STOMP', ['users.read'])
                claims = jwt.decode(token, options={'verify_signature': False})
                claims['exp'] = now + timedelta(seconds=8)
                print(jwt.encode(claims, load_private_key(), algorithm='RS256'))
                """.formatted(userId));
        try (var connected = new StompProbe(http, gateway, "/ws/account");
                var unauthenticated = new StompProbe(http, gateway, "/ws/notifications")) {
            connected.connect(shortToken);
            connected.subscribe("/user/queue/movements", "expires");
            unauthenticated.expectPolicyClose();
            connected.expectPolicyClose();
        }
        try (var expired = new StompProbe(http, gateway, "/ws/account")) {
            expired.send("CONNECT\naccept-version:1.2\nAuthorization:Bearer " + shortToken + "\n\n");
            expired.expectPolicyClose();
        }
    }

    private static Map<?, ?> notice(StompProbe probe) throws Exception {
        var event = json(probe.message());
        assertEquals("NOTIFICATION_CREATED", event.get("eventType"));
        return (Map<?, ?>) event.get("data");
    }

    private static Map<String, Object> movement(StompProbe probe, Object product, String direction) throws Exception {
        var event = json(probe.message());
        assertEquals("PRODUCT_MOVEMENT_CREATED", event.get("eventType"));
        assertNull(event.get("ownerUserId"));
        @SuppressWarnings("unchecked")
        var data = (Map<String, Object>) event.get("data");
        assertEquals(product, data.get("productId"));
        assertEquals(direction, data.get("direction"));
        assertInstanceOf(String.class, data.get("amount"));
        assertInstanceOf(String.class, data.get("balanceAfter"));
        return data;
    }

    private static void assertRecoveredInbox(HttpClient http, String inbox, String token, String operation) throws Exception {
        long matches = 0;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        do {
            var page = getJson(http, inbox + "/me", token, 200);
            var content = (java.util.List<?>) page.get("content");
            matches = content.stream().filter(row -> operation.equals(((Map<?, ?>) row).get("operationId"))).count();
            assertFalse(page.toString().contains("VERIFICATION_CODE"));
            assertTrue(content.stream().anyMatch(row -> "WELCOME".equals(((Map<?, ?>) row).get("type"))));
            if (matches != 0) break;
            Thread.sleep(200);
        } while (System.nanoTime() < deadline);
        assertEquals(1, matches);
    }

    private record ComposeStack(String project, String resendUrl, int gatewayPort) {
        String run(String... args) throws Exception {
            var cli = new java.util.ArrayList<>(java.util.List.of("docker","compose","-p",project,
                    "-f","compose.yaml","-f","account/src/test/resources/compose/test.yaml"));
            cli.addAll(java.util.List.of(args));
            return command(cli, Map.of("COMPOSE_TEST_RESEND_URL",resendUrl, "GATEWAY_PORT", Integer.toString(gatewayPort)));
        }

        String sql(String database, String query) throws Exception {
            return run("exec","-T","postgres","psql","-U","root","-d",database,"-Atqc",query);
        }

        String gateway() throws Exception { return "http://" + run("port","gateway","8080"); }
    }

    private static String command(java.util.List<String> args, Map<String,String> env) throws Exception {
        var builder = new ProcessBuilder(args).directory(ROOT.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT);
        builder.environment().putAll(env);
        var process = builder.start();
        var output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        assertEquals(0,process.waitFor(),"Compose fixture command failed");
        return output;
    }

    @Test
    void adminWeb() throws Exception {
        Path temp=Files.createTempDirectory("admin-web-e2e-");
        var accountDb=PostgreSqlTestConfiguration.newPostgresContainer();
        var userDb=new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("user_service_test").withUsername("postgres").withPassword("user-test-only");
        var redis=new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
        var kafka=new org.testcontainers.kafka.KafkaContainer("apache/kafka:3.7.0");
        Process account=null,user=null,gateway=null;
        try {
            accountDb.start();userDb.start();redis.start();kafka.start();
            Path privateKey=temp.resolve("private.pem"), publicKey=temp.resolve("public.pem");writeKeys(privateKey,publicKey);
            String internal=UUID.randomUUID().toString();
            var userEnv=userEnvironment(userDb,redis,privateKey,publicKey,internal);
            runPython(userEnv,schemaAndPermissionSeed());
            var regressionEnv=new HashMap<>(userEnv);regressionEnv.put("DB_NAME","user_service");
            var tests=startProcess(java.util.List.of(USER.resolve(".venv/bin/python").toString(),"-B","-m","pytest","-q","--tb=short","test/integration/test_admin_web.py","test/test_admin_service.py","test/test_admin_schemas.py","test/test_users_schemas.py"),USER,regressionEnv,temp.resolve("admin-regressions.log"));
            assertTrue(tests.waitFor(90,TimeUnit.SECONDS));
            String result=Files.readString(temp.resolve("admin-regressions.log"));
            System.out.println(result.replaceAll("(?s)Captured.*", "[captured output omitted]"));
            assertEquals(0,tests.exitValue(),"Admin backend regression failed");
            runPython(userEnv, """
                from database import SessionLocal
                from users.models import UserEntity, UserStatus, DocumentType
                from admins.models import AdminEntity, AdminPermissionEntity, AdminStatus
                from permissions.models import PermissionEntity
                from security.passwords import hash_password
                from uuid import UUID,uuid4
                from sqlalchemy import select
                with SessionLocal.begin() as session:
                    password=hash_password('E2eUserPassword123!')
                    for index in range(1,24):
                        session.add(UserEntity(id=UUID('10000000-0000-4000-8000-000000000001') if index==1 else uuid4(),
                            names='<img src=x onerror=window.__adminXss=1>' if index==1 else 'Persona '+str(index),
                            surnames='Panel', email='admin-web-target@example.com' if index==1 else 'admin-web-'+str(index)+'@example.com',
                            document_type=DocumentType.DNI, document=str(90000000+index), phone='999999999',
                            mac_address='admin-web-'+str(index), embedding=[0.0]*128, password_hash=password, status=UserStatus.ACTIVE))
                    readonly=AdminEntity(names='Solo',surnames='Lectura',email='admin-web-readonly@example.com',password_hash=hash_password('E2eAdminPassword123!'),status=AdminStatus.ACTIVE)
                    session.add(readonly);session.flush()
                    permission=session.scalar(select(PermissionEntity).where(PermissionEntity.name=='admins.read'))
                    session.add(AdminPermissionEntity(admin_id=readonly.id,permission_id=permission.id))
                """);
            int accountPort=freePort(),userPort=freePort(),gatewayPort=freePort();
            var accountEnv=accountEnvironment(accountDb,internal,"file:"+publicKey);
            accountEnv.put("KAFKA_BOOTSTRAP_SERVERS",kafka.getBootstrapServers());
            accountEnv.put("ACCOUNT_PORT",Integer.toString(accountPort));accountEnv.put("ACCOUNT_OUTBOX_DISPATCH_ENABLED","false");
            account=startAccount(accountEnv,temp.resolve("account.log"));
            awaitHttp("http://127.0.0.1:"+accountPort+"/v3/api-docs",account);
            userEnv.put("ACCOUNT_BASE_URL","http://127.0.0.1:"+accountPort);userEnv.put("USER_SERVICE_ROOT_PATH","/api/user");
            user=startUser(userEnv,userPort,temp.resolve("user.log"));awaitHttp("http://127.0.0.1:"+userPort+"/docs",user);
            var gatewayEnv=new HashMap<String,String>();
            gatewayEnv.put("GATEWAY_PORT",Integer.toString(gatewayPort));gatewayEnv.put("USER_SERVICE_URL","http://127.0.0.1:"+userPort);
            gatewayEnv.put("ACCOUNT_SERVICE_URL","http://127.0.0.1:"+accountPort);gatewayEnv.put("TRANSACTION_SERVICE_URL","http://127.0.0.1:1");
            gatewayEnv.put("GATEWAY_SECURITY_PUBLIC_KEY","file:"+publicKey);gatewayEnv.put("GATEWAY_SECURITY_ISSUER",ISSUER);gatewayEnv.put("GATEWAY_SECURITY_AUDIENCE",AUDIENCE);
            gateway=startGateway(gatewayEnv,temp.resolve("gateway.log"));String gatewayUrl="http://127.0.0.1:"+gatewayPort;
            awaitHttp(gatewayUrl+"/docs",gateway);
            var http=HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();String target="10000000-0000-4000-8000-000000000001";
            send(http,"http://127.0.0.1:"+accountPort+"/internal/accounts/"+target,"PUT",null,
                "{\"ownerFullName\":\"Titular Panel\",\"email\":\"admin-web-target@example.com\"}".getBytes(StandardCharsets.UTF_8),"application/json",200,Map.of("X-Internal-Token",internal));
            var browserData=new HashMap<String,Object>();browserData.put("gateway",gatewayUrl);browserData.put("mode","admin");
            browserData.put("email",ADMIN_EMAIL);browserData.put("password",ADMIN_PASSWORD);browserData.put("userEmail","admin-web-target@example.com");
            browserData.put("userPassword",USER_PASSWORD);browserData.put("readonlyEmail","admin-web-readonly@example.com");browserData.put("target",target);
            browserData.put("expiredToken",expiredUserToken(userEnv,target));
            runAdminBrowser(browserData,temp.resolve("admin-browser.log"));
            String admin=loginAdmin(http,gatewayUrl+"/api/user");
            var details=getJson(http,gatewayUrl+"/api/account/admin/users/"+target+"/account",admin,200);
            var products=(java.util.List<Map<String,Object>>)details.get("products");
            assertDecimal("13.3456",products.getFirst().get("balance"));
            assertAdminLedger(accountDb);
            stop(account);account=null;accountEnv.put("ACCOUNT_SANDBOX_CREDIT_ENABLED","false");
            account=startAccount(accountEnv,temp.resolve("account-disabled.log"));awaitHttp("http://127.0.0.1:"+accountPort+"/v3/api-docs",account);
            browserData.put("mode","admin-disabled");runAdminBrowser(browserData,temp.resolve("admin-disabled-browser.log"));
            assertAdminLedger(accountDb);
            System.out.println("Admin browser: real login, paginated users, edit/state, products, credit, ambiguity, permissions and disabled sandbox passed");
        } finally {
            stop(gateway);stop(user);stop(account);kafka.stop();redis.stop();userDb.stop();accountDb.stop();deleteTree(temp);
        }
    }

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
        var transactionDb = new PostgreSQLContainer<>("postgres:16-alpine");
        var notificationDb = new PostgreSQLContainer<>("postgres:16-alpine");
        var kafka = new org.testcontainers.kafka.KafkaContainer("apache/kafka:3.7.0");
        ResendTestServer resend = null;
        Process notification = null, relay = null;
        Process transaction = null;
        Process account = null;
        Process user = null;
        Process gateway = null;
        try {
            accountDb.start();
            userDb.start();
            transactionDb.start();
            notificationDb.start();
            kafka.start();
            createNotificationTopics(kafka.getBootstrapServers());
            resend = new ResendTestServer();
            redis.start();
            Path privateKey = temp.resolve("user-private.pem");
            Path publicKey = temp.resolve("user-public.pem");
            writeKeys(privateKey, publicKey);

            Map<String, String> userEnv = userEnvironment(userDb, redis, privateKey, publicKey, internalToken);
            String notificationToken = UUID.randomUUID().toString();
            userEnv.put("NOTIFICATION_INTERNAL_TOKEN", notificationToken);
            userEnv.put("KAFKA_BOOTSTRAP_SERVERS", kafka.getBootstrapServers());
            runPython(userEnv, schemaAndPermissionSeed());
            Map<String, String> regressionEnv = new HashMap<>(userEnv);
            regressionEnv.put("DB_NAME", "user_service");
            runUserRegressions(regressionEnv, temp.resolve("user-regressions.log"));
            var accountEnv = accountEnvironment(accountDb, internalToken, TestAuth.PUBLIC_KEY);

            int accountPort = freePort();
            int userPort = freePort();
            accountEnv.put("ACCOUNT_PORT", Integer.toString(accountPort));
            accountEnv.put("ACCOUNT_OUTBOX_DISPATCH_ENABLED", "true");
            accountEnv.put("KAFKA_BOOTSTRAP_SERVERS", kafka.getBootstrapServers());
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
            relay = startProcess(java.util.List.of(USER.resolve(".venv/bin/python").toString(), "-B", "-m", "notifications.relay"), USER, userEnv, temp.resolve("user-relay.log"));
            int notificationPort = freePort();
            String notificationUrl = "http://127.0.0.1:" + notificationPort;
            var notificationEnv = notificationEnvironment(notificationDb, notificationPort, kafka.getBootstrapServers(), userUrl, notificationToken, resend.url());
            int transactionPort = freePort();
            String transactionUrl = "http://127.0.0.1:" + transactionPort;
            transaction = startTransaction(transactionDb, transactionPort, accountUrl,
                    "file:" + publicKey, temp.resolve("transaction.log"));
            awaitHttp(transactionUrl + "/v3/api-docs", transaction);
            int gatewayPort = freePort();
            Map<String, String> gatewayEnv = new HashMap<>();
            gatewayEnv.put("GATEWAY_PORT", Integer.toString(gatewayPort));
            gatewayEnv.put("USER_SERVICE_URL", userUrl);
            gatewayEnv.put("TRANSACTION_SERVICE_URL", transactionUrl);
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

            UserData first = register(gatewayHttp, userApi, face, liveVideo, 1);
            assertEquals("READY", first.registered().get("accountProvisioningStatus"));
            assertGatewayOpenApi(gatewayHttp, gatewayUrl);
            // Restart the independent User relay after an intention is persisted while it is stopped.
            stop(relay); relay = null;
            // Keep Notification stopped until regeneration: the superseded generation must not be sent.
            send(http, userApi + "/auth/users/" + first.id() + "/activation-code", "POST", null, null, null, 204);
            try (var connection = java.sql.DriverManager.getConnection(userDb.getJdbcUrl(), userDb.getUsername(), userDb.getPassword());
                 var statement = connection.prepareStatement("SELECT count(*) FROM user_notification_outbox WHERE user_id=? AND published_at IS NULL")) {
                statement.setObject(1, UUID.fromString(first.id()));
                try (var rows = statement.executeQuery()) { rows.next(); assertTrue(rows.getInt(1) > 0); }
            }
            relay = startProcess(java.util.List.of(USER.resolve(".venv/bin/python").toString(), "-B", "-m", "notifications.relay"), USER, userEnv, temp.resolve("user-relay-restarted.log"));
            notification = startNotification(notificationEnv, temp.resolve("notification.log"));
            awaitNotification(http, notificationUrl, notificationToken, notification);
            Token firstToken = activate(http, userApi, first, userEnv, resend);
            assertEquals(1, resend.matching(first.email(), "Tu código de verificación").size());
            resend.await(first.email(), "Te damos la bienvenida a Banking Planning", 1);
            assertNotificationCount(notificationDb, "status='SUPPRESSED' AND purpose='ACTIVATION' AND user_id='"+first.id()+"'", 1);
            assertEquals("READY", firstToken.provisioning());
            assertEquals(first.id(), getJson(http, userApi + "/users/me", firstToken.value(), 200).get("id"));
            Token firstFaceToken = loginFace(http, userApi, first, face, liveVideo);
            assertEquals("READY", firstFaceToken.provisioning());
            Map<String, Object> firstSummary = getJson(http, accountApi + "/accounts/me/summary", firstToken.value(), 200);
            assertSummary(firstSummary, "0.0000");
            var firstProducts = list(http, accountApi + "/products", firstToken.value(), 200);
            assertEquals(1, firstProducts.size());
            assertInitialProduct(firstProducts.getFirst());
            assertTrue(list(http, gatewayUrl + "/api/transaction/transfers/recipients/recent", firstToken.value(), 200).isEmpty());

            Token firstRepeat = login(http, userApi, first, USER_PASSWORD);
            assertEquals("READY", firstRepeat.provisioning());
            assertInitialAccountCounts(accountEnv, first.id());
            assertSwaggerBrowser(gatewayUrl, first, temp);
            first = assertDeviceNotification(http, userApi, first, userEnv, resend);
            firstToken = login(http, userApi, first, USER_PASSWORD);

            stop(account);
            account = null;
            UserData second = register(http, userApi, face, liveVideo, 2);
            assertEquals("PENDING", second.registered().get("accountProvisioningStatus"));
            assertUserPersisted(userEnv, second.id());
            assertEquals("PENDING", activate(http, userApi, second, userEnv, resend).provisioning());
            resend.await(second.email(), "Te damos la bienvenida a Banking Planning", 1);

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

            stop(notification); notification = null;
            kafka.getDockerClient().pauseContainerCmd(kafka.getContainerId()).exec();
            try {
            assertPlatformTransfer(http, gatewayUrl, firstToken.value(), secondToken.value(), productA, productB,
                    accountEnv, transactionDb);
            } finally { kafka.getDockerClient().unpauseContainerCmd(kafka.getContainerId()).exec(); }
            notification = startNotification(notificationEnv, temp.resolve("notification-restarted.log"));
            awaitNotification(http, notificationUrl, notificationToken, notification);
            var financial = resend.await(first.email(), "Transferencia completada", 1);
            assertTrue(financial.path("html").asString().contains("Operación:"));
            String operationId = replayFinancialEvent(accountDb, kafka.getBootstrapServers());
            assertTrue(financial.path("html").asString().contains(operationId));
            Thread.sleep(1500);
            assertEquals(1, resend.matching(first.email(), "Transferencia completada").size());
            assertEquals(0, resend.matching(second.email(), "Transferencia completada").size());
            assertPlatformSecurity(http, gatewayUrl, accountUrl, transactionUrl, first, second,
                    firstToken.value(), adminToken, productB, userEnv);
            getJson(http, accountApi + "/products/" + productB.get("id"), firstToken.value(), 409);
            send(http, accountApi + "/products/" + productA.get("id") + "/history", "GET", null,
                    null, null, 401);
            send(http, accountApi + "/admin/transactions", "GET", firstToken.value(),
                    null, null, 403);
            assertInitialAccountCounts(accountEnv, first.id());
            assertInitialAccountCounts(accountEnv, second.id());
            assertOwnerStateNotification(http, accountApi, adminToken, first, resend);
            assertEquals(1, resend.matching(first.email(), "Te damos la bienvenida a Banking Planning").size());
            assertEquals(0, resend.matching(ADMIN_EMAIL, "El estado de tu cuenta cambió").size());
            send(http, gatewayUrl+"/api/notification/notifications/welcome", "POST", firstToken.value(), null, null, 403);
            System.out.println("Notification A-G: real outbox/Kafka/inbox, canonical recipient, expiry generation, device, welcome, financial replay and restart passed; Resend frontier simulated");

        } finally {
            stop(relay);
            stop(notification);
            if (resend != null) resend.close();
            stop(user);
            stop(transaction);
            stop(account);
            stop(gateway);
            redis.stop();
            userDb.stop();
            accountDb.stop();
            transactionDb.stop();
            notificationDb.stop();
            kafka.stop();
            deleteTree(temp);
        }
    }

    @Test
    void transactionTransfer() throws Exception {
        Path temp = Files.createTempDirectory("transaction-e2e-");
        Process account = null, transaction = null, gateway = null;
        try (var accountDb = PostgreSqlTestConfiguration.newPostgresContainer();
                var transactionDb = new PostgreSQLContainer<>("postgres:16-alpine");
                var kafka = new org.testcontainers.kafka.KafkaContainer("apache/kafka:3.7.0")) {
            accountDb.start();
            transactionDb.start();
            kafka.start();
            createNotificationTopics(kafka.getBootstrapServers());
            int gatewayPort = freePort();
            String base = "http://127.0.0.1:" + gatewayPort;
            int accountPort = freePort();
            String accountUrl = "http://127.0.0.1:" + accountPort;
            var accountEnv =
                    accountEnvironment(
                            accountDb, UUID.randomUUID().toString(), TestAuth.PUBLIC_KEY);
            accountEnv.put("ACCOUNT_PORT", String.valueOf(accountPort));
            accountEnv.put("ACCOUNT_OUTBOX_DISPATCH_ENABLED", "true");
            accountEnv.put("KAFKA_BOOTSTRAP_SERVERS", kafka.getBootstrapServers());
            accountEnv.put("REALTIME_ORIGINS", base);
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
            var gatewayEnv =
                    Map.of(
                            "GATEWAY_PORT",
                            String.valueOf(gatewayPort),
                            "ACCOUNT_SERVICE_URL",
                            accountUrl,
                            "ACCOUNT_WS_URL",
                            accountUrl.replaceFirst("^http", "ws"),
                            "REALTIME_ORIGINS",
                            base,
                            "TRANSACTION_SERVICE_URL",
                            transactionUrl,
                            "GATEWAY_SECURITY_PUBLIC_KEY",
                            TestAuth.PUBLIC_KEY,
                            "GATEWAY_SECURITY_ISSUER",
                            ISSUER,
                            "GATEWAY_SECURITY_AUDIENCE",
                            AUDIENCE);
            gateway = startGateway(gatewayEnv, temp.resolve("gateway.log"));
            awaitHttp(base + "/swagger-ui/index.html", gateway);
            HttpClient http = HttpClient.newHttpClient();
            var spec = getJson(http, base + "/openapi/transaction", null, 200);
            assertTrue(((Map<?, ?>) spec.get("paths")).containsKey("/transfers"));
            assertEquals(
                    "/api/transaction",
                    ((java.util.List<Map<String, Object>>) spec.get("servers"))
                            .getFirst()
                            .get("url"));
            String accounts = base + "/api/account";
            String sender = TestAuth.token(UUID.randomUUID(), false),
                    recipient = TestAuth.token(UUID.randomUUID(), false);
            for (String user : java.util.List.of(sender, recipient))
                send(http, accounts + "/accounts", "POST", user, null, null, 201);
            var source = list(http, accounts + "/products", sender, 200).getFirst();
            var dest = list(http, accounts + "/products", recipient, 200).getFirst();
            try (var senderProbe = new StompProbe(http, base, "/ws/account");
                    var recipientProbe = new StompProbe(http, base, "/ws/account")) {
                senderProbe.connect(sender);
                senderProbe.subscribe("/user/queue/movements", "sender");
                recipientProbe.connect(recipient);
                recipientProbe.subscribe("/user/queue/movements", "recipient");
                postJson(http, accounts + "/admin/products/" + source.get("id") + "/credit",
                        TestAuth.token(TestAuth.ADMIN, true), "{\"amount\":1000}", 200);
                assertEquals("SANDBOX_CREDIT", movement(senderProbe, source.get("id"), "CREDIT").get("operationType"));
                String operation = verifyTransferHttp(http, base, sender, recipient, source, dest);
                var debit = movement(senderProbe, source.get("id"), "DEBIT");
                var credit = movement(recipientProbe, dest.get("id"), "CREDIT");
                for (var event : java.util.List.of(debit, credit)) {
                    assertEquals(operation, event.get("operationId"));
                    assertEquals(TRANSFER_DESCRIPTION, event.get("description"));
                }
                senderProbe.expectQuiet();
                recipientProbe.expectQuiet();
            }
            System.out.println("Host transaction validated: real Gateway STOMP, Kafka, ledger and idempotency");
        } finally {
            stop(gateway);
            stop(transaction);
            stop(account);
            deleteTree(temp);
        }
    }

    private static void createNotificationTopics(String bootstrap)throws Exception {
        try(var admin=org.apache.kafka.clients.admin.AdminClient.create(Map.of("bootstrap.servers",bootstrap))){
            var topics=new java.util.ArrayList<org.apache.kafka.clients.admin.NewTopic>();
            for(String name:java.util.List.of("transfer.events","account.status.changed","account.movements.created","user.verification.requested","user.lifecycle.events"))
                topics.add(new org.apache.kafka.clients.admin.NewTopic(name,name.startsWith("user.")?1:2,(short)1).configs(Map.of("retention.ms",name.equals("user.verification.requested")?"300000":"604800000")));
            admin.createTopics(topics).all().get(20,TimeUnit.SECONDS);
        }
    }

    private static Map<String,String> notificationEnvironment(PostgreSQLContainer<?> db,int port,String bootstrap,String userUrl,String token,String resendUrl){
        var env=new HashMap<String,String>();
        env.put("SPRING_DATASOURCE_URL",db.getJdbcUrl());env.put("SPRING_DATASOURCE_USERNAME",db.getUsername());env.put("SPRING_DATASOURCE_PASSWORD",db.getPassword());
        env.put("NOTIFICATION_PORT",String.valueOf(port));env.put("KAFKA_BOOTSTRAP_SERVERS",bootstrap);env.put("USER_SERVICE_URL",userUrl);
        env.put("NOTIFICATION_INTERNAL_TOKEN",token);env.put("RESEND_API_KEY","test-only");env.put("RESEND_FROM_EMAIL","sender@example.test");env.put("RESEND_URL",resendUrl);
        env.put("NOTIFICATION_DELIVERY_POLL_MS","200");return env;
    }

    private static Process startNotification(Map<String,String> env,Path log)throws IOException{
        return startProcess(java.util.List.of("java","-jar",ROOT.resolve("notification/target/notification-0.0.1-SNAPSHOT.jar").toString()),ROOT,env,log);
    }

    private static void awaitNotification(HttpClient http,String base,String token,Process process)throws Exception{
        long until=System.nanoTime()+java.time.Duration.ofSeconds(90).toNanos();
        while(System.nanoTime()<until){
            assertTrue(process.isAlive(),"Notification process stopped during startup");
            try{
                var result=http.send(HttpRequest.newBuilder(URI.create(base+"/v3/api-docs")).header("X-Notification-Token",token)
                    .timeout(java.time.Duration.ofSeconds(2)).GET().build(),HttpResponse.BodyHandlers.discarding());
                if(result.statusCode()==200)return;
            }catch(IOException unavailable){ }
            Thread.sleep(200);
        }
        fail("Notification did not become ready");
    }

    private static void assertNotificationCount(PostgreSQLContainer<?> db,String predicate,int expected)throws Exception{
        long until=System.nanoTime()+java.time.Duration.ofSeconds(45).toNanos();
        while(System.nanoTime()<until){
            try(var connection=java.sql.DriverManager.getConnection(db.getJdbcUrl(),db.getUsername(),db.getPassword());
                var statement=connection.createStatement();var rows=statement.executeQuery("SELECT count(*) FROM notification_delivery WHERE "+predicate)){
                rows.next();if(rows.getInt(1)==expected)return;
            }
            Thread.sleep(100);
        }
        fail("Expected durable notification state was not reached");
    }

    private static UserData assertDeviceNotification(HttpClient http,String base,UserData owner,Map<String,String> userEnv,ResendTestServer resend)throws Exception{
        String device="notif-"+UUID.randomUUID();
        var challenge=postJson(http,base+"/auth/login/credentials/user",null,
            "{\"document\":\""+owner.document()+"\",\"password\":\""+USER_PASSWORD+"\",\"mac_id\":\""+device+"\"}",202);
        String temporary=(String)challenge.get("temporary_credential");
        postJson(http,base+"/auth/device-change/request",null,"{\"temporary_credential\":\""+temporary+"\"}",200);
        resend.await(owner.email(),"Tu código de verificación",2);
        var mail=resend.matching(owner.email(),"Tu código de verificación").stream()
            .filter(n->n.path("html").asString().contains("Cambio de dispositivo")).findFirst().orElseThrow();
        var matcher=Pattern.compile("class=\"bp-code\"[^>]*>([0-9]{6})<").matcher(mail.path("html").asString());
        assertTrue(matcher.find(),"Device notification must contain the generated code (redacted)");
        String code=matcher.group(1);
        postJson(http,base+"/auth/device-change/confirm",null,"{\"temporary_credential\":\""+temporary+"\",\"code\":\""+code+"\"}",200);
        return new UserData(owner.id(),owner.document(),owner.email(),device,owner.registered());
    }

    private static String replayFinancialEvent(PostgreSQLContainer<?> db,String bootstrap)throws Exception{
        String payload;
        try(var connection=java.sql.DriverManager.getConnection(db.getJdbcUrl(),db.getUsername(),db.getPassword());var statement=connection.createStatement();
            var rows=statement.executeQuery("SELECT payload::text FROM account_event_outbox WHERE event_type='TRANSFER_COMPLETED'")){
            assertTrue(rows.next());payload=rows.getString(1);
        }
        try(var producer=new org.apache.kafka.clients.producer.KafkaProducer<String,String>(Map.of(
            "bootstrap.servers",bootstrap,"key.serializer",org.apache.kafka.common.serialization.StringSerializer.class,
            "value.serializer",org.apache.kafka.common.serialization.StringSerializer.class,"acks","all"))){
            producer.send(new org.apache.kafka.clients.producer.ProducerRecord<>("transfer.events","replay",payload)).get(15,TimeUnit.SECONDS);
            var changed=new HashMap<String,Object>(json(payload));changed.put("eventId",UUID.randomUUID().toString());
            var last=producer.send(new org.apache.kafka.clients.producer.ProducerRecord<>("transfer.events","replay",new tools.jackson.databind.ObjectMapper().writeValueAsString(changed))).get(15,TimeUnit.SECONDS);
            awaitNotificationOffset(bootstrap,last.topic(),last.partition(),last.offset());
        }
        return (String)json(payload).get("operationId");
    }

    private static void awaitNotificationOffset(String bootstrap,String topic,int partition,long offset)throws Exception {
        try(var admin=org.apache.kafka.clients.admin.AdminClient.create(Map.of("bootstrap.servers",bootstrap))){
            long until=System.nanoTime()+java.time.Duration.ofSeconds(45).toNanos();
            while(System.nanoTime()<until){
                var offsets=admin.listConsumerGroupOffsets("notification").partitionsToOffsetAndMetadata().get(10,TimeUnit.SECONDS);
                var committed=offsets.get(new org.apache.kafka.common.TopicPartition(topic,partition));
                if(committed!=null&&committed.offset()>offset)return;
                Thread.sleep(100);
            }
            fail("Notification did not durably acknowledge the replay");
        }
    }

    private static void assertOwnerStateNotification(HttpClient http,String accounts,String admin,UserData owner,ResendTestServer resend)throws Exception{
        var account=getJson(http,accounts+"/admin/users/"+owner.id()+"/account",admin,200);
        send(http,accounts+"/admin/users/"+owner.id()+"/accounts/"+account.get("id")+"/status","PATCH",admin,
            "{\"status\":\"SUSPENDED\",\"reason\":\"Integration test\"}".getBytes(StandardCharsets.UTF_8),"application/json",200,
            Map.of("X-Account-Owner-Email",ADMIN_EMAIL));
        resend.await(owner.email(),"El estado de tu cuenta cambió",1);
    }

    private static Process startTransaction(PostgreSQLContainer<?> db, int port, String accountUrl,
                                             String publicKey, Path log) throws IOException {
        return startProcess(java.util.List.of("java", "-jar",
                ROOT.resolve("Transaction/target/Transaction-0.0.1-SNAPSHOT.jar").toString()), ROOT,
                Map.of("TRANSACTION_DB_URL", db.getJdbcUrl(), "TRANSACTION_DB_USERNAME", db.getUsername(),
                        "TRANSACTION_DB_PASSWORD", db.getPassword(), "TRANSACTION_PORT", String.valueOf(port),
                        "ACCOUNT_SERVICE_URL", accountUrl, "TRANSACTION_JWT_PUBLIC_KEY", publicKey,
                        "TRANSACTION_JWT_ISSUER", ISSUER, "TRANSACTION_JWT_AUDIENCE", AUDIENCE), log);
    }

    private static void assertPlatformTransfer(HttpClient http, String gateway, String sender, String recipient,
            Map<String, Object> source, Map<String, Object> destination, Map<String, String> accountEnv,
            PostgreSQLContainer<?> transactionDb) throws Exception {
        String operation = verifyTransferHttp(http, gateway, sender, recipient, source, destination);
        assertTransferPersistence(accountEnv, operation);
        try (var connection = java.sql.DriverManager.getConnection(transactionDb.getJdbcUrl(), transactionDb.getUsername(), transactionDb.getPassword());
                var query = connection.prepareStatement("SELECT (SELECT count(*) FROM transfer_request), (SELECT count(*) FROM outbox_event), user_id FROM transfer_request")) {
            try (var rows = query.executeQuery()) {
                assertTrue(rows.next());
                assertEquals(1, rows.getInt(1));
                assertEquals(2, rows.getInt(2));
                String subject = new String(Base64.getUrlDecoder().decode(sender.split("\\.")[1]), StandardCharsets.UTF_8);
                assertEquals(json(subject).get("sub"), rows.getObject(3).toString());
            }
        }
    }

    private static String verifyTransferHttp(HttpClient http, String gateway, String sender, String recipient,
            Map<String, Object> source, Map<String, Object> destination) throws Exception {
        String accounts = gateway + "/api/account", transfers = gateway + "/api/transaction";
        String key = UUID.randomUUID().toString();
        String body = """
                {"productAccountNumber":"%s","destinationCip":"%s","destinationAccountNumber":"%s","amount":250.00,"currency":"PEN","description":"%s"}
                """.formatted(source.get("cardNumber"), destination.get("cip"), destination.get("cardNumber"), TRANSFER_DESCRIPTION);
        var created = postTransfer(http, transfers, sender, key, body, 201);
        String operation = (String) created.get("operationId");
        assertNotNull(operation);
        assertEquals("COMPLETED", created.get("status"));
        assertEquals(TRANSFER_DESCRIPTION, created.get("description"));
        assertEquals(created, getJson(http, transfers + "/transfers/" + created.get("transferId"), sender, 200));
        var beforeReplay = list(http, transfers + "/transfers/recipients/recent", sender, 200);
        assertEquals(created, postTransfer(http, transfers, sender, key, body, 200));
        postTransfer(http, transfers, sender, key, body.replace("250.00", "251.00"), 409);
        postTransfer(http, transfers, sender, key, body.replace(TRANSFER_DESCRIPTION, "Otro concepto"), 409);
        assertSummary(getJson(http, accounts + "/accounts/me/summary", sender, 200), "750.00");
        assertSummary(getJson(http, accounts + "/accounts/me/summary", recipient, 200), "250.00");
        assertHistoryAndDetail(http, accounts, sender, (String) source.get("id"), operation, "DEBIT");
        assertHistoryAndDetail(http, accounts, recipient, (String) destination.get("id"), operation, "CREDIT");
        var verified = getJson(http, accounts + "/products/destinations/" + destination.get("cip"), sender, 200);
        var recent = list(http, transfers + "/transfers/recipients/recent", sender, 200);
        assertEquals(beforeReplay, recent);
        assertEquals(1, recent.size());
        assertEquals(destination.get("cip"), recent.getFirst().get("destinationCip"));
        assertEquals(destination.get("cardNumber"), recent.getFirst().get("destinationAccountNumber"));
        assertEquals(verified.get("ownerFullName"), recent.getFirst().get("ownerFullName"));
        assertEquals(true, recent.getFirst().get("available"));
        assertTrue(list(http, transfers + "/transfers/recipients/recent", recipient, 200).isEmpty());
        getJson(http, transfers + "/transfers/" + created.get("transferId"), recipient, 404);
        return operation;
    }

    private static void assertPlatformSecurity(HttpClient http, String gateway, String accountUrl, String transactionUrl,
            UserData first, UserData second, String sender, String admin,
            Map<String, Object> destination, Map<String, String> userEnv) throws Exception {
        String expired = expiredUserToken(userEnv, first.id());
        for (String api : java.util.List.of("/api/account/accounts/me/summary", "/api/transaction/transfers/recipients/recent", "/api/user/users/me")) {
            send(http, gateway + api, "GET", null, null, null, 401);
            send(http, gateway + api, "GET", "invalid-token", null, null, 401);
            send(http, gateway + api, "GET", expired, null, null, 401);
        }
        for (String base : java.util.List.of(accountUrl + "/accounts/me/summary", transactionUrl + "/transfers/recipients/recent")) {
            send(http, base, "GET", null, null, null, 401);
            send(http, base, "GET", "invalid-token", null, null, 401);
            send(http, base, "GET", expired, null, null, 401);
        }
        send(http, gateway + "/api/account/transfers", "POST", sender, "{}".getBytes(StandardCharsets.UTF_8), "application/json", 403);
        for (String api : java.util.List.of("/api/account/internal/accounts/" + first.id(),
                "/api/user/internal/accounts/" + first.id(), "/api/transaction/internal/accounts/" + first.id())) {
            send(http, gateway + api, "PUT", admin, null, null, 403);
        }
        for (String api : java.util.List.of("/api/account/accounts/me/summary", "/api/transaction/transfers/recipients/recent")) {
            send(http, gateway + api, "GET", admin, null, null, 403);
        }
        var forged = Map.of("X-User-Id", second.id(), "X-Principal-Type", "admin", "X-User-Type", "admin");
        var summary = send(http, gateway + "/api/account/accounts/me/summary", "GET", sender, null, null, 200, forged);
        assertSummary(json(summary.body()), "750.00");
        var recent = send(http, gateway + "/api/transaction/transfers/recipients/recent", "GET", sender, null, null, 200, forged);
        assertEquals(1, ((java.util.List<?>) Json.parse(recent.body())).size());
        send(http, gateway + "/api/account/products/" + destination.get("id"), "GET", sender, null, null, 409, forged);
        // A permission fixture changes only test rows; the token is still issued by the real login.
        runPython(userEnv, """
                from database import SessionLocal
                from sqlalchemy import text
                with SessionLocal.begin() as s:
                    s.execute(text("DELETE FROM user_permissions WHERE user_id=:id"), {'id': '%s'})
                """.formatted(second.id()));
        String noPermissions = login(http, gateway + "/api/user", second, USER_PASSWORD).value();
        for (String api : java.util.List.of("/api/account/accounts/me/summary", "/api/transaction/transfers/recipients/recent")) {
            send(http, gateway + api, "GET", noPermissions, null, null, 403);
        }
        System.out.println("Platform B-G: real issuer, ownership, replay, balances, events and security passed");
    }

    private static String expiredUserToken(Map<String, String> userEnv, String id) throws Exception {
        String script = """
                from security.tokens import create_access_token
                from uuid import UUID
                print(create_access_token(UUID('%s'), 'user', 'Expired test', ['users.read']))
                """.formatted(id);
        var builder = new ProcessBuilder(USER.resolve(".venv/bin/python").toString(), "-B", "-c", script).directory(USER.toFile());
        builder.environment().putAll(userEnv);
        builder.environment().put("ACCESS_TOKEN_MINUTES", "-2");
        var process = builder.start();
        assertTrue(process.waitFor(30, TimeUnit.SECONDS));
        assertEquals(0, process.exitValue(), "Expired issuer fixture failed");
        return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
    }

    private static void assertSwaggerBrowser(String gateway, UserData user, Path temp) throws Exception {
        Process process = startProcess(java.util.List.of(USER.resolve(".venv/bin/python").toString(), "-B",
                ROOT.resolve("account/src/test/resources/swagger_browser.py").toString()), ROOT, Map.of(), temp.resolve("browser.log"));
        try (var input = process.outputWriter(StandardCharsets.UTF_8)) {
            input.write("{\"gateway\":\"" + gateway + "\",\"document\":\"" + user.document()
                    + "\",\"password\":\"" + USER_PASSWORD + "\",\"mac_id\":\"" + user.mac() + "\"}");
        }
        assertTrue(process.waitFor(90, TimeUnit.SECONDS), "Swagger browser verification timed out");
        String result = Files.readString(temp.resolve("browser.log"));
        assertEquals(0, process.exitValue(), "Swagger browser verification failed: " + result);
        System.out.println(result.trim());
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

    private static void assertAdminLedger(PostgreSQLContainer<?> db) throws Exception {
        try(var c=java.sql.DriverManager.getConnection(db.getJdbcUrl(),db.getUsername(),db.getPassword());var st=c.createStatement();var rows=st.executeQuery("select count(*) from account_movements")) {
            rows.next();assertEquals(2,rows.getInt(1),"Each explicit credit must create exactly one movement");
        }
    }

    private static void runAdminBrowser(Map<String,Object> data,Path log) throws Exception {
        var p=startProcess(java.util.List.of(USER.resolve(".venv/bin/python").toString(),"-B",ROOT.resolve("account/src/test/resources/swagger_browser.py").toString()),ROOT,Map.of(),log);
        try(var input=p.outputWriter(StandardCharsets.UTF_8)){input.write(new tools.jackson.databind.ObjectMapper().writeValueAsString(data));}
        assertTrue(p.waitFor(180,TimeUnit.SECONDS),"Administrative browser timed out");
        String result=Files.readString(log);System.out.println(result.trim());
        assertEquals(0,p.exitValue(),"Administrative browser failed; see safe phase metadata");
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
        var command = java.util.List.of(USER.resolve(".venv/bin/python").toString(), "-B", "-m", "pytest", "-q", "-rs", "--color=no", "--tb=no", "--show-capture=no", "-p", "test.notification_test_reporting",
                "test/test_account_client.py", "test/test_account_provisioning.py", "test/test_auth_service.py",
                "test/test_auth_router.py", "test/test_register_user_integration.py", "test/test_login_lockout.py",
                "test/test_liveness_services.py", "test/test_device_change.py", "test/test_user_activation.py", "test/test_openapi_contract.py", "test/test_notification_outbox.py");
        Process process = startProcess(command, USER, env, log);
        assertTrue(process.waitFor(240, TimeUnit.SECONDS), "User Service regression suite timed out");
        var lines = Files.readAllLines(log);
        String failed = lines.stream().filter(line -> line.contains("FAILED_SAFE "))
                .map(line -> line.substring(line.indexOf("FAILED_SAFE ")+"FAILED_SAFE ".length()).split(" - ", 2)[0]).collect(java.util.stream.Collectors.joining(", "));
        String summary = lines.stream().filter(line -> line.matches(".*\\d+ passed.*"))
                .reduce((first, second) -> second).orElse("User Service regression summary unavailable");
        System.out.println(summary);
        if(process.exitValue()!=0) lines.stream().filter(line->line.matches("\\S+\\.py:[0-9]+: [A-Za-z]+(?:Error|Exception)"))
            .forEach(System.out::println);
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

    private static Token activate(HttpClient http, String base, UserData user, Map<String, String> env, ResendTestServer resend) throws Exception {
        String result = pythonSecret(env, """
                import json
                from sqlalchemy import select
                from database import SessionLocal
                from users.models import UserCodeVerificationEntity, UserEntity
                from uuid import UUID
                with SessionLocal() as s:
                    user=s.get(UserEntity, UUID('%s'))
                    code=s.scalar(select(UserCodeVerificationEntity).where(UserCodeVerificationEntity.user_id==user.id))
                    print(json.dumps({'code':code.code,'email':user.email,'expiresAt':code.expires_at.isoformat()}))
                """.formatted(user.id()));
        var persisted=json(result);
        String code=(String)persisted.get("code");
        var message=resend.await((String)persisted.get("email"),"Tu código de verificación",1);
        assertTrue(message.path("html").asString().contains(code),"Email must contain the persisted code (redacted)");
        String expiry=java.time.OffsetDateTime.parse((String)persisted.get("expiresAt")).atZoneSameInstant(java.time.ZoneId.of("America/Lima"))
            .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss VV"));
        assertTrue(message.path("html").asString().contains(expiry),"Email must contain the actual persisted expiry");
        return verifyRegistration(http, base, user, code);
    }

    private static Token verifyRegistration(HttpClient http, String base, UserData user, String code) throws Exception {
        assertFalse(user.registered().containsKey("access_token"));
        assertEquals("inactive", user.registered().get("status"));
        String context = (String) user.registered().get("registration_token");
        assertNotNull(context, "Registration must return the temporary context");
        send(http, base + "/users/me", "GET", context, null, null, 401);
        String url = base + "/auth/users/" + user.id() + "/verify";
        byte[] body = new tools.jackson.databind.ObjectMapper().writeValueAsBytes(Map.of(
                "code", code, "registration_token", context, "mac_id", user.mac()));
        var response = send(http, url, "PATCH", null, body, "application/json", 200);
        var session = json(response.body());
        assertEquals("bearer", session.get("token_type"));
        var replay = send(http, url, "PATCH", null, body, "application/json", 409);
        assertFalse(json(replay.body()).containsKey("access_token"));
        return new Token((String) session.get("access_token"), (String) session.get("accountProvisioningStatus"));
    }

    private static String pythonSecret(Map<String,String> env,String script)throws Exception {
        var builder=new ProcessBuilder(USER.resolve(".venv/bin/python").toString(),"-B","-c",script).directory(USER.toFile());
        builder.environment().putAll(env);var process=builder.start();
        assertTrue(process.waitFor(30,TimeUnit.SECONDS));assertEquals(0,process.exitValue(),"Private test fixture failed");
        return new String(process.getInputStream().readAllBytes(),StandardCharsets.UTF_8).trim();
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

        var docs = send(http, gatewayUrl + "/docs", "GET", null, null, null, 302);
        assertEquals("/swagger-ui/index.html", docs.headers().firstValue("Location").orElseThrow());
        send(http, gatewayUrl + "/swagger-ui/index.html", "GET", null, null, null, 200);
        assertEquals(true, config.get("persistAuthorization"));
        for (String service : java.util.List.of("user", "account", "transaction")) {
            var spec = getJson(http, gatewayUrl + "/openapi/" + service, null, 200);
            assertEquals(java.util.List.of(Map.of("url", "/api/" + service)), spec.get("servers"));
            var paths = (Map<String, Object>) spec.get("paths");
            assertTrue(paths.keySet().stream().noneMatch(path -> path.contains("internal") || path.startsWith("/api/")));
            var components = (Map<String, Object>) spec.get("components");
            var schemes = (Map<String, Object>) components.get("securitySchemes");
            assertEquals(java.util.Set.of("BearerAuth"), schemes.keySet());
            var bearer = (Map<String, Object>) schemes.get("BearerAuth");
            assertEquals("bearer", bearer.get("scheme"));
            if (service.equals("account")) assertFalse(paths.containsKey("/transfers"));
            if (service.equals("user")) {
                var registration = (Map<String, Object>) ((Map<String, Object>) paths.get("/auth/register/user")).get("post");
                var content = (Map<String, Object>) ((Map<String, Object>) registration.get("requestBody")).get("content");
                assertTrue(content.containsKey("multipart/form-data"));
                assertTrue(((Map<?, ?>) components.get("schemas")).size() > 5);
            }
        }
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
        var matches = content.stream().filter(row -> operationId.equals(row.get("operationId"))).toList();
        assertEquals(1, matches.size());
        Map<String, Object> movement = matches.getFirst();
        assertEquals(direction, movement.get("direction")); assertDecimal("250.0000", movement.get("amount"));
        assertEquals(TRANSFER_DESCRIPTION, movement.get("description"));
        var detail = getJson(http, base + "/products/" + productId + "/movements/" + operationId, bearer, 200);
        assertEquals(operationId, detail.get("operationId")); assertEquals(direction, detail.get("direction"));
        assertDecimal("250.0000", detail.get("amount"));
        assertEquals(TRANSFER_DESCRIPTION, detail.get("description"));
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
