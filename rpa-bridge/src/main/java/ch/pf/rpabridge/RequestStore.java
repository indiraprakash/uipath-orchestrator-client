package ch.pf.rpabridge;

import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

/** Request state and reply outbox. A state change and its reply are always written in one transaction. */
@Repository
class RequestStore {

    private static final Logger log = LoggerFactory.getLogger(RequestStore.class);

    private final JdbcClient jdbc;
    private final RpaProperties properties;

    RequestStore(JdbcClient jdbc, RpaProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    /** Stores a new request and returns the status, which is older if the request was seen before. */
    String register(String requestId, String correlationId, String replyTo) {
        jdbc.sql("""
                        insert into rpa_request (request_id, correlation_id, reply_to, status, deadline_at)
                        values (:id, :correlation, :replyTo, 'RECEIVED', now() + make_interval(secs => :timeout))
                        on conflict (request_id) do nothing
                        """)
                .param("id", requestId).param("correlation", correlationId).param("replyTo", replyTo)
                .param("timeout", properties.timeout().toSeconds())
                .update();
        return jdbc.sql("select status from rpa_request where request_id = :id")
                .param("id", requestId).query(String.class).single();
    }

    @Transactional
    public void queued(String requestId, Long queueItemId) {
        // a fast webhook may already have finished the request, so the status is only moved forward
        jdbc.sql("""
                        update rpa_request
                           set status = case when status = 'RECEIVED' then 'QUEUED' else status end,
                               queue_item_id = coalesce(:item, queue_item_id), updated_at = now()
                         where request_id = :id
                        """)
                .param("item", queueItemId, java.sql.Types.BIGINT).param("id", requestId)
                .update();
        jdbc.sql("select correlation_id, reply_to from rpa_request where request_id = :id")
                .param("id", requestId)
                .query((rs, n) -> new Target(rs.getString(1), rs.getString(2)))
                .optional()
                .ifPresent(target -> addReply(requestId, "ACCEPTED", "ACCEPTED", target));
    }

    /** The first final state wins. Later results are logged and not replied to. */
    @Transactional
    public void finish(String requestId, String status) {
        jdbc.sql("""
                        update rpa_request set status = :status, updated_at = now()
                         where request_id = :id and status in ('RECEIVED', 'QUEUED')
                        returning correlation_id, reply_to
                        """)
                .param("status", status).param("id", requestId)
                .query((rs, n) -> new Target(rs.getString(1), rs.getString(2)))
                .optional()
                .ifPresentOrElse(target -> addReply(requestId, "FINAL", status, target),
                        () -> log.warn("Result {} for request {} ignored: unknown or already final",
                                status, requestId));
    }

    @Transactional
    public void expireOverdue() {
        jdbc.sql("""
                        select request_id from rpa_request
                         where status in ('RECEIVED', 'QUEUED') and deadline_at < now()
                         limit 100 for update skip locked
                        """)
                .query(String.class).list()
                .forEach(id -> finish(id, "TIMED_OUT"));
    }

    List<Long> openQueueItems() {
        return jdbc.sql("select queue_item_id from rpa_request where status = 'QUEUED' and queue_item_id is not null")
                .query(Long.class).list();
    }

    @Transactional
    public void purge(Duration retention) {
        jdbc.sql("delete from reply_outbox where sent_at < now() - make_interval(secs => :s)")
                .param("s", retention.toSeconds()).update();
        jdbc.sql("""
                        delete from rpa_request
                         where status not in ('RECEIVED', 'QUEUED') and updated_at < now() - make_interval(secs => :s)
                        """)
                .param("s", retention.toSeconds()).update();
    }

    private void addReply(String requestId, String kind, String status, Target target) {
        var replyId = requestId + ":" + kind;
        var body = "<reply><replyId>%s</replyId><requestId>%s</requestId><status>%s</status></reply>"
                .formatted(escape(replyId), escape(requestId), status);
        jdbc.sql("""
                        insert into reply_outbox (reply_id, correlation_id, destination, body)
                        values (:replyId, :correlation, :destination, :body)
                        on conflict (reply_id) do nothing
                        """)
                .param("replyId", replyId).param("correlation", target.correlationId())
                .param("destination", target.replyTo()).param("body", body)
                .update();
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value, "UTF-8");
    }

    private record Target(String correlationId, String replyTo) {
    }
}
