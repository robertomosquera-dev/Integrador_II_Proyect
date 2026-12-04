package org.app.gateway;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;
import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.uri;
import static org.springframework.web.servlet.function.RequestPredicates.GET;

@Configuration
@Profile("docker")
class DockerFrontendConfiguration {
    @Bean
    RouterFunction<ServerResponse> adminFrontend(@Value("${FRONTEND_URL:http://frontend}") URI frontend) {
        return route("admin-frontend").route(GET("/admin/**"), http()).before(uri(frontend)).build();
    }
}
