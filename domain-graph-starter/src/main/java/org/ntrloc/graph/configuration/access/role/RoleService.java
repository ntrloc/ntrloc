/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.SchemaAppliedEvent;
import org.ntrloc.graph.configuration.schema.SchemaApplyingEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Roles and their assignments: the Role Store's only writer. Each write is one transaction and leaves one changelog
 * entry. A role is checked against the schema before it's saved (RoleValidator), and its grants are compiled again in
 * the same transaction whenever the role or who holds it changes (RoleCompiler) -- and for every role once a schema
 * change has been applied, since property groups are expanded at compile time.
 */
@Service
public class RoleService {

    private final RoleStoreReader roleReader;
    private final RoleStoreWriter roleWriter;
    private final RoleValidator validator;
    private final RoleCompiler compiler;
    private final AccessService accessService;
    private final SchemaService schemaService;
    private final ChangeLog changeLog;

    /**
     * Creates the service.
     *
     * @param roleReader reads roles
     * @param roleWriter writes roles
     * @param validator checks roles against the schema
     * @param compiler compiles grants
     * @param accessService stores compiled grants
     * @param schemaService reads the schema
     * @param changeLog the live changelog
     */
    public RoleService(RoleStoreReader roleReader, RoleStoreWriter roleWriter, RoleValidator validator, RoleCompiler compiler,
                       AccessService accessService, SchemaService schemaService, ChangeLog changeLog) {
        this.roleReader = roleReader;
        this.roleWriter = roleWriter;
        this.validator = validator;
        this.compiler = compiler;
        this.accessService = accessService;
        this.schemaService = schemaService;
        this.changeLog = changeLog;
    }

    /**
     * A role.
     *
     * @param id the role
     * @return the role, or empty
     */
    public Optional<Role> getRole(UUID id) {
        return roleReader.findRole(id);
    }

    /**
     * Every role.
     *
     * @return the roles
     */
    public List<Role> getAllRoles() {
        return roleReader.getAllRoles();
    }

    /**
     * An item type's roles.
     *
     * @param itemTypeId the item type
     * @return the roles
     */
    public List<Role> getRolesForItemType(UUID itemTypeId) {
        return roleReader.getRolesForItemType(itemTypeId);
    }

    /**
     * A role's assignments.
     *
     * @param roleId the role
     * @return the assignments
     */
    public List<Role.Assignment> getAssignments(UUID roleId) {
        return roleReader.getAssignments(roleId);
    }

    /**
     * Throws {@link RoleValidator.InvalidRoleException} listing every problem when the role can't be saved.
     *
     * @param role the role
     * @return the role, with its id
     */
    @Transactional
    public Role createRole(Role role) {
        validator.validate(role);
        Role created = roleWriter.createRole(role);
        compile(created.id());
        changeLog.append("role.created", key(created.id()), List.of(created.id(), created.itemTypeId()), null, summary(created));
        return created;
    }

    /**
     * Replaces a role's definition. Its item type and kind can't change: what its parts mean depends on
     * both. Empty when there's no such role.
     *
     * @param role the role
     * @return the role, or empty
     */
    @Transactional
    public Optional<Role> updateRole(Role role) {
        Optional<Role> existing = roleReader.findRole(role.id());
        if (existing.isEmpty()) return Optional.empty();
        Role before = existing.get();
        if (!before.itemTypeId().equals(role.itemTypeId()) || before.kind() != role.kind()) {
            throw new IllegalArgumentException("a role's item type and kind can't change");
        }
        validator.validate(role);
        roleWriter.replaceRole(role);
        compile(role.id());
        changeLog.append("role.updated", key(role.id()), List.of(role.id(), role.itemTypeId()), summary(before), summary(role));
        return roleReader.findRole(role.id());
    }

    /**
     * False when there was no such role. Its assignments and grants go with it.
     *
     * @param id the role
     * @return whether there was one
     */
    @Transactional
    public boolean deleteRole(UUID id) {
        Optional<Role> existing = roleReader.findRole(id);
        if (existing.isEmpty()) return false;
        accessService.replaceRoleGrants(id, List.of());
        roleWriter.deleteRole(id);
        changeLog.append("role.deleted", key(id), List.of(id, existing.get().itemTypeId()), summary(existing.get()), null);
        return true;
    }

