package ua.cdu.edu.fotius.fspm.valorant.rank.infrastructure.rest;

import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;

import java.util.Map;

@Controller
public class HealthController {

    @Get("/api/v1/health")
    public HttpResponse<Map<String, String>> health() {
        return HttpResponse.ok(Map.of("status", "UP", "service", "rank-calculator-service"));
    }

    @Get("/health")
    public HttpResponse<Map<String, String>> healthRoot() {
        return HttpResponse.ok(Map.of("status", "UP", "service", "rank-calculator-service"));
    }
}
