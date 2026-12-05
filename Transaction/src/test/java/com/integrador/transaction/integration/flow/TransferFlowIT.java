package com.integrador.transaction.integration.flow;

import static com.integrador.transaction.provider.TransferTestData.input;

import static org.junit.jupiter.api.Assertions.*;

import com.integrador.transaction.config.PostgreSqlTestConfiguration;
import com.integrador.transaction.support.TestAuth;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.*;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

@org.springframework.test.context.ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgreSqlTestConfiguration.class)
class TransferFlowIT {
    static final UUID OWNER = UUID.randomUUID();
    static final String USER = TestAuth.token(OWNER, false);
    static final ObjectMapper JSON = new ObjectMapper();
    static final String BODY = JSON.writeValueAsString(input("10.0", "Lunch"));
    static final String SECOND_USER = TestAuth.token(UUID.randomUUID(), false);
    static final ConcurrentMap<String, UUID> executed = new ConcurrentHashMap<>();
    static final AtomicInteger calls = new AtomicInteger();
    static final Queue<JsonNode> accountRequests = new ConcurrentLinkedQueue<>();
    static volatile String behavior;
    static volatile CountDownLatch entered, release;
    static HttpServer account;
    @Autowired JdbcTemplate db;
    @LocalServerPort int port;
    final HttpClient http = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry props) throws Exception {
        account = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        account.createContext(
                "/transfers",
                exchange -> {
                    try (exchange) {
                        calls.incrementAndGet();
                        assertTrue(
                                List.of("Bearer " + USER, "Bearer " + SECOND_USER)
                                        .contains(
                                                exchange.getRequestHeaders()
                                                        .getFirst("Authorization")));
                        String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
                        UUID.fromString(key);
                        accountRequests.add(JSON.readTree(exchange.getRequestBody()));
                        String mode = behavior;
                        int status = 200;
                        String body;
                        if ("unauthenticated".equals(mode)) {
                            status = 401;
                            body = "{}";
                        } else if ("reject".equals(mode)) {
                            status = 409;
                            body = "{\"code\":\"INSUFFICIENT_FUNDS\"}";
                        } else {
                            UUID operation = executed.computeIfAbsent(key, k -> UUID.randomUUID());
                            if ("lost".equals(mode)) return;
                            if ("wait".equals(mode)) {
                                entered.countDown();
                                try {
                                    release.await(5, TimeUnit.SECONDS);
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                }
                            }
                            body = "{\"operationId\":\"" + operation + "\"}";
                            if ("ambiguous".equals(mode)) body = "{}";
                        }
                        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                        exchange.getResponseHeaders().set("Content-Type", "application/json");
                        exchange.sendResponseHeaders(status, bytes.length);
                        exchange.getResponseBody().write(bytes);
                    }
                });
        account.start();
        props.add(
                "transaction.account.url",
                () -> "http://127.0.0.1:" + account.getAddress().getPort());
        props.add("transaction.account.read-timeout", () -> "1s");
        props.add("transaction.security.public-key", () -> TestAuth.PUBLIC_KEY);
        props.add("transaction.security.issuer", () -> TestAuth.ISSUER);
        props.add("transaction.security.audience", () -> TestAuth.AUDIENCE);
    }

    @AfterAll
    static void close() {
        if (account != null) account.stop(0);
    }

    @BeforeEach
    void reset() {
        com.integrador.transaction.config.DatabaseCleanup.clear(db);
        executed.clear();
        accountRequests.clear();
        calls.set(0);
        behavior = "ok";
        entered = new CountDownLatch(1);
        release = new CountDownLatch(1);
    }

    record Reply(int status, JsonNode data) {
        String id() {
            return data.path("transferId").asString();
        }
    }

    Reply send(String path, String method, String body, String key, String token) throws Exception {
        var req =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/transfers" + path))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/json");
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (key != null) req.header("Idempotency-Key", key);
        var res =
                http.send(
                        req.method(
                                        method,
                                        body == null
                                                ? HttpRequest.BodyPublishers.noBody()
                                                : HttpRequest.BodyPublishers.ofString(body))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        return new Reply(res.statusCode(), res.body().isBlank() ? null : JSON.readTree(res.body()));
    }

    Reply create(String body) throws Exception {
        return send("", "POST", body, "mobile-key", USER);
    }

    Reply retry(Reply r) throws Exception {
        return send("/" + r.id() + "/retry", "POST", null, null, USER);
    }

    int events() {
        return db.queryForObject(
                "select count(*) from outbox_event where published_at is null", Integer.class);
    }

    @Test
    void contextLoads() {
        assertEquals(0, events());
    }

    @Test
    void confirmedReplayConflictAndOwnership() throws Exception {
        var first = create(BODY);
        assertEquals(201, first.status);
        assertEquals(
                executed.get(first.id()).toString(), first.data.path("operationId").asString());
        assertEquals("COMPLETED", first.data.path("status").asString());
        assertEquals(200, create(BODY.replace("10.0", "10.00")).status);
        assertEquals(409, create(BODY.replace("Lunch", "Dinner")).status);
        assertEquals(200, retry(first).status);
        String other = TestAuth.token(UUID.randomUUID(), false);
        assertEquals(404, send("/" + first.id(), "GET", null, null, other).status);
        assertEquals(404, send("/" + first.id() + "/retry", "POST", null, null, other).status);
        assertEquals(200, send("/" + first.id(), "GET", null, null, USER).status);
        assertEquals(2, events());
        assertEquals(1, calls.get());
    }

    @Test
    void forwardsPersistedDescriptionOnEveryExecutionAttempt() throws Exception {
        String description = "  Pago del almuerzo  ";
        behavior = "lost";
        var pending = create(JSON.writeValueAsString(input("10.0", description)));
        assertEquals(202, pending.status);
        assertEquals(description, db.queryForObject("SELECT description FROM transfer_request", String.class));

        behavior = "ok";
        assertEquals(200, retry(pending).status);
        var expected = JSON.readTree("""
                {
                  "productAccountNumber":"1111111111111111",
                  "destinationCip":"33333333333333333333",
                  "destinationAccountNumber":"2222222222222222",
                  "amount":10.0000,
                  "description":"  Pago del almuerzo  "
                }
                """);
        assertEquals(List.of(expected, expected), List.copyOf(accountRequests));
        assertEquals(1, executed.size());
    }

    @Test
    void omittedDescriptionDoesNotPreventExecution() throws Exception {
        var response = create(JSON.writeValueAsString(input("10.00", null)));
        assertEquals(201, response.status);
        assertTrue(accountRequests.element().path("description").isMissingNode()
                || accountRequests.element().path("description").isNull());
        assertTrue(response.data.path("description").isNull());
    }

    @Test
    void clientKeyIsScopedToOwner() throws Exception {
        var first = create(BODY);
        var second = send("", "POST", BODY, "mobile-key", SECOND_USER);
        assertEquals(201, second.status);
        assertNotEquals(first.id(), second.id());
        assertEquals(2, executed.size());
    }

    @Test
    void definitiveRejectionIsFinal() throws Exception {
        behavior = "reject";
        var rejected = create(BODY);
        assertEquals(409, rejected.status);
        assertEquals("REJECTED", rejected.data.path("status").asString());
        assertEquals(409, retry(rejected).status);
        assertEquals(1, calls.get());
        assertEquals(2, events());
    }

    @Test
    void retryCanPersistDefinitiveRejectionAfterAccountDidNotAuthenticate() throws Exception {
        behavior = "unauthenticated";
        var pending = create(BODY);
        assertEquals(202, pending.status);
        behavior = "reject";
        var rejected = retry(pending);
        assertEquals(409, rejected.status);
        assertEquals("INSUFFICIENT_FUNDS", rejected.data.path("rejectionCode").asString());
        assertEquals(2, events());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"lost", "ambiguous"})
    void recoversSameExecution(String mode) throws Exception {
        behavior = mode;
        var pending = create(BODY);
        assertEquals(202, pending.status);
        assertEquals(1, events());
        behavior = "ok";
        assertEquals(
                executed.get(pending.id()).toString(),
                retry(pending).data.path("operationId").asString());
        assertEquals(1, executed.size());
        assertEquals(2, events());
    }

    @Test
    void declineCannotOverwritePreviouslyUnconfirmedExecution() throws Exception {
        behavior = "lost";
        var pending = create(BODY);
        behavior = "reject";
        assertEquals(202, retry(pending).status);
        assertEquals(1, events());
        behavior = "ok";
        assertEquals(
                executed.get(pending.id()).toString(),
                retry(pending).data.path("operationId").asString());
    }

    @Test
    void concurrentReplaySeesCommittedReservationAndTimeoutIsPending() throws Exception {
        behavior = "wait";
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> create(BODY));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            try {
                assertEquals(202, create(BODY).status);
                assertEquals(202, first.get(4, TimeUnit.SECONDS).status);
            } finally {
                release.countDown();
            }
            assertEquals(1, calls.get());
            assertEquals(1, events());
        }
    }

    @Test
    void concurrentInsertsReserveOneRequest() throws Exception {
        var start = new CyclicBarrier(2);
        Callable<Reply> submit =
                () -> {
                    start.await(5, TimeUnit.SECONDS);
                    return create(BODY);
                };
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var left = pool.submit(submit);
            var right = pool.submit(submit);
            var first = left.get(10, TimeUnit.SECONDS);
            var second = right.get(10, TimeUnit.SECONDS);
            assertEquals(first.id(), second.id());
            assertTrue(first.status == 201 || second.status == 201);
            assertTrue(
                    List.of(200, 202).contains(first.status)
                            || List.of(200, 202).contains(second.status));
            assertEquals(1, calls.get());
            assertEquals(2, events());
        }
    }

    @Test
    void terminalOutboxFailureRollsBackStateAndRetryRecovers() throws Exception {
        db.execute(
                "alter table outbox_event add constraint injected check(event_type <>"
                        + " 'TransferRequestCompleted')");
        Reply pending;
        try {
            pending = create(BODY);
        } finally {
            db.execute("alter table outbox_event drop constraint injected");
        }
        assertEquals(202, pending.status);
        assertEquals(1, events());
        assertEquals(
                "PENDING",
                send("/" + pending.id(), "GET", null, null, USER).data.path("status").asString());
        assertEquals(200, retry(pending).status);
        assertEquals(1, executed.size());
        assertEquals(2, events());
    }

    @Test
    void authorizationAndInvalidRequestsStopBeforeExecution() throws Exception {
        assertEquals(401, send("", "POST", BODY, "key", null).status);
        assertEquals(403, send("", "POST", BODY, "key", TestAuth.token(OWNER, true)).status);
        assertEquals(
                403,
                send(
                                "",
                                "POST",
                                BODY,
                                "key",
                                TestAuth.token(
                                        OWNER,
                                        "user",
                                        List.of("users.read"),
                                        Map.of(),
                                        TestAuth.KEYS))
                        .status);
        assertEquals(400, send("", "POST", BODY, null, USER).status);
        assertEquals(400, create(BODY.replace("10.0", "1.00001")).status);
        assertEquals(0, calls.get());
        assertEquals(0, events());
    }
}
