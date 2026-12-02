package com.bup.account.infrastructure.client;


import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UserClient {
/*
    private static final String USER_ID_HEADER = "X-User-Id";

    private final @Qualifier("webUser") WebClient webClient;
    private final CurrentUserPort currentUserPort;

    public UserResponse findById(UUID userId) {
        return webClient.get()
                .uri("/api/users/{userId}", userId)
                .header(USER_ID_HEADER, currentUserPort.getCurrentUserId().toString())
                .retrieve()
                .bodyToMono(UserResponse.class)
                .block();
    }

*/
}
