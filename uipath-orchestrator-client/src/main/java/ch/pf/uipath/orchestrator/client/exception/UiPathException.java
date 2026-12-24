package ch.pf.uipath.orchestrator.client.exception;

/**
 * Base type of all errors raised by the Orchestrator client. {@link #isRetryable()} tells callers (for example a
 * Camunda job) whether repeating the same call can succeed.
 */
public abstract sealed class UiPathException extends RuntimeException
        permits UiPathRetryableException, UiPathPermanentException {

    private final int statusCode;
    private final String responseBody;

    protected UiPathException(String message, int statusCode, String responseBody, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
        this.responseBody = responseBody;
    }

    /** HTTP status, or 0 if no response was received (I/O error, timeout). */
    public int getStatusCode() {
        return statusCode;
    }

    /** Response body as sent by Orchestrator (truncated), or null. */
    public String getResponseBody() {
        return responseBody;
    }

    public abstract boolean isRetryable();
}
