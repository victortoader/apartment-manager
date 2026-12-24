package com.apartmentmanager.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequiredEnvTest {

    @TempDir
    Path dir;

    @Test
    void environmentVariableWins() throws IOException {
        Path dotEnv = write("JWT_SECRET=from-file\n");

        String value = RequiredEnv.require("JWT_SECRET", Map.of("JWT_SECRET", "from-env")::get, dotEnv);

        assertThat(value).isEqualTo("from-env");
    }

    @Test
    void fallsBackToDotEnvFile() throws IOException {
        Path dotEnv = write("# comment\nDEFAULT_PASSWORD=other\n  JWT_SECRET=from-file  \n");

        String value = RequiredEnv.require("JWT_SECRET", name -> null, dotEnv);

        assertThat(value).isEqualTo("from-file");
    }

    @Test
    void blankEnvironmentVariableCountsAsMissing() throws IOException {
        Path dotEnv = write("JWT_SECRET=from-file\n");

        String value = RequiredEnv.require("JWT_SECRET", Map.of("JWT_SECRET", "  ")::get, dotEnv);

        assertThat(value).isEqualTo("from-file");
    }

    @Test
    void failsClearlyWhenNeitherIsSet() {
        Path missing = dir.resolve("no-such.env");

        assertThatThrownBy(() -> RequiredEnv.require("JWT_SECRET", name -> null, missing))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET")
                .hasMessageContaining(".env");
    }

    @Test
    void failsWhenDotEnvHasOnlyAnEmptyValue() throws IOException {
        Path dotEnv = write("JWT_SECRET=\n");

        assertThatThrownBy(() -> RequiredEnv.require("JWT_SECRET", name -> null, dotEnv))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    void doesNotMatchAVariableWithTheSamePrefix() throws IOException {
        Path dotEnv = write("JWT_SECRET_OLD=stale\n");

        assertThatThrownBy(() -> RequiredEnv.require("JWT_SECRET", name -> null, dotEnv))
                .isInstanceOf(IllegalStateException.class);
    }

    private Path write(String content) throws IOException {
        Path file = dir.resolve(".env");
        Files.writeString(file, content);
        return file;
    }
}
