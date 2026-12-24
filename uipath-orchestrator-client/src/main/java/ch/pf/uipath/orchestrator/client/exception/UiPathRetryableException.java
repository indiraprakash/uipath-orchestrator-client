package ch.pf.uipath.orchestrator.client.exception;

/** Transient failure: 5xx, 408, 429 or no response (I/O error, timeout). The same call may succeed later. */
public final class UiPathRetryableException extends UiPathException {

    public UiPathRetryableException(String message, int statusCode, String responseBody, Throwable cause) {
        super(message, statusCode, responseBody, cause);
    }

    @Override
    public boolean isRetryable() {
        return true;
    }
}