    /**
     * False when the principal already held the role.
     *
     * @param roleId the role
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @return whether it was assigned
     */
    @Transactional
    public boolean assign(UUID roleId, String principalType, UUID principalId) {
        boolean added = roleWriter.addAssignment(new Role.Assignment(roleId, principalType, principalId));
        if (added) {
            compile(roleId);
            changeLog.append("role.assigned", key(roleId), List.of(roleId, principalId), null,
                    Map.of("principalType", principalType, "principalId", principalId));
        }
        return added;
    }

    /**
     * False when the principal didn't hold the role.
     *
     * @param roleId the role
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @return whether it was unassigned
     */
    @Transactional
    public boolean unassign(UUID roleId, String principalType, UUID principalId) {
        boolean removed = roleWriter.removeAssignment(new Role.Assignment(roleId, principalType, principalId));
        if (removed) {
            compile(roleId);
            changeLog.append("role.unassigned", key(roleId), List.of(roleId, principalId),
                    Map.of("principalType", principalType, "principalId", principalId), null);
        }
        return removed;
    }

    /**
     * Users or groups being deleted (UserService, in its transaction): their assignments go. Their grants are
     * deleted with them by AccessService; the roles they held are compiled again, which leaves them out. The
     * user's or group's own deletion entry records it.
     *
     * @param principalType USER or USER_GROUP
     * @param principalIds the principals
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void removeAssignmentsForPrincipals(String principalType, Collection<UUID> principalIds) {
        Set<UUID> roles = roleWriter.removeAssignmentsForPrincipals(principalType, principalIds);
        roles.forEach(this::compile);
    }

    /** Every role compiled again, against the schema as it now is. */
    @Transactional
    public void compileAll() {
        roleReader.getAllRoles().forEach(role -> compile(role.id()));
    }

    /**
     * Compiles every role's grants again once a schema change is applied; removed types' roles lose theirs.
     *
     * @param event the event
     */
    @EventListener
    @Transactional
    public void onSchemaApplied(SchemaAppliedEvent event) {
        roleReader.getRoleIdsOfRemovedItemTypes().forEach(id -> accessService.replaceRoleGrants(id, List.of()));
        compileAll();
    }

    /**
     * A schema change about to be applied (in its transaction) is refused while it would leave a role invalid:
     * removing something a role names, or a list value it allows or pre-fills. The admin changes the roles
     * first. Removing an item type takes its own roles with it (dormant), so they're out of sight before this looks.
     *
     * @param event the event
     */
    @EventListener
    public void onSchemaApplying(SchemaApplyingEvent event) {
        RoleProblemWording wording = new RoleProblemWording(schemaService.getAdminSchema());
        List<String> problems = new ArrayList<>();
        for (Role role : roleReader.getAllRoles()) {
            validator.check(role, event.schema()).forEach(problem -> problems.add(wording.describe(role, problem)));
        }
        if (!problems.isEmpty()) {
            event.refuse("Roles still depend on what this change removes or alters; change them first: " + String.join("; ", problems) + ".");
        }
    }

    /**
     * Locks the role first: compiling replaces all its grants, so two changes to one role compiling at once would each
     * miss the rows the other inserts. Waiting here, the later change then reads what the earlier one committed.
     */
    private void compile(UUID roleId) {
        if (!roleWriter.lockRole(roleId)) return;
        roleReader.findRole(roleId).ifPresent(role ->
                accessService.replaceRoleGrants(roleId, compiler.compile(role, roleReader.getAssignments(roleId), schemaService.getAdminSchema())));
    }

    private static String key(UUID roleId) {
        return "role:" + roleId;
    }

    private static Map<String, Object> summary(Role role) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("name", role.name());
        summary.put("kind", role.kind().name());
        summary.put("itemTypeId", role.itemTypeId());
        return summary;
    }
}
