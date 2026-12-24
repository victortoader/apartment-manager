package com.apartmentmanager.security;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Under the postgres profile, refuses to start without a database password. Spring Boot would
 * otherwise keep the unresolved placeholder and fail later with a connection error. Runs as a
 * BeanFactoryPostProcessor so it fails before the DataSource is created.
 */
@Component
@Profile("postgres")
class DatabasePasswordCheck implements BeanFactoryPostProcessor, EnvironmentAware {

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        String password;
        try {
            password = environment.getProperty("spring.datasource.password");
        } catch (IllegalArgumentException unresolvedPlaceholder) {
            password = null;
        }
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("DB_PASSWORD is not set. The postgres profile needs the database "
                    + "password in DB_PASSWORD (or SPRING_DATASOURCE_PASSWORD).");
        }
    }
}
