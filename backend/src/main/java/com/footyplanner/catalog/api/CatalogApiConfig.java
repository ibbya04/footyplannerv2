package com.footyplanner.catalog.api;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(CatalogCrestProperties.class)
public class CatalogApiConfig {

    @Bean
    CrestUrlResolver crestUrlResolver(CatalogCrestProperties properties) {
        return new CrestUrlResolver(properties.publicBaseUrl());
    }
}
