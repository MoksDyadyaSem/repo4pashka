package edu.rutmiit.enterprise.library.service;

import edu.rutmiit.enterprise.library.api.RecommendationResponse;
import edu.rutmiit.enterprise.library.api.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.http.HttpStatus;

import java.util.UUID;


@Service
@Profile("!session-auth")
public class RecommendationClient {
    private static final Logger log = LoggerFactory.getLogger(RecommendationClient.class);
    private final RestClient recommendationRestClient;
    private final RecommendationProtection protection;
    private final OAuth2AuthorizedClientManager clients;

    public RecommendationClient(RestClient recommendationRestClient, RecommendationProtection protection,
                                OAuth2AuthorizedClientManager clients) {
        this.recommendationRestClient = recommendationRestClient;
        this.protection = protection;
        this.clients = clients;
    }

    public RecommendationResponse recommend(UUID filmId) {
        log.info("Calling recommendation-service filmId={}", filmId);
        try {
            // Получение/обновление токена не повторяется вместе с бизнес-GET.
            var client = clients.authorize(OAuth2AuthorizeRequest.withClientRegistrationId("recommendation")
                    .principal("library-service").build());
            if (client == null) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "Не удалось получить сервисную идентичность");
            }
            return protection.execute(filmId, () -> {
                var response = recommendationRestClient.get()
                .uri("/internal/recommendations/{filmId}", filmId)
                .headers(headers -> headers.setBearerAuth(client.getAccessToken().getTokenValue()))
                .retrieve()
                .body(RecommendationPayload.class);
                if (response == null) {
                    throw new ApiException(HttpStatus.BAD_GATEWAY, "Пустой ответ сервиса рекомендаций");
                }
                if (!filmId.equals(response.filmId())) {
                    throw new ApiException(HttpStatus.BAD_GATEWAY, "Ответ рекомендаций относится к другой фильму");
                }
                return new RecommendationResponse(response.filmId(), response.titles());
            });
        } catch (TimeBudget.Exhausted exhausted) {
            throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, exhausted.getMessage());
        } catch (RestClientException | OAuth2AuthorizationException failure) {
            String result = HttpFailures.result(failure);
            log.atWarn().addKeyValue("event", "recommendation.unavailable")
                    .addKeyValue("outcome", result).log("Рекомендации недоступны");
            throw new ApiException(result.equals("timeout") ? HttpStatus.GATEWAY_TIMEOUT : HttpStatus.BAD_GATEWAY,
                    "Сервис рекомендаций недоступен; причина: " + result);
        }
    }
}

