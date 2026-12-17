package com.brianlukonsolo.config;

import java.io.Serial;
import java.util.List;

/// Thrown when the configuration is missing or invalid. Lists every problem found,
/// so they can all be fixed in one go.
public final class ConfigException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final List<String> problems;

    public ConfigException(List<String> problems) {
        super(String.join(System.lineSeparator(), problems));
        this.problems = List.copyOf(problems);
    }

    /// One human-readable sentence per problem.
    public List<String> problems() {
        return problems;
    }
}
