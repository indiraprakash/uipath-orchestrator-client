package ch.pf.uipath.orchestrator.client.webhook;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/** Drains the inbox periodically and removes old processed rows. */
public class InboxScheduler implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(InboxScheduler.class);

    private final JdbcInboxPublisher inbox;
    private final Duration interval;
    private final Duration retention;
    private volatile ScheduledExecutorService executor;

    public InboxScheduler(JdbcInboxPublisher inbox, Duration interval, Duration retention) {
        this.inbox = inbox;
        this.interval = interval;
        this.retention = retention;
    }

    @Override
    public synchronized void start() {
        if (executor != null) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("uipath-inbox").daemon().factory());
        executor.scheduleWithFixedDelay(() -> runSafely(this::drain),
                interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
        executor.scheduleWithFixedDelay(() -> runSafely(() -> inbox.purge(retention)), 1, 60, TimeUnit.MINUTES);
    }

    private void drain() {
        while (isRunning() && inbox.processNext()) {
            // next event
        }
    }

    // an uncaught exception would cancel all further runs
    private void runSafely(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            log.error("UiPath inbox task failed", e);
        }
    }

    @Override
    public synchronized void stop() {
        if (executor != null) {
            executor.shutdown();
            executor = null;
        }
    }

    @Override
    public boolean isRunning() {
        return executor != null;
    }
}
