package edu.rutmiit.enterprise.recommendation.service;

import edu.rutmiit.enterprise.recommendation.api.RecommendationController.RecommendationResponse;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class RecommendationService {
    private static final Logger log = LoggerFactory.getLogger(RecommendationService.class);
    private final DiagnosticMode diagnostics;
    private final MeterRegistry registry;
    private final AtomicInteger active = new AtomicInteger();
    private final Map<String, Counter> requests;
    private final Map<String, Timer> durations;

    public RecommendationService(DiagnosticMode diagnostics, MeterRegistry registry) {
        this.diagnostics = diagnostics;
        this.registry = registry;
        requests = Map.of(
                "success", registry.counter("recommendation.requests", "result", "success"),
                "failure", registry.counter("recommendation.requests", "result", "failure"));
        durations = Map.of("success", timer("success"), "failure", timer("failure"));
        Gauge.builder("recommendation.active", active, AtomicInteger::get)
                .description("Currently executing recommendation calculations")
                .register(registry);
    }

    private Timer timer(String result) {
        return Timer.builder("recommendation.processing")
                .description("Recommendation calculation time, excluding HTTP and authentication")
                .tag("result", result)
                .serviceLevelObjectives(Duration.ofMillis(500), Duration.ofSeconds(1))
                .publishPercentileHistogram()
                .register(registry);
    }

    public RecommendationResponse recommend(UUID filmId) {
        active.incrementAndGet();
        Timer.Sample sample = Timer.start(registry);
        String result = "failure";
        try {
            diagnostics.beforeCall();
            RecommendationResponse response = new RecommendationResponse(
                    filmId, List.of("Интерстеллар", "Дюна"));
            result = "success";
            log.atInfo().addKeyValue("event", "recommendation.completed")
                    .addKeyValue("outcome", result).log("Recommendation completed");
            return response;
        } catch (RuntimeException failure) {
            log.atWarn().addKeyValue("event", "recommendation.failed")
                    .addKeyValue("outcome", result)
                    .addKeyValue("failureType", failure.getClass().getSimpleName())
                    .log("Recommendation failed");
            throw failure;
        } finally {
            sample.stop(durations.get(result));
            requests.get(result).increment();
            active.decrementAndGet();
        }
    }
}
