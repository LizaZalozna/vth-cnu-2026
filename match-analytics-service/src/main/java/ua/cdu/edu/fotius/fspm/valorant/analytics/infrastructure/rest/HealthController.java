package ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.rest;

import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import jakarta.inject.Inject;
import org.jdbi.v3.core.Jdbi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

@Controller
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    private final Jdbi jdbi;

    @Inject
    public HealthController(Jdbi jdbi) {
        this.jdbi = jdbi;
    }

    @Get("/api/v1/health")
    public HttpResponse<Map<String, String>> health() {
        return check();
    }

    @Get("/health")
    public HttpResponse<Map<String, String>> healthRoot() {
        return check();
    }

    private HttpResponse<Map<String, String>> check() {
        try {
            jdbi.withHandle(handle -> handle.createQuery("SELECT 1").mapTo(Integer.class).one());
            return HttpResponse.ok(Map.of("status", "UP", "service", "match-analytics-service"));
        } catch (Exception e) {
            log.warn("Health check failed: {}", e.getMessage());
            return HttpResponse.serverError(Map.of("status", "DOWN", "service", "match-analytics-service"));
        }
    }
}
