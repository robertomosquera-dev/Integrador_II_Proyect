package com.bup.notification.dto;

import java.util.UUID;

public record Recipient(UUID userId, String email, String fullName, boolean valid) {}
