package edu.rutmiit.enterprise.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.TimeoutException;

@RestController
@RequestMapping("/bff/demo")
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
public class DemoEvidenceController {
    private final WebClient tempo;
    private final WebClient loki;
    private final WebClient prometheus;
    private final WebClient catalog;

    @Autowired
    public DemoEvidenceController(
            @Value("${app.demo.tempo-url:http://localhost:3200}") String tempoUrl,
            @Value("${app.demo.loki-url:http://localhost:3100}") String lokiUrl,
            @Value("${app.demo.prometheus-url:http://localhost:9090}") String prometheusUrl,
            @Value("${LIBRARY_URL:http://localhost:8080}") String catalogUrl) {
        this(WebClient.builder(), tempoUrl, lokiUrl, prometheusUrl, catalogUrl);
    }

    DemoEvidenceController(WebClient.Builder builder, String tempoUrl, String lokiUrl,
                           String prometheusUrl, String catalogUrl) {
        tempo = builder.clone().baseUrl(tempoUrl).build();
        loki = builder.clone().baseUrl(lokiUrl).build();
        prometheus = builder.clone().baseUrl(prometheusUrl).build();
        catalog = builder.clone().baseUrl(catalogUrl).build();
    }

    @PostMapping("/session-cookie")
    ResponseEntity<Map<String, String>> sessionCookie(@CookieValue("SESSION") String session) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("cookie", "SESSION=" + session));
    }

    @GetMapping(value = "/traces/{traceId}", produces = "application/json")
    Mono<String> trace(@PathVariable String traceId) {
        if (!traceId.matches("[a-f0-9]{32}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужен traceId из 32 hex-символов");
        }
        return read(tempo.get().uri("/api/traces/{id}", traceId));
    }

    @GetMapping(value = "/logs/{requestId}", produces = "application/json")
    Mono<String> logs(@PathVariable String requestId) {
        if (!requestId.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужен полный UUID запроса");
        }
        String query = "{job=\"course-apps\"} | json | requestId=\"" + requestId + "\"";
        return read(loki.get().uri(uri -> uri.path("/loki/api/v1/query_range")
                .queryParam("query", "{query}")
                .queryParam("start", Instant.now().minus(Duration.ofMinutes(15)).toEpochMilli() + "000000")
                .queryParam("limit", 100).queryParam("direction", "forward").build(query)));
    }

    @GetMapping(value = "/targets", produces = "application/json")
    Mono<String> targets() {
        return read(prometheus.get().uri("/api/v1/targets"));
    }

    @GetMapping(value = "/alerts", produces = "application/json")
    Mono<String> alerts() {
        return read(prometheus.get().uri("/api/v1/alerts"));
    }

    @GetMapping("/catalog-without-token")
    Mono<Map<String, Integer>> catalogWithoutToken() {
        return catalog.get().uri("/api/films").exchangeToMono(response ->
                response.releaseBody().thenReturn(Map.of("status", response.statusCode().value())))
                .timeout(Duration.ofSeconds(3));
    }

    private Mono<String> read(WebClient.RequestHeadersSpec<?> request) {
        return request.retrieve().bodyToMono(String.class).timeout(Duration.ofSeconds(3))
                .onErrorMap(WebClientResponseException.class, failure ->
                        new ResponseStatusException(failure.getStatusCode(), "Хранилище пока не вернуло доказательство", failure))
                .onErrorMap(TimeoutException.class, failure ->
                        new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "Хранилище не ответило за 3 секунды", failure));
    }
}
