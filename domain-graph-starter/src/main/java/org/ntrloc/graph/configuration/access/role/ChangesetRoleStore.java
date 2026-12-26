/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

/**
 * A changeset's role and assignment overrides (tables changeset_role, changeset_role_assignment). A role is held whole,
 * as JSON. Written only by ChangesetRoleService.
 */
@Component
public class ChangesetRoleStore implements ChangesetRoleStoreWriter {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String PARAM_CHANGESET_ID = "changesetId";
    private static final String PARAM_ROLE_ID = "roleId";

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public ChangesetRoleStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public List<RoleOverride> roleOverrides(UUID changesetId) {
        return jdbcClient.sql("""
                SELECT role_id, item_type_id, created, deleted, role::text AS role, base_position
                FROM changeset_role WHERE changeset_id = :changesetId ORDER BY role_id
                """)
                .param(PARAM_CHANGESET_ID, changesetId)
                .query((rs, _) -> {
                    String json = rs.getString("role");
                    return new RoleOverride(rs.getObject("role_id", UUID.class), rs.getObject("item_type_id", UUID.class), rs.getBoolean("created"),
                            rs.getBoolean("deleted"), json == null ? null : JSON.readValue(json, Role.class), rs.getLong("base_position"));
                })
                .list();
    }

    @Override
    public List<AssignmentOverride> assignmentOverrides(UUID changesetId) {
        return jdbcClient.sql("""
                SELECT role_id, principal_type, principal_id, assigned, base_assigned
                FROM changeset_role_assignment WHERE changeset_id = :changesetId ORDER BY role_id, principal_type, principal_id
                """)
                .param(PARAM_CHANGESET_ID, changesetId)
                .query((rs, _) -> new AssignmentOverride(rs.getObject("role_id", UUID.class), rs.getString("principal_type"),
                        rs.getObject("principal_id", UUID.class), rs.getBoolean("assigned"), rs.getBoolean("base_assigned")))
                .list();
    }

    @Override
    public void putRole(UUID changesetId, RoleOverride o) {
        jdbcClient.sql("""
                INSERT INTO changeset_role (changeset_id, role_id, item_type_id, created, deleted, role, base_position)
                VALUES (:changesetId, :roleId, :itemTypeId, :created, :deleted, CAST(:role AS jsonb), :base)
                ON CONFLICT (changeset_id, role_id) DO UPDATE SET item_type_id = EXCLUDED.item_type_id, created = EXCLUDED.created,
                    deleted = EXCLUDED.deleted, role = EXCLUDED.role, base_position = EXCLUDED.base_position
                """)
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_ROLE_ID, o.roleId()).param("itemTypeId", o.itemTypeId())
                .param("created", o.created()).param("deleted", o.deleted())
                .param("role", o.role() == null ? null : JSON.writeValueAsString(o.role())).param("base", o.basePosition())
                .update();
    }

    @Override
    public void removeRole(UUID changesetId, UUID roleId) {
        jdbcClient.sql("DELETE FROM changeset_role WHERE changeset_id = :changesetId AND role_id = :roleId")
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_ROLE_ID, roleId).update();
    }

    @Override
    public void putAssignment(UUID changesetId, AssignmentOverride o) {
        jdbcClient.sql("""
                INSERT INTO changeset_role_assignment (changeset_id, role_id, principal_type, principal_id, assigned, base_assigned)
                VALUES (:changesetId, :roleId, :type, :principalId, :assigned, :base)
                ON CONFLICT (changeset_id, role_id, principal_type, principal_id) DO UPDATE SET assigned = EXCLUDED.assigned,
                    base_assigned = EXCLUDED.base_assigned
                """)
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_ROLE_ID, o.roleId()).param("type", o.principalType())
                .param("principalId", o.principalId()).param("assigned", o.assigned()).param("base", o.baseAssigned())
                .update();
    }

    @Override
    public void removeAssignment(UUID changesetId, UUID roleId, String principalType, UUID principalId) {
        jdbcClient.sql("""
                DELETE FROM changeset_role_assignment
                WHERE changeset_id = :changesetId AND role_id = :roleId AND principal_type = :type AND principal_id = :principalId
                """)
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_ROLE_ID, roleId).param("type", principalType)
                .param("principalId", principalId).update();
    }

    @Override
    public void removeAssignmentsOf(UUID changesetId, UUID roleId) {
        jdbcClient.sql("DELETE FROM changeset_role_assignment WHERE changeset_id = :changesetId AND role_id = :roleId")
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_ROLE_ID, roleId).update();
    }
}
