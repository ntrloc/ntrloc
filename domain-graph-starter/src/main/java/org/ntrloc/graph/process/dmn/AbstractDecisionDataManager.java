/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.dmn;

import org.flowable.common.engine.impl.context.Context;
import org.flowable.common.engine.impl.persistence.entity.Entity;
import org.ntrloc.graph.process.engine.ProcessSession;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.UUID;

/**
 * The DMN engine's counterpart to AbstractProcessDataManager, sharing its ProcessSession: one session factory serves
 * both engines.
 */
abstract class AbstractDecisionDataManager {

    /**
     * The current command's session.
     *
     * @return the session
     */
    protected ProcessSession session() {
        return Context.getCommandContext().getSession(ProcessSession.class);
    }

    /**
     * The session's SQL client.
     *
     * @return the client
     */
    protected JdbcClient jdbcClient() {
        return session().jdbcClient();
    }

    /**
     * Gives an entity a new id if it has none: Flowable's own insert would, but it's bypassed here.
     *
     * @param entity the entity about to be inserted
     */
    protected void assignIdIfMissing(Entity entity) {
        if (entity.getId() == null) {
            entity.setId(UUID.randomUUID().toString());
        }
    }
}
