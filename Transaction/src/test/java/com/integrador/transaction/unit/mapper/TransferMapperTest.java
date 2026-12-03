package com.integrador.transaction.unit.mapper;

import com.integrador.transaction.entity.TransferRequestEntity;
import com.integrador.transaction.dto.TransferStatus;
import com.integrador.transaction.mapper.TransferMapper;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.UUID;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class TransferMapperTest {
    @Test
    void preservesPublicDataWithoutExposingOwnerOrClientKey() {
        var id = UUID.randomUUID();
        var operation = UUID.randomUUID();
        var time = Instant.parse("2026-12-02T18:30:00Z");
        var row = TransferRequestEntity.builder().id(id).userId(UUID.randomUUID())
                .idempotencyKey("private-key").status(TransferStatus.COMPLETED)
                .productAccountNumber("1111111111111111").destinationCip("33333333333333333333")
                .destinationAccountNumber("2222222222222222").amount(new BigDecimal("10.00"))
                .currency("PEN").description("Lunch").accountOperationId(operation)
                .createdAt(time).updatedAt(time).completedAt(time).build();
        var view = new TransferMapper().toView(row);
        assertEquals(id, view.transferId());
        assertEquals(operation, view.operationId());
        assertEquals(time, view.completedAt());
        assertEquals(row.getDestinationCip(), view.destinationCip());
        assertEquals(row.getDestinationAccountNumber(), view.destinationAccountNumber());
        assertEquals(row.getAmount(), view.amount());
        assertEquals("PEN", view.currency());
        assertEquals("Lunch", view.description());
        assertEquals(row.getStatus(), view.status());
    }
}
