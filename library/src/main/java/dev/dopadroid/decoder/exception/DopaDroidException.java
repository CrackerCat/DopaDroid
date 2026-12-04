package dev.dopadroid.decoder.exception;

public class DopaDroidException extends Exception {
    public DopaDroidException(Throwable cause) {
        super(cause);
    }

    public DopaDroidException(String message, Throwable cause) {
        super(message, cause);
    }

    public DopaDroidException(String message) {
        super(message);
    }

    public DopaDroidException() {
    }
}
