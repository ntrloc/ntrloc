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

// The Category Store: category definitions (authorization_category). Grants made against categories are the
// Grant Store's; which items carry a category is the register's (docs/ntrloc-drafts-plan.md step 1.1).
// Reads through CategoryStoreReader, writes through CategoryStoreWriter.
@Component
public class CategoryStore implements CategoryStoreReader, CategoryStoreWriter {

    private static final String COL_DESCRIPTION = "description";

    private final JdbcClient jdbcClient;

    public CategoryStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    // scope_kind/scope_id are mandatory at creation -- a category's scope is what makes its property/
    // link-perspective grants meaningful at all (see docs/ntrloc-marker-admin-ui-design-notes.md).
    // Deeper validation (does scope_id actually resolve to a real item/trait/perspective, are
    // referenced properties/perspectives actually within scope) is deliberately not implemented yet --
    // this pass is the schema/grant-shape refactor; scope *enforcement* is later, separately-scoped
    // work per the design doc's own sequencing.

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

    // Name/description only -- scope is immutable after creation (see the design doc: scope is
    // what a category's grants are validated against, so changing it out from under existing grants
    // would silently invalidate them). The grants view keys everything by category id, never by
    // name/description, so nothing to rebuild there.
    // Empty when there's no such category -- e.g. someone else deleted it meanwhile.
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
