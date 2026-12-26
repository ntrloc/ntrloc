/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/** A changeset's category overrides (table changeset_category). Written only by ChangesetCategoryService. */
@Component
public class ChangesetCategoryStore implements ChangesetCategoryStoreWriter {

    private static final String PARAM_CHANGESET_ID = "changesetId";

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public ChangesetCategoryStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public List<CategoryOverride> categoryOverrides(UUID changesetId) {
        return jdbcClient.sql("""
                SELECT category_id, created, deleted, name, description, scope_kind, scope_id, base_position
                FROM changeset_category WHERE changeset_id = :changesetId ORDER BY category_id
                """)
                .param(PARAM_CHANGESET_ID, changesetId)
                .query((rs, _) -> {
                    UUID id = rs.getObject("category_id", UUID.class);
                    boolean deleted = rs.getBoolean("deleted");
                    CategoryRecord category = deleted ? null : new CategoryRecord(id, rs.getString("name"), rs.getString("description"),
                            rs.getString("scope_kind"), rs.getObject("scope_id", UUID.class));
                    return new CategoryOverride(id, rs.getBoolean("created"), deleted, category, rs.getLong("base_position"));
                })
                .list();
    }

    @Override
    public void putCategory(UUID changesetId, CategoryOverride o) {
        CategoryRecord c = o.category();
        jdbcClient.sql("""
                INSERT INTO changeset_category (changeset_id, category_id, created, deleted, name, description, scope_kind, scope_id, base_position)
                VALUES (:changesetId, :categoryId, :created, :deleted, :name, :description, :scopeKind, :scopeId, :base)
                ON CONFLICT (changeset_id, category_id) DO UPDATE SET created = EXCLUDED.created, deleted = EXCLUDED.deleted,
                    name = EXCLUDED.name, description = EXCLUDED.description, scope_kind = EXCLUDED.scope_kind,
                    scope_id = EXCLUDED.scope_id, base_position = EXCLUDED.base_position
                """)
                .param(PARAM_CHANGESET_ID, changesetId).param("categoryId", o.categoryId())
                .param("created", o.created()).param("deleted", o.deleted())
                .param("name", c == null ? null : c.name()).param("description", c == null ? null : c.description())
                .param("scopeKind", c == null ? null : c.scopeKind()).param("scopeId", c == null ? null : c.scopeId())
                .param("base", o.basePosition())
                .update();
    }

    @Override
    public void removeCategory(UUID changesetId, UUID categoryId) {
        jdbcClient.sql("DELETE FROM changeset_category WHERE changeset_id = :changesetId AND category_id = :categoryId")
                .param(PARAM_CHANGESET_ID, changesetId).param("categoryId", categoryId).update();
    }
}
