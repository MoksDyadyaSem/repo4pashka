package edu.rutmiit.enterprise.library;

import com.sun.net.httpserver.HttpServer;
import edu.rutmiit.enterprise.library.api.RecommendationResponse;
import edu.rutmiit.enterprise.library.service.RecommendationClient;
import edu.rutmiit.enterprise.library.service.RecommendationRetry;
import edu.rutmiit.enterprise.library.service.RecommendationProtection;
import edu.rutmiit.enterprise.library.config.RecommendationSettings;
import edu.rutmiit.enterprise.library.config.ResilienceSettings;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.security.oauth2.client.*;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

class RecommendationPayloadTest {
    @Test
    void originalTwoFieldRecommendationPayloadIsReadable() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/recommendations/", exchange -> {
            byte[] body = "{\"filmId\":\"22222222-2222-4222-8222-222222222222\",\"titles\":[\"Clean Code\"]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var registry = new SimpleMeterRegistry();
            var settings = new RecommendationSettings("http://127.0.0.1:" + server.getAddress().getPort(),
                    Duration.ofMillis(200), Duration.ofMillis(800), Duration.ofMillis(2600),
                    Duration.ofMillis(100), 2, Duration.ZERO, Duration.ofSeconds(1), 0.5);
            var guard = new RecommendationProtection(new RecommendationRetry(settings, registry),
                    new ResilienceSettings(10, 5, 50, Duration.ofSeconds(10), 2, 4, 100, Duration.ofSeconds(1)), registry);
            var clients = mock(OAuth2AuthorizedClientManager.class);
            var registration = ClientRegistration.withRegistrationId("recommendation").clientId("test")
                    .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS).tokenUri("http://localhost/token").build();
            var token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "test-token",
                    Instant.now(), Instant.now().plusSeconds(60));
            when(clients.authorize(any())).thenReturn(new OAuth2AuthorizedClient(registration, "library-service", token));
            var client = new RecommendationClient(RestClient.create(settings.baseUrl()), guard, clients);
            var body = client.recommend(UUID.fromString("22222222-2222-4222-8222-222222222222"));
            assertThat(body).isNotNull();
            assertThat(body.titles()).containsExactly("Clean Code");
            assertThat(body.degraded()).isFalse();
        } finally { server.stop(0); }
    }
}
