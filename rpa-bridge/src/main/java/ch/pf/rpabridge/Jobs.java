package ch.pf.rpabridge;

import ch.pf.messaging.ReplySender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class Jobs {

    private static final Logger log = LoggerFactory.getLogger(Jobs.class);

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final ReplySender replies;
    private final RequestStore store;
    private final RpaProperties properties;

    Jobs(JdbcClient jdbc, TransactionTemplate transaction, ReplySender replies, RequestStore store,
            RpaProperties properties) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.replies = replies;
        this.store = store;
        this.properties = properties;
    }

    @Scheduled(fixedDelay = 1000)
    void sendReplies() {
        while (transaction.execute(status -> sendNext())) {
            // next reply
        }
    }

    @Scheduled(fixedDelay = 60_000)
    void expire() {
        store.expireOverdue();
    }

    @Scheduled(cron = "0 0 3 * * *")
    void purge() {
        store.purge(properties.retention());
    }

    private boolean sendNext() {
        var next = jdbc.sql("""
                        select reply_id, correlation_id, destination, body from reply_outbox
                         where sent_at is null and next_attempt_at <= now()
                         order by created_at limit 1 for update skip locked
                        """)
                .query((rs, n) -> new Reply(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)))
                .optional();
        if (next.isEmpty()) {
            return false;
        }
        var reply = next.get();
        try {
            replies.send(reply.destination(), reply.correlationId(), reply.id(), reply.body());
            jdbc.sql("update reply_outbox set sent_at = now() where reply_id = :id").param("id", reply.id()).update();
        } catch (RuntimeException e) {
            log.error("Sending reply {} failed", reply.id(), e);
            jdbc.sql("""
                            update reply_outbox
                               set attempts = attempts + 1, last_error = :error,
                                   next_attempt_at = now() + make_interval(secs => least(power(2, attempts), 300))
                             where reply_id = :id
                            """)
                    .param("error", e.toString()).param("id", reply.id()).update();
        }
        return true;
    }

    private record Reply(String id, String correlationId, String destination, String body) {
    }
}
