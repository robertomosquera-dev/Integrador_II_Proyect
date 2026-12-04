package com.integrador.transaction.integration.persistence;

import com.integrador.transaction.config.*;
import com.integrador.transaction.repository.TransferRequestRepository;
import com.integrador.transaction.support.TestAuth;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.test.context.ActiveProfiles("test")
@SpringBootTest
@Import(PostgreSqlTestConfiguration.class)
class RecentRecipientsIT {
    @Autowired TransferRequestRepository requests;
    @Autowired JdbcTemplate db;
    final UUID owner = UUID.randomUUID();
    final Instant older = Instant.parse("2026-12-01T18:30:00Z"), latest = Instant.parse("2026-12-02T18:30:00Z");
    @DynamicPropertySource
    static void security(DynamicPropertyRegistry p) {
        p.add("transaction.security.public-key", () -> TestAuth.PUBLIC_KEY);
        p.add("transaction.security.issuer", () -> TestAuth.ISSUER);
        p.add("transaction.security.audience", () -> TestAuth.AUDIENCE);
    }
    @BeforeEach void clear() { DatabaseCleanup.clear(db); }
    void insert(UUID user, String cip, String number, String status, Instant at) {
        db.update("""
            INSERT INTO transfer_request
            (id,user_id,idempotency_key,product_account_number,destination_cip,destination_account_number,
            amount,currency,status,created_at,updated_at,completed_at,account_operation_id,rejection_code)
            VALUES (?,?,?,'1111111111111111',?,?,10,'PEN',?,now(),now(),?,?,?)
            """, UUID.randomUUID(), user, UUID.randomUUID().toString(), cip, number, status,
                status.equals("COMPLETED") ? java.sql.Timestamp.from(at) : null,
                status.equals("COMPLETED") ? UUID.randomUUID() : null,
                status.equals("REJECTED") ? "INSUFFICIENT_FUNDS" : null);
    }
    @Test void filtersGroupsMaxOrdersAndLimitsInPostgres() {
        String a = "22222222222222222222", b = "33333333333333333333";
        insert(owner, b, "5555555555555555", "COMPLETED", latest);
        insert(owner, "44444444444444444444", "9999999999999999", "COMPLETED", older);
        insert(owner, a, "4444444444444444", "COMPLETED", latest);
        insert(owner, a, "3333333333333333", "COMPLETED", older);
        insert(owner, a, "3333333333333333", "COMPLETED", latest);
        insert(owner, a, "6666666666666666", "PENDING", latest);
        insert(owner, a, "7777777777777777", "REJECTED", latest);
        insert(UUID.randomUUID(), a, "8888888888888888", "COMPLETED", latest);
        var all = requests.findRecentRecipients(owner, 20);
        assertEquals(4, all.size());
        assertEquals("3333333333333333", all.get(0).getDestinationAccountNumber());
        assertEquals(latest, all.get(0).getLastTransferAt());
        assertEquals("4444444444444444", all.get(1).getDestinationAccountNumber());
        assertEquals(b, all.get(2).getDestinationCip());
        assertEquals(latest, all.get(2).getLastTransferAt());
        assertEquals(older, all.get(3).getLastTransferAt());
        assertEquals(1, requests.findRecentRecipients(owner, 1).size());
        assertTrue(requests.findRecentRecipients(UUID.randomUUID(), 10).isEmpty());
    }
}
