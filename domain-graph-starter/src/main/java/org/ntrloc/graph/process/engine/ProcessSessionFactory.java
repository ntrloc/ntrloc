/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.engine;

import org.flowable.common.engine.impl.interceptor.CommandContext;
import org.flowable.common.engine.impl.interceptor.Session;
import org.flowable.common.engine.impl.interceptor.SessionFactory;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Opens a ProcessSession for each engine command, for the process and DMN engines alike. */
public class ProcessSessionFactory implements SessionFactory {

    private final JdbcClient jdbcClient;

    /**
     * Creates the factory.
     *
     * @param jdbcClient given to each session
     */
    public ProcessSessionFactory(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public Class<?> getSessionType() {
        return ProcessSession.class;
    }

    @Override
    public Session openSession(CommandContext commandContext) {
        return new ProcessSession(jdbcClient);
    }
}
