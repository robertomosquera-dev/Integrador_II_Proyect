package com.bup.notification.listener;

import com.bup.notification.service.EventIntakeService;

import lombok.RequiredArgsConstructor;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UserVerificationListener {
    private final EventIntakeService intake;

    @KafkaListener(topics = "user.verification.requested")
    public void onVerification(String payload) {
        intake.receive("user.verification.requested", "USER_VERIFICATION_CODE_REQUESTED", payload);
    }
}
