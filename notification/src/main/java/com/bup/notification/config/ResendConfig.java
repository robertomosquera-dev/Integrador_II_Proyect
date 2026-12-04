package com.bup.notification.config;

import com.resend.Resend;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cliente de Resend.
 *
 * <p>La credencial se lee de {@code resend.api-key}, que a su vez viene de la variable de entorno
 * {@code RESEND_API_KEY}. Nunca se registra en logs ni se devuelve en las respuestas.
 */
@Configuration
public class ResendConfig {

    @Bean
    public Resend resend(@Value("${resend.api-key:}") String apiKey) {
        return new Resend(apiKey);
    }
}
