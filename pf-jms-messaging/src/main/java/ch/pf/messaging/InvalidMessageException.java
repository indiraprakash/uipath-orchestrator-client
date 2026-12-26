package ch.pf.messaging;

/** The message can never be processed, so retrying is pointless. */
public class InvalidMessageException extends RuntimeException {

    public InvalidMessageException(String message) {
        super(message);
    }
}
