package ch.pf.uipath.orchestrator.client.webhook;

import ch.pf.uipath.orchestrator.client.domain.QueueItemEvent;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * PostgreSQL inbox. {@link #publish} only stores the event; {@link #processNext} calls the listeners later,
 * in the same transaction that marks the row as processed. Delivery stays at-least-once.
 */
public class JdbcInboxPublisher extends QueueItemEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(JdbcInboxPublisher.class);

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final JsonMapper json;
    private final List<QueueItemEventListener> listeners;
    private final int maxAttempts;

    public JdbcInboxPublisher(JdbcClient jdbc, TransactionTemplate transaction, JsonMapper json,
            List<QueueItemEventListener> listeners, int maxAttempts) {
        // the primary key replaces the de-duplicator of the parent class
        super(new InMemoryEventDeduplicator(Duration.ZERO, 1), List.of());
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.json = json;
        this.listeners = List.copyOf(listeners);
        this.maxAttempts = maxAttempts;
    }

    /** @return false if the event was already stored */
    @Override
    public boolean publish(QueueItemEvent event) {
        return jdbc.sql("""
                        insert into uipath_inbox (event_key, payload)
                        values (:key, cast(:payload as jsonb))
                        on conflict (event_key) do nothing
                        """)
                .param("key", key(event))
                .param("payload", json.writeValueAsString(event))
                .update() == 1;
    }

    /** Processes one due event. Rows locked by other instances are skipped. */
    public boolean processNext() {
        var current = new String[1];
        try {
            return transaction.execute(status -> {
                Optional<Row> row = lockNext();
                row.ifPresent(r -> {
                    current[0] = r.key();
                    var event = json.readValue(r.payload(), QueueItemEvent.class);
                    listeners.forEach(l -> l.onQueueItemEvent(event));
                    jdbc.sql("update uipath_inbox set processed_at = now() where event_key = :key")
                            .param("key", r.key())
                            .update();
                });
                return row.isPresent();
            });
        } catch (RuntimeException e) {
            if (current[0] == null) {
                throw e;
            }
            // the listener transaction is rolled back, so record the failure in a new one
            recordFailure(current[0], e);
            return true;
        }
    }

    /** Deletes processed rows. Failed rows are kept for analysis. */
    public void purge(Duration retention) {
        jdbc.sql("delete from uipath_inbox where processed_at < now() - make_interval(secs => :seconds)")
                .param("seconds", retention.toSeconds())
                .update();
    }

    private Optional<Row> lockNext() {
        return jdbc.sql("""
                        select event_key, payload::text as payload
                          from uipath_inbox
                         where processed_at is null and attempts < :max and next_attempt_at <= now()
                         order by next_attempt_at
                         limit 1
                           for update skip locked
                        """)
                .param("max", maxAttempts)
                .query((rs, n) -> new Row(rs.getString("event_key"), rs.getString("payload")))
                .optional();
    }

    private void recordFailure(String key, RuntimeException e) {
        log.error("Processing UiPath inbox event {} failed", key, e);
        transaction.executeWithoutResult(status -> jdbc.sql("""
                        update uipath_inbox
                           set attempts = attempts + 1,
                               next_attempt_at = now() + make_interval(secs => least(power(2, attempts), 3600)),
                               last_error = :error
                         where event_key = :key and processed_at is null
                        """)
                .param("error", e.toString())
                .param("key", key)
                .update());
    }

    private record Row(String key, String payload) {
    }
}
