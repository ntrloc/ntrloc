/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The Category Store: category definitions (authorization_category). Grants made against categories are the Grant
 * Store's; which items carry a category is the register's. Reads through CategoryStoreReader, writes through
 * CategoryStoreWriter.
 */
@Component
public class CategoryStore implements CategoryStoreReader, CategoryStoreWriter {

    private static final String COL_DESCRIPTION = "description";

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public CategoryStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    // A category's scope is required: it's what its grants mean anything against. Whether the scope resolves isn't
    // checked yet.

    @Override
    public CategoryRecord createCategory(UUID id, String name, String description, String scopeKind, UUID scopeId) {
        UUID created = jdbcClient.sql("""
                INSERT INTO authorization_category (id, name, description, scope_kind, scope_id)
                VALUES (COALESCE(CAST(:id AS uuid), uuidv7()), :name, :description, :scopeKind, :scopeId) RETURNING id
                """)
                .param("id", id).param("name", name).param(COL_DESCRIPTION, description)
                .param("scopeKind", scopeKind).param("scopeId", scopeId)
                .query(UUID.class).single();
        return new CategoryRecord(created, name, description, scopeKind, scopeId);
    }

    /**
     * Renames a category or changes its description; its scope never changes, as its grants depend on it. Empty when
     * there's no such category.
     */
    @Override
    public Optional<CategoryRecord> updateCategory(UUID id, String name, String description) {
        return jdbcClient.sql("""
                UPDATE authorization_category SET name = :name, description = :description
                WHERE id = :id RETURNING id, name, description, scope_kind, scope_id
                """)
                .param("id", id).param("name", name).param(COL_DESCRIPTION, description)
                .query((rs, _) -> new CategoryRecord(
                        rs.getObject("id", UUID.class), rs.getString("name"), rs.getString(COL_DESCRIPTION),
                        rs.getString("scope_kind"), rs.getObject("scope_id", UUID.class)))
                .optional();
    }

    // No role may name it any more (AccessService), so it has no grants.
    @Override
    public void deleteCategory(UUID id) {
        jdbcClient.sql("DELETE FROM authorization_category WHERE id = :id").param("id", id).update();
    }

    @Override
    public List<CategoryRecord> getAllCategories() {
        return jdbcClient.sql("SELECT id, name, description, scope_kind, scope_id FROM authorization_category ORDER BY name")
                .query((rs, _) -> new CategoryRecord(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString(COL_DESCRIPTION),
                        rs.getString("scope_kind"),
                        rs.getObject("scope_id", UUID.class)))
                .list();
    }

    /** Each category's name, for the given ids; unknown ids are absent. */
    @Override
    public Map<UUID, String> getCategoryNames(Set<UUID> categoryIds) {
        if (categoryIds.isEmpty()) return Map.of();
        Map<UUID, String> names = new HashMap<>();
        jdbcClient.sql("SELECT id, name FROM authorization_category WHERE id IN (:ids)")
                .param("ids", categoryIds)
                .query((RowCallbackHandler) rs -> names.put(rs.getObject("id", UUID.class), rs.getString("name")));
        return names;
    }
}
