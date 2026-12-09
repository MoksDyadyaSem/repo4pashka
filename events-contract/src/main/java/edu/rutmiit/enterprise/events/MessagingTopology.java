package edu.rutmiit.enterprise.events;

public final class MessagingTopology {
    public static final String DOMAIN_EXCHANGE = "films.domain.v1";
    public static final String AUDIT_QUEUE = "films.audit.v1";
    public static final String AUDIT_DLQ = "films.audit.dlq.v1";
    public static final String AUDIT_ROUTING_PATTERN = "film.#";

    private MessagingTopology() {
    }
}
