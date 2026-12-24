package ch.pf.uipath.orchestrator.client;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

/**
 * Per-call override of OAuth scopes and organization unit (folder). Values not set fall back to
 * {@code uipath.orchestrator.*} properties. Bound to the current thread, so it does not propagate
 * to threads started inside the block.
 */
public final class OrchestratorContext {

    private record Settings(Set<String> scopes, String organizationUnitId) {
    }

    private static final ThreadLocal<Settings> CURRENT = new ThreadLocal<>();

    private OrchestratorContext() {
    }

    public static <T> T call(Collection<String> scopes, String organizationUnitId, Supplier<T> action) {
        Settings previous = CURRENT.get();
        Set<String> sorted = scopes == null || scopes.isEmpty() ? null : Set.copyOf(new TreeSet<>(scopes));
        CURRENT.set(new Settings(
                sorted != null || previous == null ? sorted : previous.scopes(),
                organizationUnitId != null || previous == null ? organizationUnitId : previous.organizationUnitId()));
        try {
            return action.get();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    public static void run(Collection<String> scopes, String organizationUnitId, Runnable action) {
        call(scopes, organizationUnitId, () -> {
            action.run();
            return null;
        });
    }

    public static Optional<Set<String>> scopes() {
        return Optional.ofNullable(CURRENT.get()).map(Settings::scopes);
    }

    public static Optional<String> organizationUnitId() {
        return Optional.ofNullable(CURRENT.get()).map(Settings::organizationUnitId);
    }
}
