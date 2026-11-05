package dev.springton;

public class TonPaymentException extends RuntimeException {

    public TonPaymentException(String message) {
        super(message);
    }

    public TonPaymentException(String message, Throwable cause) {
        super(message, cause);
    }
}
