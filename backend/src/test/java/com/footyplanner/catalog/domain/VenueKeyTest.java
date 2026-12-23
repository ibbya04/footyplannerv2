package com.footyplanner.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class VenueKeyTest {

    @Test
    void normalizesNameCityAndCountryWithPipeSeparator() {
        assertThat(VenueKey.from("Emirates Stadium", "London", "England")).isEqualTo("emirates stadium|london|england");
    }

    @Test
    void trimsAndCollapsesWhitespace() {
        assertThat(VenueKey.from("  Signal   Iduna\tPark ", "  Aue  ", " Germany "))
                .isEqualTo("signal iduna park|aue|germany");
    }

    @Test
    void preservesDiacriticsToMatchSeededVenueOverrides() {
        assertThat(VenueKey.from("Estadio de la Cerámica", "Villarreal", "Spain"))
                .isEqualTo("estadio de la cerámica|villarreal|spain");
        assertThat(VenueKey.from("Stōk Cae Ras", "Wrexham", "Wales")).isEqualTo("stōk cae ras|wrexham|wales");
        assertThat(VenueKey.from("Göztepe Gürsel Aksel Stadi", "Izmir", "Türkiye"))
                .isEqualTo("göztepe gürsel aksel stadi|izmir|türkiye");
    }

    @Test
    void treatsNullOrBlankCityAndCountryAsEmptyStrings() {
        assertThat(VenueKey.from("Wembley Stadium", "London", null)).isEqualTo("wembley stadium|london|");
        assertThat(VenueKey.from("Wembley Stadium", null, "England")).isEqualTo("wembley stadium||england");
        assertThat(VenueKey.from("Wembley Stadium", "   ", null)).isEqualTo("wembley stadium||");
    }

    @Test
    void rejectsNullOrBlankVenueName() {
        assertThatThrownBy(() -> VenueKey.from(null, "London", "England"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");
        assertThatThrownBy(() -> VenueKey.from("   ", "London", "England"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");
    }
}
