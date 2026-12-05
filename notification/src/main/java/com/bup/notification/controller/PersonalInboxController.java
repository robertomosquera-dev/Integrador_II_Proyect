package com.bup.notification.controller;

import com.bup.notification.dto.PersonalNotification;
import com.bup.notification.dto.PersonalNotificationPage;
import com.bup.notification.service.PersonalInbox;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/notifications")
@SecurityRequirement(name = "BearerAuth")
public class PersonalInboxController {
    private final PersonalInbox inbox;

    public PersonalInboxController(PersonalInbox inbox) {
        this.inbox = inbox;
    }

    @GetMapping("/me")
    public PersonalNotificationPage find(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return inbox.page(UUID.fromString(jwt.getSubject()), page, size);
    }

    @PatchMapping("/{notificationId}/read")
    public ResponseEntity<PersonalNotification> markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID notificationId) {
        return ResponseEntity.of(inbox.markRead(UUID.fromString(jwt.getSubject()), notificationId));
    }
}
