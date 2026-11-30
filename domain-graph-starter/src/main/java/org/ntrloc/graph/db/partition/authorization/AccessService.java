package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.GrantsView;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryStoreReader;
import org.ntrloc.graph.db.partition.changelog.ChangeLog;
import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreWriter;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryStoreReader.CategoryRow;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryStoreWriter;
import org.ntrloc.graph.db.partition.authorization.repository.Permission;
import org.ntrloc.graph.db.partition.authorization.repository.UserGrantsView;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

// Grants and categories (docs/ntrloc-drafts-plan.md step 1.2): their only writer, and where a user's
// grants are read for permission checks. Categories exist to scope grants, so one service owns both
// stores: a category's grants go before the category, in one transaction. Each write is one transaction;
// the Grant Store rebuilds its view once that commits.
@Service
public class AccessService {

    private final GrantStoreReader grantReader;
    private final GrantStoreWriter grantWriter;
    private final CategoryStoreReader categoryReader;
    private final CategoryStoreWriter categoryWriter;
    private final ChangeLog changeLog;

    public AccessService(GrantStoreReader grantReader, GrantStoreWriter grantWriter, CategoryStoreReader categoryReader,
                         CategoryStoreWriter categoryWriter, ChangeLog changeLog) {
        this.grantReader = grantReader;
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

    @Transactional
    public CategoryRow createCategory(String name, String description, String scopeKind, UUID scopeId) {
        return categoryWriter.createCategory(name, description, scopeKind, scopeId);
    }

    @Transactional
    public Optional<CategoryRow> updateCategory(UUID id, String name, String description) {
        return categoryWriter.updateCategory(id, name, description);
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
    public void replaceRoleGrants(UUID roleId, List<org.ntrloc.graph.db.partition.authorization.repository.CompiledGrant> grants) {
        grantWriter.replaceRoleGrants(roleId, grants);
    }

        /** Removes every grant to these users or groups, as they're deleted (UserService), in the caller's transaction. */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void deleteGrantsForPrincipals(String principalType, Collection<UUID> principalIds) {
        grantWriter.deleteGrantsForPrincipals(principalType, principalIds);
    }

    // One changelog entry for the category, listing the grants that go with it (docs/ntrloc-system-model-notes.md §13.6).
    @Transactional
    public void deleteCategory(UUID id) {
        GrantsView view = grantReader.getGrantsView();
        List<Map<String, Object>> grants = new ArrayList<>();
        List<UUID> refs = new ArrayList<>(List.of(id));
        view.rows().categoryGrants().stream().filter(g -> g.categoryId().equals(id)).forEach(g -> {
            var permissions = view.permissionsOf(g.principalType(), g.principalId()).stream().filter(p -> id.equals(p.categoryId())).toList();
            if (permissions.isEmpty()) return;
            grants.add(Map.of("principalType", g.principalType(), "principalId", g.principalId(), "permissions", permissions));
            refs.add(g.principalId());
        });
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("name", categoryReader.getCategoryNames(Set.of(id)).get(id));
        before.put("grants", grants);
        grantWriter.deleteGrantsForCategory(id);
        categoryWriter.deleteCategory(id);
        changeLog.append("category.deleted", "category:" + id, refs, before, null);
    }
}
