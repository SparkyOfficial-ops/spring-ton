package dev.springton.api;

public class TonApiException extends RuntimeException {

    private final int status;

    public TonApiException(String message, Throwable cause) {
        this(message, 0, cause);
    }

    public TonApiException(String message, int status, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
