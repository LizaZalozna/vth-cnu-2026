package ua.cdu.edu.fotius.fspm.valorant.analytics;

import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.jdbi.v3.core.Jdbi;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.rest.HealthController;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@MicronautTest
class HealthControllerTest {

    @Inject
    @Client("/")
    HttpClient client;

    @Test
    @DisplayName("GET /api/v1/health returns 200 UP and confirms DB connectivity")
    void healthReturnsUp() {
        var res = client.toBlocking().exchange(HttpRequest.GET("/api/v1/health"), String.class);
        assertEquals(HttpStatus.OK, res.getStatus());
        assertNotNull(res.body());
        assertTrue(res.body().contains("\"status\":\"UP\""));
        assertTrue(res.body().contains("match-analytics-service"));
    }

    @Test
    @DisplayName("GET /health (root) returns 200 UP for prewarm compatibility")
    void healthRootReturnsUp() {
        var res = client.toBlocking().exchange(HttpRequest.GET("/health"), String.class);
        assertEquals(HttpStatus.OK, res.getStatus());
        assertTrue(res.body().contains("\"status\":\"UP\""));
    }

    @Test
    @DisplayName("WHEN the database is unreachable THEN health reports 500 DOWN instead of throwing")
    void healthReturnsDownWhenDatabaseFails() {
        // Point Jdbi at a port nothing listens on; withHandle() fails on connect.
        Jdbi failingJdbi = Jdbi.create("jdbc:postgresql://127.0.0.1:1/does_not_exist", "nobody", "nothing");
        HealthController controller = new HealthController(failingJdbi);

        var res = controller.health();

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, res.getStatus());
        Map<String, String> body = res.body();
        assertNotNull(body);
        assertEquals("DOWN", body.get("status"));
        assertEquals("match-analytics-service", body.get("service"));
    }
}
