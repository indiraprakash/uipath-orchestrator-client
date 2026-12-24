package ch.pf.uipath.orchestrator.client.webhook;

/**
 * Remembers which queue item events were already delivered. The default is in memory and per instance; with several
 * application instances provide a shared implementation (database, cache) as a bean.
 */
public interface EventDeduplicator {

    /** Atomically claims the key. Returns false if it was already claimed. */
    boolean claim(String key);

    /** Releases a claim so the event can be delivered again, e.g. after a listener failed. */
    void release(String key);
}
