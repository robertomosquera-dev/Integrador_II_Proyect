package com.integrador.transaction.mapper;
import com.integrador.transaction.dto.TransferView;
import com.integrador.transaction.entity.TransferRequestEntity;
import org.springframework.stereotype.Component;
@Component
public class TransferMapper {
    public TransferView toView(TransferRequestEntity row) {
        return new TransferView(
                row.getId(),
                row.getStatus(),
                row.getProductAccountNumber(),
                row.getDestinationCip(),
                row.getDestinationAccountNumber(),
                row.getAmount(),
                row.getCurrency(),
                row.getDescription(),
                row.getAccountOperationId(),
                row.getRejectionCode(),
                row.getCreatedAt(),
                row.getUpdatedAt(),
                row.getCompletedAt());
    }

}
