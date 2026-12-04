package com.bup.notification.unit.controller;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bup.notification.config.InternalSecurityConfiguration;
import com.bup.notification.controller.NotificationController;
import com.bup.notification.service.NotificationService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(
        value = NotificationController.class,
        properties = {"notification.manual.enabled=false", "notification.internal-token=test-only"})
@Import(InternalSecurityConfiguration.class)
class ManualDisabledTest {
    @MockitoBean NotificationService notifications;
    @Autowired MockMvc mvc;

    @Test
    void disabledEvenWithValidCredential() throws Exception {
        mvc.perform(
                        post("/notifications/welcome")
                                .header("X-Notification-Token", "test-only")
                                .contentType("application/json")
                                .content("{}"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(notifications);
    }
}
