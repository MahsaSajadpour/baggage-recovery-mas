package brs.common;

/** Thrown when a message content cannot be parsed or lacks a required field (-> NOT-UNDERSTOOD). */
public class ContentException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public ContentException(String message) {
        super(message);
    }
}
