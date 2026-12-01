package com.footyplanner;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;

@Tag("integration")
@Import(PostgresTestcontainersConfig.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FootyPlannerApplicationTests {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcClient jdbcClient;

    @Test
    void actuatorHealthReturnsUpWithDatabase() {
        ResponseEntity<JsonNode> response = restTemplate.getForEntity("/actuator/health", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("status").asText()).isEqualTo("UP");
        assertThat(response.getBody()
                        .path("components")
                        .path("db")
                        .path("status")
                        .asText())
                .isEqualTo("UP");
    }

    @Test
    void checkPostgisInstalled() {
        String v =
                jdbcClient.sql("SELECT PostGIS_Version()").query(String.class).single();
        assertThat(v).startsWith("3.5");
    }

    @Test
    void checkSchemasExist() {
        List<String> names = jdbcClient
                .sql("SELECT schema_name FROM information_schema.schemata")
                .query(String.class)
                .list();
        assertThat(names).contains("catalog", "ingest", "trips", "auth", "notifications");
    }
}
