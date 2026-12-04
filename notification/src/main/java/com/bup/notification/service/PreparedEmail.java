package com.bup.notification.service;

public record PreparedEmail(String recipient, String subject, String html) {}
