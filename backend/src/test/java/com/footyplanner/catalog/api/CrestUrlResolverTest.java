package com.footyplanner.catalog.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CrestUrlResolverTest {

    @Test
    void prefersPublicCrestKeyAndNormalizesSlashes() {
        CrestUrlResolver resolver = new CrestUrlResolver("http://localhost:9000/footyplanner-crests///");

        assertThat(resolver.resolve("/teams/359.png", "https://a.espncdn.com/359.png"))
                .isEqualTo("http://localhost:9000/footyplanner-crests/teams/359.png");
    }

    @Test
    void fallsBackToEspnLogoUrlWhenCrestKeyIsAbsent() {
        CrestUrlResolver resolver = new CrestUrlResolver("http://localhost:9000/footyplanner-crests");

        assertThat(resolver.resolve(null, "https://a.espncdn.com/359.png")).isEqualTo("https://a.espncdn.com/359.png");
        assertThat(resolver.resolve("   ", " https://a.espncdn.com/359.png "))
                .isEqualTo("https://a.espncdn.com/359.png");
    }

    @Test
    void returnsNullWhenNeitherCrestKeyNorEspnUrlPresent() {
        CrestUrlResolver resolver = new CrestUrlResolver("http://localhost:9000/footyplanner-crests");

        assertThat(resolver.resolve(null, null)).isNull();
        assertThat(resolver.resolve("", "   ")).isNull();
    }
}
