package com.footyplanner.ingest.infrastructure;

import java.net.http.HttpClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(IngestHttpProperties.class)
class IngestHttpConfig {

    @Bean
    RestClient espnRestClient(RestClient.Builder builder, IngestHttpProperties properties) {
        return builder.baseUrl(properties.espn().baseUrl())
                .defaultHeader(HttpHeaders.USER_AGENT, properties.userAgent())
                .requestFactory(buildRequestFactory(properties))
                .build();
    }

    @Bean
    RestClient photonRestClient(RestClient.Builder builder, IngestHttpProperties properties) {
        return builder.baseUrl(properties.photon().baseUrl())
                .defaultHeader(HttpHeaders.USER_AGENT, properties.userAgent())
                .requestFactory(buildRequestFactory(properties))
                .build();
    }

    @Bean
    RestClient crestRestClient(RestClient.Builder builder, IngestHttpProperties properties) {
        return builder.defaultHeader(HttpHeaders.USER_AGENT, properties.userAgent())
                .requestFactory(buildRequestFactory(properties))
                .build();
    }

    private static JdkClientHttpRequestFactory buildRequestFactory(IngestHttpProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(properties.readTimeout());
        return factory;
    }
}
