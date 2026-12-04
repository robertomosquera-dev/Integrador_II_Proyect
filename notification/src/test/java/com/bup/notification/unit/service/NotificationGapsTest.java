package com.bup.notification.unit.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.bup.notification.client.EmailService;
import com.bup.notification.dto.TransferCompletedEvent;
import com.bup.notification.listener.TransferEventsListener;
import com.bup.notification.service.*;
import com.bup.notification.template.EmailTemplateRenderer;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;

class NotificationGapsTest {
    @Test
    void preservesFourDecimalPlaces() {
        var service =
                new NotificationService(
                        new EmailTemplateRenderer(new DefaultResourceLoader(), "Bank", ""),
                        mock(EmailService.class));
        var email =
                service.prepareTransferCompleted(
                        TransferCompletedEvent.builder()
                                .email("test@example.test")
                                .amount(new BigDecimal("0.0001"))
                                .currency("PEN")
                                .date(LocalDateTime.of(2026, 12, 3, 12, 0))
                                .build());
        assertTrue(email.html().contains("0,0001"));
    }

    @Test
    void jsonNullIsDiagnosed() {
        var inbox = mock(DeliveryInbox.class);
        var listener =
                new TransferEventsListener(new EventIntakeService(new ObjectMapper(), inbox));
        assertDoesNotThrow(() -> listener.onTransferCompleted("null"));
        verify(inbox)
                .reject(eq("transfer.events"), eq("TRANSFER_COMPLETED"), eq("null"), anyString());
    }
}
