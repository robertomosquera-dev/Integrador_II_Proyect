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
    /** Development-only confirmation of Spring resolution; never prints credential values. */
    @Bean
    @org.springframework.context.annotation.Profile("dev")
    public org.springframework.boot.ApplicationRunner developmentConfigurationCheck(
            @Value("${resend.api-key:}") String key,
            @Value("${resend.from.email:}") String from,
            @Value("${notification.internal-token:}") String internal,
            @Value("${resend.url:https://api.resend.com/emails}") java.net.URI endpoint) {
        return args -> {
            if (key.isBlank() || from.isBlank() || internal.isBlank())
                throw new IllegalStateException("Notification dev configuration requires Resend key, sender and internal credential");
            org.slf4j.LoggerFactory.getLogger(ResendConfig.class).info(
                    "Development Notification properties resolved: resendKeyPresent=true senderPresent=true internalCredentialPresent=true realResendEndpoint={}",
                    java.net.URI.create("https://api.resend.com/emails").equals(endpoint));
        };
    }

}
