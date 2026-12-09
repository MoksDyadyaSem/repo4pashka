package edu.rutmiit.enterprise.library;

import edu.rutmiit.enterprise.library.api.*;
import edu.rutmiit.enterprise.library.service.*;
import edu.rutmiit.enterprise.events.MessagingTopology;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"management.server.port=0","app.outbox.enabled=false"})
@ActiveProfiles("session-auth")
@Testcontainers(disabledWithoutDocker=true)
class OutboxIntegrationTest {
    @Container static final PostgreSQLContainer DB = new PostgreSQLContainer("postgres:17.6-alpine");
    @Container static final RabbitMQContainer BROKER = new RabbitMQContainer("rabbitmq:4.3.6-management-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", DB::getJdbcUrl);
        r.add("spring.datasource.username", DB::getUsername);
        r.add("spring.datasource.password", DB::getPassword);
        r.add("spring.rabbitmq.host", BROKER::getHost);
        r.add("spring.rabbitmq.port", () -> BROKER.getMappedPort(5672));
        r.add("spring.rabbitmq.username", () -> "guest");
        r.add("spring.rabbitmq.password", () -> "guest");
    }
    @Autowired CatalogService films;
    @Autowired OutboxRelay relay;
    @Autowired RabbitTemplate rabbit;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;

    private CreateFilmRequest request() {
        var director = films.createDirector(new CreateDirectorRequest("Outbox director " + UUID.randomUUID()));
        String catalogCode = "978" + String.format("%010d", System.nanoTime() % 10_000_000_000L);
        return new CreateFilmRequest("Outbox test", catalogCode, director.id(), 2026);
    }

    @Test void businessRowAndEventCommitTogether() {
        var film = films.createFilm(request());
        assertThat(jdbc.queryForObject("select count(*) from outbox_events where payload::jsonb->'data'->>'filmId'=?",
                Integer.class, film.id().toString())).isOne();
    }

    @Test void outboxInsertFailureRollsBackBusinessRow() {
        var input = request();
        jdbc.execute("alter table outbox_events add constraint test_reject_outbox check (event_type <> 'film.created.v1') not valid");
        try {
            assertThatThrownBy(() -> films.createFilm(input)).isInstanceOf(RuntimeException.class);
            assertThat(jdbc.queryForObject("select count(*) from films where catalog_code=?", Integer.class, input.catalogCode())).isZero();
        } finally { jdbc.execute("alter table outbox_events drop constraint test_reject_outbox"); }
    }

    @Test void outerRollbackRemovesBothRows() {
        var input = request();
        var tx = new TransactionTemplate(manager);
        tx.executeWithoutResult(status -> { films.createFilm(input); status.setRollbackOnly(); });
        assertThat(jdbc.queryForObject("select count(*) from films where catalog_code=?", Integer.class, input.catalogCode())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from outbox_events where payload::jsonb->'data'->>'catalogCode'=?",
                Integer.class, input.catalogCode())).isZero();
    }

    @Test void mandatoryReturnRemainsPendingThenSameEventIsDelivered() {
        var film = films.createFilm(request());
        UUID eventId = jdbc.queryForObject("select id from outbox_events where payload::jsonb->'data'->>'filmId'=?",
                UUID.class, film.id().toString());
        String key = "unbound." + UUID.randomUUID();
        jdbc.update("update outbox_events set routing_key=? where id=?", key, eventId);
        relay.publishOne(eventId);
        assertThat(jdbc.queryForObject("select published_at is null from outbox_events where id=?", Boolean.class, eventId)).isTrue();
        assertThat(jdbc.queryForObject("select attempt_count from outbox_events where id=?", Integer.class, eventId)).isOne();

        var admin = new RabbitAdmin(rabbit.getConnectionFactory());
        String queue = "test." + UUID.randomUUID();
        admin.declareQueue(new Queue(queue, true));
        admin.declareBinding(new Binding(queue, Binding.DestinationType.QUEUE,
                MessagingTopology.DOMAIN_EXCHANGE, key, null));
        relay.publishOne(eventId);
        assertThat(jdbc.queryForObject("select published_at is not null from outbox_events where id=?", Boolean.class, eventId)).isTrue();
        Message delivered = rabbit.receive(queue, 5000);
        assertThat(delivered).isNotNull();
        assertThat(delivered.getMessageProperties().getMessageId()).isEqualTo(eventId.toString());
        assertThat(delivered.getMessageProperties().getReceivedDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
    }
}
