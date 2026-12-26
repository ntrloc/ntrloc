/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.ntrloc.graph.runtime.event.DatabaseReplacedEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;

/**
 * Gives every test class that runs on the shared context the shared database as it was when the context
 * had just started -- its own fixtures and seed data, and nothing any earlier test class made. The first
 * class keeps that state as a template (TestDatabases.snapshotShared); every class after it gets a fresh
 * copy (TestDatabases.restoreShared), before its own @BeforeAll. Tests within one class still share
 * what they make.
 *
 * The database is only swapped while nothing is using it: the connection pool is suspended (anything
 * wanting a connection waits, Flowable's job executor included), the connections it holds are given back
 * and closed, and only then is it copied or replaced. Afterwards the application is told
 * (DatabaseReplacedEvent), so what it keeps in memory -- the schema, grants, users' access, sign-in
 * providers, Flowable's definitions -- is read again, and the tokens tests signed in with are forgotten.
 */
public class FreshDatabaseExtension implements BeforeAllCallback {

    private static final Duration QUIET_TIMEOUT = Duration.ofSeconds(30);

    private static boolean startingPointKept;

    @Override
    public void beforeAll(ExtensionContext context) throws Exception {
        ApplicationContext application = SpringExtension.getApplicationContext(context);
        if (!TestDatabases.isShared(application.getEnvironment().getProperty("spring.datasource.url"))) return;
        putBackStartingPoint(application);
    }

    /** Puts the shared database back to its starting point now (the first time: keeps it as that). */
    static void putBackStartingPoint(ApplicationContext application) throws SQLException, InterruptedException {
        synchronized (FreshDatabaseExtension.class) {
            HikariPoolMXBean pool = application.getBean(DataSource.class).unwrap(HikariDataSource.class).getHikariPoolMXBean();
            pool.suspendPool();
            try {
                closeConnections(pool);
                if (!startingPointKept) {
                    // The first class starts from the starting point as it is.
                    TestDatabases.snapshotShared();
                    startingPointKept = true;
                    return;
                }
                TestDatabases.restoreShared();
            } finally {
                pool.resumePool();
            }
            application.publishEvent(new DatabaseReplacedEvent());
            AbstractIntegrationTest.forgetTokens();
        }
    }

    /** Waits for every connection in use to be given back, then closes them all. */
    private static void closeConnections(HikariPoolMXBean pool) throws SQLException, InterruptedException {
        Instant deadline = Instant.now().plus(QUIET_TIMEOUT);
        while (pool.getActiveConnections() > 0) {
            if (Instant.now().isAfter(deadline)) {
                throw new SQLException(pool.getActiveConnections() + " connection(s) still in use after " + QUIET_TIMEOUT);
            }
            Thread.sleep(20);
        }
        pool.softEvictConnections();
    }
}
