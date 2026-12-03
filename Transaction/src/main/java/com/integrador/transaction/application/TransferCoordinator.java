package com.integrador.transaction.application;

import com.integrador.transaction.http.AccountClient;
import com.integrador.transaction.persistence.TransferStore;

import lombok.RequiredArgsConstructor;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TransferCoordinator {
    private final TransferStore store;
    private final AccountClient account;

    public record Submission(TransferView view, boolean created) {}

    public Submission submit(UUID owner, String key, TransferInput input, String bearer) {
        var reservation = store.reserve(owner, key, input);
        if (!reservation.created()) return new Submission(reservation.view(), false);
        return new Submission(execute(owner, reservation.view(), bearer), true);
    }

    public TransferView retry(UUID owner, UUID id, String bearer) {
        var view = store.beginRetry(owner, id);
        return view.status() == TransferStatus.PENDING ? execute(owner, view, bearer) : view;
    }

    private TransferView execute(UUID owner, TransferView view, String bearer) {
        var result = account.execute(view, bearer);
        try {
            return store.finish(owner, view.transferId(), result);
        } catch (DataAccessException | TransactionException writeFailure) {
            // Commit may have failed after Account executed. Read the durable state in a fresh
            // transaction.
            return store.get(owner, view.transferId());
        }
    }
}
