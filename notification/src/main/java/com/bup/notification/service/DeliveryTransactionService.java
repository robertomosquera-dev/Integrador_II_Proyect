package com.bup.notification.service;

import com.bup.notification.dto.QueuedDelivery;
import com.bup.notification.repository.DeliveryRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class DeliveryTransactionService {
    private final DeliveryRepository repository;

    @Transactional
    public Optional<QueuedDelivery> reserve(Duration lease) {
        return repository.reserve(lease);
    }

    @Transactional
    public boolean freeze(
            QueuedDelivery row, String email, String subject, String html, String body) {
        return repository.freeze(row, email, subject, html, body);
    }

    @Transactional
    public boolean finish(
            QueuedDelivery row, String status, String provider, String error, Duration delay) {
        return repository.finish(row, status, provider, error, delay);
    }

    @Transactional
    public void purge() {
        repository.purge();
    }
}
