package dev.carbon.core;

public class CarbonException extends RuntimeException {
    public CarbonException(String message) {
        super(message);
    }

    public CarbonException(String message, Throwable cause) {
        super(message, cause);
    }
}
