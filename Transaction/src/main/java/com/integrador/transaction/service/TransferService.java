package com.integrador.transaction.service;

import com.integrador.transaction.dto.*;
import com.integrador.transaction.client.AccountClient;
import com.integrador.transaction.mapper.TransferMapper;

import lombok.RequiredArgsConstructor;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;

import java.util.UUID;
import java.util.List;
import com.integrador.transaction.repository.TransferRequestRepository;
import com.integrador.transaction.client.DestinationProduct;
import com.integrador.transaction.exception.TransferException;

@Service
@RequiredArgsConstructor
public class TransferService {
    private final TransferTransactionService store;
    private final AccountClient account;
    private final TransferMapper mapper;
    private final TransferRequestRepository requests;

    public record Submission(TransferView view, boolean created) {}

    public Submission submit(UUID owner, String key, TransferInput input, String bearer) {
        var reservation = store.reserve(owner, key, input);
        if (!reservation.created()) return new Submission(mapper.toView(reservation.entity()), false);
        return new Submission(execute(owner, mapper.toView(reservation.entity()), bearer), true);
    }

    public TransferView retry(UUID owner, UUID id, String bearer) {
        var view = mapper.toView(store.beginRetry(owner, id));
        return view.status() == TransferStatus.PENDING ? execute(owner, view, bearer) : view;
    }

    public TransferView get(UUID owner, UUID id) {
        return mapper.toView(store.get(owner, id));
    }

    public List<RecentRecipient> recentRecipients(UUID owner, int limit, String bearer) {
        if (limit < 1 || limit > 20) {
            throw new TransferException(TransferException.Kind.BAD_REQUEST);
        }
        return requests.findRecentRecipients(owner, limit).stream()
                .map(row -> {
                    var destination = account.findDestination(row.getDestinationCip(), bearer)
                            .filter(found -> row.getDestinationCip().equals(found.cip())
                                    && row.getDestinationAccountNumber().equals(found.destinationAccountNumber()));
                    return new RecentRecipient(row.getDestinationCip(), row.getDestinationAccountNumber(),
                            destination.map(DestinationProduct::ownerFullName).orElse(null),
                            row.getLastTransferAt(), destination.isPresent());
                })
                .toList();
    }

    private TransferView execute(UUID owner, TransferView view, String bearer) {
        var result = account.execute(view, bearer);
        try {
            return mapper.toView(store.finish(owner, view.transferId(), result));
        } catch (DataAccessException | TransactionException writeFailure) {
            // Commit may have failed after Account executed. Read the durable state in a fresh
            // transaction.
            return get(owner, view.transferId());
        }
    }
}
