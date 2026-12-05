package com.bup.notification.config;

import jakarta.servlet.http.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Configuration
public class InternalSecurityConfiguration implements WebMvcConfigurer {
    private final String token;

    public InternalSecurityConfiguration(@Value("${notification.internal-token:}") String token) {
        this.token = token;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(
                        new HandlerInterceptor() {
                            @Override
                            public boolean preHandle(
                                    HttpServletRequest request,
                                    HttpServletResponse response,
                                    Object handler) {
                                String supplied = request.getHeader("X-Notification-Token");
                                if (token.isBlank()
                                        || supplied == null
                                        || !MessageDigest.isEqual(
                                                token.getBytes(StandardCharsets.UTF_8),
                                                supplied.getBytes(StandardCharsets.UTF_8))) {
                                    response.setStatus(401);
                                    return false;
                                }
                                return true;
                            }
                        })
                .addPathPatterns(
                        "/notifications/**", "/v3/api-docs/**", "/docs", "/docs/", "/scalar/**")
                .excludePathPatterns("/notifications/me", "/notifications/*/read");
    }
}
