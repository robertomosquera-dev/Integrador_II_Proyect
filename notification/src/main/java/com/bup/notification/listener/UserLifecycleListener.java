package com.bup.notification.listener;

import com.bup.notification.service.EventIntakeService;

import lombok.RequiredArgsConstructor;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UserLifecycleListener {
    private final EventIntakeService intake;

    @KafkaListener(topics = "user.lifecycle.events")
    public void onActivated(String payload) {
        intake.receive("user.lifecycle.events", "USER_ACTIVATED", payload);
    }
}
