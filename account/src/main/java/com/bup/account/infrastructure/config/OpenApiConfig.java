package com.bup.account.infrastructure.config;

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
    public OpenAPI accountServiceOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Account Service API")
                .version("v1")
                .description("""
                        Cuentas, productos, transferencias y auditoria de estados.

                        Autenticación mediante Authorization: Bearer con JWT RS256 de User Service. \
                        Las rutas internas requieren X-Internal-Token."""));
    }

    /**
     * La UI la sirve el starter de Scalar en /scalar; este alias mantiene viva la ruta /docs.
     */
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/docs", "/scalar");
        registry.addRedirectViewController("/docs/", "/scalar");
    }
}
