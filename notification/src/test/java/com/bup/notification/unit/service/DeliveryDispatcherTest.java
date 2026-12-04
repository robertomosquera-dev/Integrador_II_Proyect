package com.bup.notification.unit.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.bup.notification.client.*;
import com.bup.notification.dto.*;
import com.bup.notification.exception.RemoteServiceException;
import com.bup.notification.service.*;

import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

class DeliveryDispatcherTest {
    private final DeliveryTransactionService transactions = mock(DeliveryTransactionService.class);
    private final UserRecipientClient users = mock(UserRecipientClient.class);
    private final NotificationService templates = mock(NotificationService.class);
    private final EmailService email = mock(EmailService.class);
    private final DeliveryDispatcher dispatcher =
            new DeliveryDispatcher(
                    transactions, users, templates, email, 2, Duration.ofSeconds(60));

    private QueuedDelivery code(String body) {
        return new QueuedDelivery(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "ACTIVATION",
                Instant.now().plusSeconds(240),
                "USER_VERIFICATION_CODE_REQUESTED",
                "{}",
                body == null ? null : "owner@example.test",
                "subject",
                "html",
                body,
                1);
    }

    @Test
    void unavailableUserNeverPermitsAnAssumedValidCode() {
        var row = code("frozen");
        when(transactions.reserve(any())).thenReturn(Optional.of(row), Optional.empty());
        when(users.resolve(row))
                .thenThrow(new RemoteServiceException("USER_UNAVAILABLE", true, Duration.ZERO));
        new DeliveryDispatcher(transactions, users, templates, email, 1, Duration.ofSeconds(60))
                .dispatch();
        verify(transactions)
                .finish(eq(row), eq("PENDING"), isNull(), eq("USER_UNAVAILABLE"), any());
        verifyNoInteractions(email);
    }

    @Test
    void everyCodeRetryRevalidatesEvenAFrozenProviderBody() {
        var row = code("frozen");
        when(transactions.reserve(any()))
                .thenReturn(Optional.of(row), Optional.empty(), Optional.of(row), Optional.empty());
        when(users.resolve(row))
                .thenReturn(
                        Optional.of(
                                new Recipient(row.userId(), "owner@example.test", "Owner", true)),
                        Optional.of(
                                new Recipient(row.userId(), "owner@example.test", "Owner", false)));
        when(email.sendPrepared("frozen", row.id().toString()))
                .thenThrow(
                        new RemoteServiceException(
                                "RESEND_HTTP_429", true, Duration.ofSeconds(30)));
        dispatcher.dispatch();
        dispatcher.dispatch();
        verify(users, times(2)).resolve(row);
        verify(email, times(1)).sendPrepared("frozen", row.id().toString());
        verify(transactions)
                .finish(
                        eq(row),
                        eq("SUPPRESSED"),
                        isNull(),
                        eq("RECIPIENT_OR_GENERATION_UNAVAILABLE"),
                        any());
    }

    @Test
    void changedCanonicalAddressDoesNotRewriteFrozenDelivery() {
        var row = code("frozen");
        when(transactions.reserve(any())).thenReturn(Optional.of(row), Optional.empty());
        when(users.resolve(row))
                .thenReturn(
                        Optional.of(
                                new Recipient(
                                        row.userId(), "changed@example.test", "Owner", true)));
        dispatcher.dispatch();
        verify(transactions)
                .finish(
                        eq(row),
                        eq("SUPPRESSED"),
                        isNull(),
                        eq("RECIPIENT_OR_GENERATION_UNAVAILABLE"),
                        any());
        verifyNoInteractions(email);
    }

    @Test
    void localProgrammingErrorPropagatesForLeaseRecovery() {
        var row = code(null);
        when(transactions.reserve(any())).thenReturn(Optional.of(row));
        when(users.resolve(row))
                .thenReturn(
                        Optional.of(
                                new Recipient(row.userId(), "owner@example.test", "Owner", true)));
        when(templates.prepareEvent(any(), any()))
                .thenThrow(new IllegalStateException("local failure"));
        assertThrows(IllegalStateException.class, dispatcher::dispatch);
        verify(transactions, never()).finish(any(), any(), any(), any(), any());
        verifyNoInteractions(email);
    }
}
