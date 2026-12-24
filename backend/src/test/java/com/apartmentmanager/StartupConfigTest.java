package com.apartmentmanager;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.PropertySourcesPropertyResolver;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Checks the production property files in src/main/resources. The test classpath shadows
 * application.properties with its own copy, so they are read from disk.
 */
class StartupConfigTest {

    private static final Path MAIN_RESOURCES = Path.of("src/main/resources");

    @Test
    void noJwtSecretFallbackInTheRepo() throws IOException {
        Properties props = load("application.properties");

        assertThat(props).doesNotContainKey("app.jwt.secret");
        assertThat(props.values()).noneMatch(v -> v.toString().contains("ZGVmYXVsdC1qd3Qtc2VjcmV0"));
    }

    @Test
    void seedingIsOffUnlessAskedFor() throws IOException {
        assertThat(resolver("application.properties", Map.of()).getProperty("app.seed.enabled", Boolean.class))
                .isFalse();
        assertThat(resolver("application.properties", Map.of("APP_SEED_ENABLED", "true"))
                .getProperty("app.seed.enabled", Boolean.class))
                .isTrue();
    }

    @Test
    void postgresProfileHasNoDatabasePasswordFallback() throws IOException {
        assertThat(load("application-postgres.properties").getProperty("spring.datasource.password"))
                .isEqualTo("${DB_PASSWORD}");
    }

    // Command-line args beat the real environment, so a DB password set on this machine doesn't leak in.
    @Test
    void postgresProfileRefusesToStartWithBlankDatabasePassword() {
        assertStartupFailsOnDatabasePassword("--DB_PASSWORD=", "--spring.datasource.password=");
    }

    @Test
    void postgresProfileRefusesToStartWithUnresolvedDatabasePassword() {
        assertStartupFailsOnDatabasePassword("--spring.datasource.password=${NOT_SET_ANYWHERE_FOR_THIS_TEST}");
    }

    private static void assertStartupFailsOnDatabasePassword(String... args) {
        SpringApplicationBuilder app = new SpringApplicationBuilder(DemoApplication.class)
                .profiles("postgres")
                .properties("spring.main.web-application-type=none");

        Throwable thrown = catchThrowable(() -> app.run(args));

        assertThat(NestedExceptionUtils.getMostSpecificCause(thrown))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_PASSWORD");
    }

    private static Properties load(String file) throws IOException {
        Properties props = new Properties();
        try (Reader reader = Files.newBufferedReader(MAIN_RESOURCES.resolve(file))) {
            props.load(reader);
        }
        return props;
    }

    private static PropertySourcesPropertyResolver resolver(String file, Map<String, Object> env) throws IOException {
        MutablePropertySources sources = new MutablePropertySources();
        sources.addLast(new MapPropertySource("env", env));
        sources.addLast(new PropertiesPropertySource(file, load(file)));
        return new PropertySourcesPropertyResolver(sources);
    }
}
