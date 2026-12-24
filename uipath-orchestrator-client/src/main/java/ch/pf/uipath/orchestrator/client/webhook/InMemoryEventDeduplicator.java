package ch.pf.uipath.orchestrator.client.webhook;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded, time-limited in-memory {@link EventDeduplicator}. */
public class InMemoryEventDeduplicator implements EventDeduplicator {

    private final Duration ttl;
    private final int maxEntries;
    private final Map<String, Long> claimed = new LinkedHashMap<>();

    public InMemoryEventDeduplicator(Duration ttl, int maxEntries) {
        this.ttl = ttl;
        this.maxEntries = maxEntries;
    }

    @Override
    public synchronized boolean claim(String key) {
        long now = System.currentTimeMillis();
        evict(now);
        if (claimed.containsKey(key)) {
            return false;
        }
        claimed.put(key, now + ttl.toMillis());
        return true;
    }

    @Override
    public synchronized void release(String key) {
        claimed.remove(key);
    }

    // insertion order equals expiry order because the ttl is constant
    private void evict(long now) {
        claimed.values().removeIf(expiry -> expiry <= now);
        while (claimed.size() >= maxEntries) {
            claimed.remove(claimed.keySet().iterator().next());
        }
    }
}
