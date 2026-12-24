package ch.pf.uipath.orchestrator.client.exception;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpResponse;

/** Maps HTTP failures to the typed exceptions. */
public final class UiPathExceptions {

    private static final int MAX_BODY = 2000;

    private UiPathExceptions() {
    }

    public static UiPathException fromResponse(HttpMethod method, URI uri, ClientHttpResponse response)
            throws IOException {
        int status = response.getStatusCode().value();
        String body = readBody(response);
        String message = "UiPath %s %s failed with %d: %s".formatted(method, uri.getPath(), status, body);
        if (status >= 500 || status == 408 || status == 429) {
            return new UiPathRetryableException(message, status, body, null);
        }
        if (status == 409) {
            return new UiPathConflictException(message, body, null);
        }
        return new UiPathPermanentException(message, status, body, null);
    }

    public static UiPathRetryableException fromIoError(HttpMethod method, URI uri, IOException cause) {
        return new UiPathRetryableException("UiPath %s %s failed without response: %s"
                .formatted(method, uri.getPath(), cause.getMessage()), 0, null, cause);
    }

    private static String readBody(ClientHttpResponse response) {
        try {
            String body = new String(response.getBody().readNBytes(MAX_BODY), StandardCharsets.UTF_8);
            return body.isEmpty() ? null : body;
        } catch (IOException | UncheckedIOException e) {
            return null;
        }
    }
}
