/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access;

import org.ntrloc.graph.configuration.access.grant.GrantStoreReader;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.ntrloc.graph.configuration.access.grant.GrantStoreWriter;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord;
import org.ntrloc.graph.configuration.access.category.CategoryStoreWriter;
import org.ntrloc.graph.configuration.access.grant.Permission;
import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.configuration.access.role.RoleStoreReader;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import org.ntrloc.graph.configuration.access.role.Role;
import java.util.UUID;

// Grants and categories (docs/ntrloc-drafts-plan.md step 1.2): their only writer, and where a user's
// grants are read for permission checks. Categories exist to scope grants, so one service owns both
// stores: a category's grants go before the category, in one transaction. Each write is one transaction;
// the Grant Store rebuilds its view once that commits.
@Service
public class AccessService {

    private static final String CATEGORY_KEY_PREFIX = "category:";

    private final GrantStoreReader grantReader;
    private final GrantStoreWriter grantWriter;
    private final CategoryStoreReader categoryReader;
    private final CategoryStoreWriter categoryWriter;
    private final RoleStoreReader roleReader;
    private final ChangeLog changeLog;
    private final org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStoreReader pipelines;

    public AccessService(GrantStoreReader grantReader, GrantStoreWriter grantWriter, CategoryStoreReader categoryReader,
                         CategoryStoreWriter categoryWriter, RoleStoreReader roleReader, ChangeLog changeLog,
                         org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStoreReader pipelines) {
        this.pipelines = pipelines;
        this.grantReader = grantReader;
        this.roleReader = roleReader;
        this.grantWriter = grantWriter;
        this.categoryReader = categoryReader;
        this.categoryWriter = categoryWriter;
        this.changeLog = changeLog;
    }

    /**
     * This user's live grants, for every permission question in a request. Admins get a view that
     * allows everything. Demands a real principal, as every read and write service does
     * (docs/ntrloc-principal-enforcement-plan.md, Part C).
     */
    @PreAuthorize("#user != null")
    public UserGrantsView getUserGrants(NtrlocPrincipal user) {
        return user.isAdmin() ? UserGrantsView.forAdmin() : grantReader.getGrantsView().forUser(user.id(), user.groupIds());
    }

    // --- Categories ---

    // Categories change in live only by applying a changeset (docs/ntrloc-changesets-plan.md Phase 3), and set-up.
    // Each change is one changelog entry (category:<id>), which open changesets reconcile against.

    @Transactional
    public CategoryRecord createCategory(String name, String description, String scopeKind, UUID scopeId) {
        return createCategory(null, name, description, scopeKind, scopeId);
    }

    /** A new category, keeping the id given (a changeset's) or with a new one when null. */
    @Transactional
    public CategoryRecord createCategory(@org.springframework.lang.Nullable UUID id, String name, String description, String scopeKind, UUID scopeId) {
        CategoryRecord created = categoryWriter.createCategory(id, name, description, scopeKind, scopeId);
        changeLog.append("category.created", CATEGORY_KEY_PREFIX + created.id(), List.of(created.id(), scopeId), null, Map.of("name", name));
        return created;
    }

    @Transactional
    public Optional<CategoryRecord> updateCategory(UUID id, String name, String description) {
        String before = categoryReader.getCategoryNames(Set.of(id)).get(id);
        Optional<CategoryRecord> updated = categoryWriter.updateCategory(id, name, description);
        updated.ifPresent(c -> changeLog.append("category.updated", CATEGORY_KEY_PREFIX + id, List.of(id, c.scopeId()),
                before == null ? null : Map.of("name", before), Map.of("name", name)));
        return updated;
    }

    /**
     * After a schema change has committed (SchemaService, on every node): deleting a schema element deletes
     * its grants by database cascade, which the grant view wouldn't otherwise see.
     */
    public void schemaChanged() {
        grantWriter.reloadAfterCascade();
    }

    /** The principal's own permissions in live (not those it gets through groups). */
    public Set<Permission> getPermissions(String principalType, UUID principalId) {
        return grantReader.getPermissions(principalType, principalId);
    }

    /** Replaces every grant compiled from this role (RoleService, in its transaction). */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void replaceRoleGrants(UUID roleId, List<org.ntrloc.graph.configuration.access.grant.CompiledGrant> grants) {
        grantWriter.replaceRoleGrants(roleId, grants);
    }

        /** Removes every grant to these users or groups, as they're deleted (UserService), in the caller's transaction. */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void deleteGrantsForPrincipals(String principalType, Collection<UUID> principalIds) {
        grantWriter.deleteGrantsForPrincipals(principalType, principalIds);
    }

    // Refused while a role names the category (as its own, or a link list's far category) or a pipeline does: only
    // roles give grants, so a category no role names has none to take with it. One changelog entry.
    @Transactional
    public void deleteCategory(UUID id) {
        String name = categoryReader.getCategoryNames(Set.of(id)).get(id);
        requireUnused(name, id, roleReader.getAllRoles(), pipelines.getAllPipelines().stream().map(p -> p.pipeline()).toList());
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("name", name);
        categoryWriter.deleteCategory(id);
        changeLog.append("category.deleted", CATEGORY_KEY_PREFIX + id, List.of(id), before, null);
    }

    /**
     * Refuses (IllegalArgumentException) while any of these roles or pipelines names the category: a role as its own
     * or a link list's far category, a pipeline in a block. Shared with changesets, which pass theirs.
     */
    public static void requireUnused(String name, UUID categoryId, Collection<Role> roles, Collection<org.ntrloc.graph.configuration.access.lang.Pipeline> pipelines) {
        List<String> users = roles.stream()
                .filter(r -> r.categoryIds().contains(categoryId) || r.links().stream().anyMatch(l -> l.farCategoryIds().contains(categoryId)))
                .map(r -> "'" + r.name() + "'").toList();
        if (!users.isEmpty()) {
            throw new IllegalArgumentException("Category '" + name + "' is used by " + (users.size() == 1 ? "role " : "roles ")
                    + String.join(", ", users) + "; take it out of them first");
        }
        if (pipelines.stream().anyMatch(p -> p.categoryIds().contains(categoryId))) {
            throw new IllegalArgumentException("Category '" + name + "' is used by its item type's category pipeline; take it out of the pipeline first");
        }
    }
}
