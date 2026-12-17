package com.brianlukonsolo.web;

import java.io.Serial;
import java.util.List;

/// A request the API refuses. Becomes a JSON error response with the given HTTP status.
///
/// @see WebServer
final class ApiException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final int status;
    private final transient List<Object> problems;

    /// @param status   HTTP status code to answer with
    /// @param message  one sentence for the user
    /// @param problems details, such as every invalid setting; may be empty
    ApiException(int status, String message, List<?> problems) {
        super(message);
        this.status = status;
        this.problems = List.copyOf(problems);
    }

    ApiException(int status, String message) {
        this(status, message, List.of());
    }

    int status() {
        return status;
    }

    List<Object> problems() {
        return problems;
    }
}
