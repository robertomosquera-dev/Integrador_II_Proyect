package com.bup.notification.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Metadatos de la especificacion OpenAPI que consume la UI de Scalar. */
@Configuration
public class OpenApiConfig implements WebMvcConfigurer {

    @Bean
    public OpenAPI notificationServiceOpenApi() {
        return new OpenAPI().components(new io.swagger.v3.oas.models.Components().addSecuritySchemes(
                "BearerAuth", new io.swagger.v3.oas.models.security.SecurityScheme()
                        .type(io.swagger.v3.oas.models.security.SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .info(
                        new Info()
                                .title("Notification Service API")
                                .version("v1")
                                .description(
                                        """
Envio de las notificaciones por correo de la plataforma.

Cada endpoint simula el evento que mas adelante llegara por Kafka: recibe los \
datos ya resueltos por el servicio que los origina, elige su plantilla y envia \
el correo. Aqui no se generan codigos, no se ejecutan transferencias y no se \
clasifica el fraude."""));
    }

    /** La UI la sirve el starter de Scalar en /scalar; este alias mantiene viva la ruta /docs. */
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/docs", "/scalar");
        registry.addRedirectViewController("/docs/", "/scalar");
    }
}
