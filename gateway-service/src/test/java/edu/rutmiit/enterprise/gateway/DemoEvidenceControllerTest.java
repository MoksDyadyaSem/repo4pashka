package edu.rutmiit.enterprise.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.*;

class DemoEvidenceControllerTest {
    @Test
    void sessionCookieIsReturnedWithoutAllowingResponseCaching() {
        var response = controller.sessionCookie("encoded-session-value");
        assertThat(response.getBody()).containsEntry("cookie", "SESSION=encoded-session-value");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    }

    @Test
    void localDemoCanStartWithoutAnAutoConfiguredWebClientBuilder() {
        new ApplicationContextRunner().withUserConfiguration(DemoEvidenceController.class)
                .withPropertyValues("app.demo.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(DemoEvidenceController.class));
    }

    @Test
    void evidenceEndpointsAreDisabledUnlessExplicitlyEnabled() {
        new ApplicationContextRunner().withUserConfiguration(DemoEvidenceController.class)
                .run(context -> assertThat(context).doesNotHaveBean(DemoEvidenceController.class));
    }
    private final ArrayList<URI> requests = new ArrayList<>();
    private final WebClient.Builder builder = WebClient.builder().exchangeFunction(request -> {
        assertThat(request.headers().getFirst(HttpHeaders.AUTHORIZATION)).isNull();
        assertThat(request.headers().getFirst(HttpHeaders.COOKIE)).isNull();
        requests.add(request.url());
        return Mono.just(ClientResponse.create(HttpStatus.OK)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .body("{\"data\":[]}").build());
    });
    private final DemoEvidenceController controller = new DemoEvidenceController(builder,
            "http://tempo.test:3200", "http://loki.test:3100", "http://prometheus.test:9090", "http://catalog.test:8080");

    @Test
    void traceComesFromFixedTempoAddress() {
        assertThat(controller.trace("0123456789abcdef0123456789abcdef").block()).isEqualTo("{\"data\":[]}");
        assertThat(requests).containsExactly(URI.create("http://tempo.test:3200/api/traces/0123456789abcdef0123456789abcdef"));
    }

    @Test
    void invalidIdentifiersNeverReachUpstream() {
        assertThatThrownBy(() -> controller.trace("../../admin")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.logs("\"} | secret")).isInstanceOf(ResponseStatusException.class);
        assertThat(requests).isEmpty();
    }

    @Test
    void logsUseOnlyValidatedRequestIdAndBoundedQuery() {
        controller.logs("11111111-1111-4111-8111-111111111111").block();
        assertThat(requests.getFirst().getHost()).isEqualTo("loki.test");
        assertThat(requests.getFirst().getPath()).isEqualTo("/loki/api/v1/query_range");
        assertThat(requests.getFirst().getQuery()).contains("requestId=\"11111111-1111-4111-8111-111111111111\"", "limit=100");
    }

    @Test
    void prometheusEndpointsAreFixedReadOperations() {
        controller.targets().block();
        controller.alerts().block();
        assertThat(requests).containsExactly(URI.create("http://prometheus.test:9090/api/v1/targets"),
                URI.create("http://prometheus.test:9090/api/v1/alerts"));
    }

    @Test
    void directCatalogCheckReportsStatusWithoutForwardingBrowserIdentity() {
        assertThat(controller.catalogWithoutToken().block()).containsEntry("status", 200);
        assertThat(requests).containsExactly(URI.create("http://catalog.test:8080/api/films"));
    }
}
