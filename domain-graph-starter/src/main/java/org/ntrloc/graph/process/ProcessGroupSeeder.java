/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process;

import jakarta.annotation.PostConstruct;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.DependsOn;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Seeds a "reviewers" process group, with the seeded local user in it, when local accounts are seeded. */
@Component
@ConditionalOnProperty(prefix = "graph.security.identity", name = "seed-local-accounts", havingValue = "true")
@DependsOn("localAccountSeeder")
@DependsOnDatabaseInitialization
public class ProcessGroupSeeder {

    private final ProcessGroupStore groupStore;
    private final UserStore userStore;
    private final JdbcClient jdbcClient;

    /**
     * Creates the seeder.
     *
     * @param groupStore where the group is created
     * @param userStore finds the local user
     * @param jdbcClient checks whether the group exists
     */
    public ProcessGroupSeeder(ProcessGroupStore groupStore, UserStore userStore, JdbcClient jdbcClient) {
        this.groupStore = groupStore;
        this.userStore = userStore;
        this.jdbcClient = jdbcClient;
    }

    @PostConstruct
    void init() {
        boolean exists = jdbcClient.sql("SELECT COUNT(*) FROM process_group WHERE name = :name")
                .param("name", "reviewers")
                .query(Integer.class).single() > 0;
        if (exists) return;

        var reviewers = groupStore.createGroup("reviewers");
        userStore.findUserByEmail("localuser@local")
                .ifPresent(user -> groupStore.addUserToGroup(user.id(), reviewers.id()));
    }
}
