package com.bup.notification.listener;

import com.bup.notification.service.EventIntakeService;

import lombok.RequiredArgsConstructor;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TransferEventsListener {
    private final EventIntakeService intake;

    @KafkaListener(topics = "transfer.events")
    public void onTransferCompleted(String payload) {
        intake.receive("transfer.events", "TRANSFER_COMPLETED", payload);
    }
}
