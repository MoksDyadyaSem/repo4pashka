package edu.rutmiit.enterprise.library.service;

import edu.rutmiit.enterprise.library.api.RecommendationResponse;
import edu.rutmiit.enterprise.library.config.ResilienceSettings;
import io.github.resilience4j.bulkhead.*;
import io.github.resilience4j.circuitbreaker.*;
import io.github.resilience4j.ratelimiter.*;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import java.util.function.Supplier;

@Component
@Profile("!session-auth")
@EnableConfigurationProperties(ResilienceSettings.class)
public class RecommendationProtection {
    public enum Reason { CIRCUIT_OPEN, CAPACITY_LIMIT, RATE_LIMIT,
        DEPENDENCY_TIMEOUT, DEPENDENCY_UNAVAILABLE, BUDGET_EXHAUSTED }

    private static final Logger log = LoggerFactory.getLogger(RecommendationProtection.class);
    private final RecommendationRetry retry;
    private final CircuitBreaker breaker;
    private final Bulkhead bulkhead;
    private final RateLimiter limiter;
    private final Map<String, Counter> results;

    public RecommendationProtection(RecommendationRetry retry, ResilienceSettings settings, MeterRegistry registry) {
        this.retry = retry;
        breaker = CircuitBreaker.of("recommendation", CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(settings.windowSize()).minimumNumberOfCalls(settings.minimumCalls())
                .failureRateThreshold(settings.failureThreshold())
                .waitDurationInOpenState(settings.openWait())
                .permittedNumberOfCallsInHalfOpenState(settings.halfOpenCalls())
                .automaticTransitionFromOpenToHalfOpenEnabled(false)
                // Ошибки запроса и настройки не становятся ни успехами, ни отказами зависимости.
                .ignoreException(failure -> !dependencyFailure(failure)).build());
        bulkhead = Bulkhead.of("recommendation", BulkheadConfig.custom()
                .maxConcurrentCalls(settings.maxConcurrentCalls()).maxWaitDuration(Duration.ZERO).build());
        limiter = RateLimiter.of("recommendation", RateLimiterConfig.custom()
                .limitForPeriod(settings.limitForPeriod()).limitRefreshPeriod(settings.limitRefreshPeriod())
                .timeoutDuration(Duration.ZERO).build());
        var counters = new HashMap<String, Counter>();
        counters.put("success", registry.counter("library.recommendation.results", "outcome", "success"));
        for (Reason reason : Reason.values()) {
            counters.put(reason.name(), registry.counter("library.recommendation.results", "outcome", reason.name()));
        }
        results = Map.copyOf(counters);
        for (CircuitBreaker.State state : List.of(CircuitBreaker.State.CLOSED, CircuitBreaker.State.OPEN,
                CircuitBreaker.State.HALF_OPEN)) {
            Gauge.builder("library.recommendation.breaker.state", breaker, value -> value.getState() == state ? 1 : 0)
                    .tag("state", state.name().toLowerCase(java.util.Locale.ROOT)).register(registry);
        }
        Gauge.builder("library.recommendation.bulkhead.available", bulkhead,
                value -> value.getMetrics().getAvailableConcurrentCalls()).register(registry);
        breaker.getEventPublisher().onStateTransition(event -> {
            String from = event.getStateTransition().getFromState().name();
            String to = event.getStateTransition().getToState().name();
            registry.counter("library.recommendation.breaker.transitions", "from", from, "to", to).increment();
            log.atInfo().addKeyValue("event", "recommendation.breaker.transition")
                    .addKeyValue("from", from).addKeyValue("to", to).log("Изменилось состояние защиты рекомендаций");
        });
    }

    public RecommendationResponse execute(UUID filmId, Supplier<RecommendationResponse> request) {
        try {
            // Порядок вызова явный: limiter -> bulkhead -> breaker -> retry -> HTTP.
            // Локальные отказы не попадают в статистику breaker. Слот удерживается до конца повторов.
            RecommendationResponse response = limiter.executeSupplier(() -> bulkhead.executeSupplier(() ->
                    breaker.executeSupplier(() -> retry.execute(request))));
            results.get("success").increment();
            return response;
        } catch (RuntimeException failure) {
            Reason reason = reason(failure);
            if (reason == null) { throw failure; }
            results.get(reason.name()).increment();
            log.atWarn().addKeyValue("event", "recommendation.degraded")
                    .addKeyValue("reason", reason.name()).log("Рекомендации временно недоступны");
            return new RecommendationResponse(filmId, List.of(), true, reason.name());
        }
    }

    private static Reason reason(Throwable failure) {
        if (failure instanceof CallNotPermittedException) { return Reason.CIRCUIT_OPEN; }
        if (failure instanceof BulkheadFullException) { return Reason.CAPACITY_LIMIT; }
        if (failure instanceof RequestNotPermitted) { return Reason.RATE_LIMIT; }
        if (failure instanceof TimeBudget.Exhausted) { return Reason.BUDGET_EXHAUSTED; }
        if (!dependencyFailure(failure)) { return null; }
        return HttpFailures.result(failure).equals("timeout")
                ? Reason.DEPENDENCY_TIMEOUT : Reason.DEPENDENCY_UNAVAILABLE;
    }

    static boolean dependencyFailure(Throwable failure) {
        if (Thread.currentThread().isInterrupted()) { return false; }
        if (failure instanceof TimeBudget.Exhausted) { return true; }
        if (failure instanceof RestClientResponseException response) {
            return response.getStatusCode().is5xxServerError() || response.getStatusCode().value() == 429;
        }
        return HttpFailures.retryable(failure);
    }

    CircuitBreaker breaker() { return breaker; }
    Bulkhead bulkhead() { return bulkhead; }
}
