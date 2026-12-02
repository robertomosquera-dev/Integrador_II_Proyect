package org.app.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class GatewayHttpClientConfiguration {
    @Bean
    ClientHttpRequestFactory gatewayUpstreamRequestFactory(
            @Value("${spring.http.clients.connect-timeout:3s}") Duration connectTimeout,
            @Value("${spring.http.clients.read-timeout:90s}") Duration readTimeout) {
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(client);
        requestFactory.setReadTimeout(readTimeout);
        return requestFactory;
    }
}
