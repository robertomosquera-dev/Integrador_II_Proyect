package com.bup.account.infrastructure.security;

import com.bup.account.application.port.out.CurrentUserPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

/**
 * Implementacion simulada del usuario autenticado mientras no exista el JWT.
 * <p>
 * Toma el usuario de la cabecera {@code X-User-Id} si viene, y si no del valor configurado en
 * {@code app.security.stub-user-id}. La cabecera solo existe para poder probar con varios
 * usuarios; cuando se conecte el token, se sustituye esta clase por una que lea el {@code sub}
 * del JWT y ni los casos de uso ni el dominio cambian, porque ambos dependen de
 * {@link CurrentUserPort}.
 */
@Component
public class StubCurrentUserAdapter implements CurrentUserPort {

    static final String USER_HEADER = "X-User-Id";

    static final String EMAIL_HEADER = "X-User-Email";

    static final String FULL_NAME_HEADER = "X-User-Full-Name";

    @Override
    public UUID getCurrentUserId() {
        return header(USER_HEADER).map(UUID::fromString).orElseThrow(()->new RuntimeException("No se encontro el header X-User-Id"));
    }

    @Override
    public String getCurrentUserEmail() {
        return header(EMAIL_HEADER).orElseThrow(()->new RuntimeException("No se encontro el header X-User-Email"));
    }

    @Override
    public String getCurrentUserFullName() {
        return header(FULL_NAME_HEADER).orElseThrow(()->new RuntimeException("No se encontro el header X-User-Full-Name"));
    }

    private java.util.Optional<String> header(String name) {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return java.util.Optional.empty();
        }
        String header = attributes.getRequest().getHeader(name);
        if (header == null || header.isBlank()) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(header);
    }
}
