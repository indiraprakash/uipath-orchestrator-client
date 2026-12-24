package ch.pf.uipath.orchestrator.client.exception;

/** Failure that repeating the same call will not fix: 400, 401/403 (after the token refresh), 404, 409, 422 ... */
public non-sealed class UiPathPermanentException extends UiPathException {

    public UiPathPermanentException(String message, int statusCode, String responseBody, Throwable cause) {
        super(message, statusCode, responseBody, cause);
    }

    @Override
    public boolean isRetryable() {
        return false;
    }
}
