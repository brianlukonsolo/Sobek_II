package com.brianlukonsolo.data;

import java.io.Serial;

/// Thrown when a price file cannot be read or contains a line that is not a valid bar.
/// The message always names the file and, where it applies, the line number.
public final class PriceDataException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PriceDataException(String message) {
        super(message);
    }

    public PriceDataException(String message, Throwable cause) {
        super(message, cause);
    }
}
