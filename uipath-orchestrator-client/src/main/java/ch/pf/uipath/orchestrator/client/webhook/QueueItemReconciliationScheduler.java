package ch.pf.uipath.orchestrator.client.webhook;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/** Runs {@link QueueItemReconciler#reconcile()} periodically on a single daemon thread. */
public class QueueItemReconciliationScheduler implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(QueueItemReconciliationScheduler.class);

    private final QueueItemReconciler reconciler;
    private final Duration initialDelay;
    private final Duration interval;
    private ScheduledExecutorService executor;

    public QueueItemReconciliationScheduler(QueueItemReconciler reconciler, Duration initialDelay,
            Duration interval) {
        this.reconciler = reconciler;
        this.initialDelay = initialDelay;
        this.interval = interval;
    }

    @Override
    public synchronized void start() {
        if (executor != null) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "uipath-queue-item-reconciliation");
            t.setDaemon(true);
            return t;
        });
        executor.scheduleWithFixedDelay(this::runSafely, initialDelay.toMillis(), interval.toMillis(),
                TimeUnit.MILLISECONDS);
    }

    // an uncaught exception would cancel all further runs
    private void runSafely() {
        try {
            reconciler.reconcile();
        } catch (RuntimeException e) {
            log.error("UiPath queue item reconciliation failed", e);
        }
    }

    @Override
    public synchronized void stop() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return executor != null;
    }
}
