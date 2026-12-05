package com.bup.notification.dto;

import java.util.List;

public record PersonalNotificationPage(List<PersonalNotification> content, int page, int size,
        long totalElements, long totalPages) {}
