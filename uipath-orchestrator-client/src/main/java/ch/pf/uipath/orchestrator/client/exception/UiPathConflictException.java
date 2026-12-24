package ch.pf.uipath.orchestrator.client.exception;

/** 409: for example a queue item whose unique reference already exists. Often means "already done". */
public final class UiPathConflictException extends UiPathPermanentException {

    public UiPathConflictException(String message, String responseBody, Throwable cause) {
        super(message, 409, responseBody, cause);
    }
}
