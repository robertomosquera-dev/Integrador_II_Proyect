package com.integrador.transaction.unit.service;

import com.integrador.transaction.client.AccountClient;
import static com.integrador.transaction.provider.AccountTestData.destination;
import com.integrador.transaction.dto.RecentRecipientProjection;
import com.integrador.transaction.mapper.TransferMapper;
import com.integrador.transaction.repository.TransferRequestRepository;
import com.integrador.transaction.service.*;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RecentRecipientsTest {
    final TransferRequestRepository requests = mock(TransferRequestRepository.class);
    final AccountClient account = mock(AccountClient.class);
    final TransferService service = new TransferService(mock(TransferTransactionService.class), account,
            new TransferMapper(), requests);
    final UUID owner = UUID.randomUUID();
    final String cip = "33333333333333333333", number = "2222222222222222";
    final Instant time = Instant.parse("2026-12-02T18:30:00Z");

    RecentRecipientProjection selected(String cip, String number) {
        return com.integrador.transaction.provider.TransferTestData.recent(cip, number, time);
    }

    @Test
    void enrichesEachSelectedDestinationOnceWithoutMergingNames() {
        String second = "44444444444444444444", secondNumber = "5555555555555555";
        when(requests.findRecentRecipients(owner, 10)).thenReturn(List.of(selected(cip, number), selected(second, secondNumber)));
        when(account.findDestination(cip, "token")).thenReturn(Optional.of(destination(cip, number, "Sergio Pérez")));
        when(account.findDestination(second, "token")).thenReturn(Optional.of(destination(second, secondNumber, "Sergio Pérez")));
        var result = service.recentRecipients(owner, 10, "token");
        assertEquals(2, result.size());
        assertTrue(result.stream().allMatch(r -> r.available() && "Sergio Pérez".equals(r.ownerFullName())));
        assertEquals(time, result.getFirst().lastTransferAt());
        verify(account).findDestination(cip, "token");
        verify(account).findDestination(second, "token");
        verifyNoMoreInteractions(account);
    }

    @Test
    void mismatchedAccountCannotSupplyName() {
        when(requests.findRecentRecipients(owner, 1)).thenReturn(List.of(selected(cip, number)));
        when(account.findDestination(cip, "token")).thenReturn(Optional.of(destination(cip, "9999999999999999", "Other owner")));
        var result = service.recentRecipients(owner, 1, "token").getFirst();
        assertFalse(result.available());
        assertNull(result.ownerFullName());
        assertEquals(number, result.destinationAccountNumber());
        assertEquals(cip, result.destinationCip());
    }

    @Test
    void missingDestinationRemainsInHistory() {
        when(requests.findRecentRecipients(owner, 1)).thenReturn(List.of(selected(cip, number)));
        when(account.findDestination(cip, "token")).thenReturn(Optional.empty());
        var result = service.recentRecipients(owner, 1, "token").getFirst();
        assertFalse(result.available());
        assertNull(result.ownerFullName());
        assertEquals(time, result.lastTransferAt());
    }

    @Test
    void localProgrammingFailureIsNotRemoteUnavailability() {
        when(requests.findRecentRecipients(owner, 1)).thenReturn(List.of(selected(cip, number)));
        when(account.findDestination(cip, "token")).thenThrow(new IllegalStateException("local bug"));
        assertThrows(IllegalStateException.class, () -> service.recentRecipients(owner, 1, "token"));
    }
}
