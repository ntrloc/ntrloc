/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.ntrloc.graph.security.secret.SecretStore;
import org.ntrloc.graph.security.secret.TestSecrets;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * One Postgres for peering's storage tests, migrated as every domain is (peering's
 * tables are in the baseline). Tests share it, so each makes rows of its own (random
 * names and ids) rather than counting on an empty table.
 */
public final class PeeringDatabase {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18");
    public static final DataSource DATA_SOURCE;
    public static final JdbcClient JDBC;
    public static final SecretStore SECRETS;

    static {
        POSTGRES.start();
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setUser(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        DATA_SOURCE = dataSource;
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        JDBC = JdbcClient.create(dataSource);
        SECRETS = TestSecrets.store(JDBC);
    }

    private PeeringDatabase() {
    }

    /** A bare schema_item row: all a lent type's origin needs. */
    public static UUID itemType(String name) {
        return JDBC.sql("INSERT INTO schema_item (name) VALUES (:name) RETURNING id")
                .param("name", name + " " + UUID.randomUUID()).query(UUID.class).single();
    }

    public static UUID trait(String name) {
        return JDBC.sql("INSERT INTO schema_trait (name) VALUES (:name) RETURNING id")
                .param("name", name + " " + UUID.randomUUID()).query(UUID.class).single();
    }

    /** A security_user, as journal entries and relationships name who did what. */
    public static UUID user() {
        return JDBC.sql("INSERT INTO security_user (display_name, email) VALUES ('Peering Admin', :email) RETURNING id")
                .param("email", "peering-" + UUID.randomUUID() + "@example.com").query(UUID.class).single();
    }
}
