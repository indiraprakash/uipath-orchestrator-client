package ch.pf.uipath.orchestrator.client.domain;

import java.util.Set;

/**
 * An Orchestrator folder (organization unit) and the OAuth scopes to use for calls in it.
 * Empty scopes mean the caller's operation picks its own default.
 */
public record UiPathFolder(long id, Set<String> scopes) {

    public UiPathFolder {
        scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
    }

    public static UiPathFolder of(long id) {
        return new UiPathFolder(id, Set.of());
    }
}
