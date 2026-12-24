package com.apartmentmanager.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Reads a setting the app cannot start without (e.g. DEFAULT_PASSWORD, JWT_SECRET): the environment
 * variable, else the same key in the root .env file (local dev; the backend runs from backend/),
 * else fails with a message naming the variable. Blank values count as missing.
 */
public final class RequiredEnv {

    private static final Path DOT_ENV = Path.of("../.env");

    private RequiredEnv() {
    }

    public static String require(String name) {
        return require(name, System::getenv, DOT_ENV);
    }

    static String require(String name, UnaryOperator<String> env, Path dotEnv) {
        String value = env.apply(name);
        if (value != null && !value.isBlank()) {
            return value;
        }
        String fromFile = fromDotEnv(name, dotEnv);
        if (fromFile != null && !fromFile.isBlank()) {
            return fromFile;
        }
        throw new IllegalStateException(name + " is not set. Set the " + name
                + " environment variable (or, for local development, add it to the root .env file).");
    }

    private static String fromDotEnv(String name, Path dotEnv) {
        if (!Files.exists(dotEnv)) {
            return null;
        }
        String prefix = name + "=";
        try (Stream<String> lines = Files.lines(dotEnv)) {
            return lines
                    .map(String::trim)
                    .filter(line -> line.startsWith(prefix))
                    .map(line -> line.substring(prefix.length()).trim())
                    .findFirst()
                    .orElse(null);
        } catch (IOException e) {
            return null;
        }
    }
}
