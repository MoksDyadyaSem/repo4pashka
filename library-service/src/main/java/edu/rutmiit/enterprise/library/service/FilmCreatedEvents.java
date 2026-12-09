package edu.rutmiit.enterprise.library.service;

import edu.rutmiit.enterprise.events.EventEnvelope;
import edu.rutmiit.enterprise.events.EventTypes;
import edu.rutmiit.enterprise.library.domain.FilmEntity;
import edu.rutmiit.enterprise.library.domain.OutboxEventEntity;
import edu.rutmiit.enterprise.library.repository.OutboxEventRepository;
import io.micrometer.tracing.Tracer;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Component
public class FilmCreatedEvents {
    private final OutboxEventRepository outbox;
    private final ObjectMapper json;
    private final Tracer tracer;

    public FilmCreatedEvents(OutboxEventRepository outbox, ObjectMapper json, Tracer tracer) {
        this.outbox = outbox;
        this.json = json;
        this.tracer = tracer;
    }

    // Создание события допустимо только внутри транзакции вызывающего сервиса.
    @Transactional(propagation = Propagation.MANDATORY)
    public void append(FilmEntity film) {
        String requestId = MDC.get("requestId");
        if (requestId == null) { requestId = UUID.randomUUID().toString(); }
        String sourceTrace = null;
        if (tracer.currentSpan() != null) {
            var context = tracer.currentSpan().context();
            sourceTrace = "00-" + context.traceId() + "-" + context.spanId()
                    + (Boolean.TRUE.equals(context.sampled()) ? "-01" : "-00");
        }
        Instant now = Instant.now();
        EventEnvelope event = new EventEnvelope(UUID.randomUUID(), EventTypes.FILM_CREATED, "1.0", now,
                "film/" + film.getId(), requestId, sourceTrace,
                Map.of("filmId", film.getId().toString(), "title", film.getTitle(),
                        "catalogCode", film.getCatalogCode(), "directorId", film.getDirector().getId().toString()));
        outbox.save(new OutboxEventEntity(event.eventId(), event.eventType(), event.eventType(),
                json.writeValueAsString(event), now));
    }
}
