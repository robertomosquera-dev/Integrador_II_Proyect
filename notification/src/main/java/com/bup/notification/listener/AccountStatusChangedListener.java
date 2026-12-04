package com.bup.notification.listener;

import com.bup.notification.service.EventIntakeService;

import lombok.RequiredArgsConstructor;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AccountStatusChangedListener {
    private final EventIntakeService intake;

    @KafkaListener(topics = "account.status.changed")
    public void onAccountStatusChanged(String payload) {
        intake.receive("account.status.changed", "ACCOUNT_STATUS_CHANGED", payload);
    }
}
