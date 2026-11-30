package com.gatewayapp.demo.config;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Two database logins (week 2, Person A):
 *
 *   gateway           (primary)  Flyway, the audit log, approvals, alerts, the seeder.
 *   gateway_readonly             ONLY the data tools (query_database, get_ticket).
 *                                Can only SELECT, and row-level security filters its rows.
 *
 * As soon as we declare our own DataSource, Spring Boot stops creating its defaults
 * (DataSource, JdbcTemplate, transaction manager). So we declare BOTH sets here, and mark
 * the main one @Primary: everything that just asks for "a JdbcTemplate" gets the main login.
 * Without that, the audit aspect could end up writing with the read-only login and fail.
 */
@Configuration
public class DataSourceConfig {

    @Bean
    @Primary
    DataSource dataSource(@Value("${spring.datasource.url}") String url,
                          @Value("${spring.datasource.username}") String user,
                          @Value("${spring.datasource.password}") String password) {
        return DataSourceBuilder.create().url(url).username(user).password(password).build();
    }

    @Bean
    @Primary
    JdbcTemplate jdbcTemplate(DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    /** Used by every plain @Transactional (approvals, seeder). */
    @Bean
    @Primary
    PlatformTransactionManager transactionManager(DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }

    @Bean
    DataSource readonlyDataSource(@Value("${app.readonly-db.url}") String url,
                                  @Value("${app.readonly-db.username}") String user,
                                  @Value("${app.readonly-db.password}") String password) {
        return DataSourceBuilder.create().url(url).username(user).password(password).build();
    }

    @Bean
    JdbcTemplate readonlyJdbc(@Qualifier("readonlyDataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    /** Used by @Transactional(transactionManager = "readonlyTx") in ReadOnlyQueryService. */
    @Bean
    PlatformTransactionManager readonlyTx(@Qualifier("readonlyDataSource") DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }
}
