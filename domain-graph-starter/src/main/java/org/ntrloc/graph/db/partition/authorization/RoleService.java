package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.RoleStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.RoleStoreWriter;
import org.ntrloc.graph.db.partition.changelog.ChangeLog;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

// Roles and their assignments (docs/ntrloc-roles-plan.md A.1): the Role Store's only writer. Each write is
// one transaction and leaves one changelog entry. A role is checked against the schema before it's saved
// (RoleValidator, A.2); compiling roles into grants is A.3.
@Service
public class RoleService {

    private final RoleStoreReader roleReader;
    private final RoleStoreWriter roleWriter;
    private final RoleValidator validator;
    private final ChangeLog changeLog;

    public RoleService(RoleStoreReader roleReader, RoleStoreWriter roleWriter, RoleValidator validator, ChangeLog changeLog) {
        this.roleReader = roleReader;
        this.roleWriter = roleWriter;
        this.validator = validator;
        this.changeLog = changeLog;
    }

    public Optional<Role> getRole(UUID id) {
        return roleReader.findRole(id);
    }

    public List<Role> getRolesForItemType(UUID itemTypeId) {
        return roleReader.getRolesForItemType(itemTypeId);
    }

    public List<Role.Assignment> getAssignments(UUID roleId) {
        return roleReader.getAssignments(roleId);
    }

    /** Throws {@link RoleValidator.InvalidRoleException} listing every problem when the role can't be saved. */
    @Transactional
    public Role createRole(Role role) {
        validator.validate(role);
        Role created = roleWriter.createRole(role);
        changeLog.append("role.created", key(created.id()), List.of(created.id(), created.itemTypeId()), null, summary(created));
        return created;
    }

    /**
     * Replaces a role's definition. Its item type and kind can't change: what its parts mean depends on
     * both. Empty when there's no such role.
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
        changeLog.append("role.updated", key(role.id()), List.of(role.id(), role.itemTypeId()), summary(before), summary(role));
        return roleReader.findRole(role.id());
    }

    /** False when there was no such role. Its assignments go with it. */
    @Transactional
    public boolean deleteRole(UUID id) {
        Optional<Role> existing = roleReader.findRole(id);
        if (existing.isEmpty()) return false;
        roleWriter.deleteRole(id);
        changeLog.append("role.deleted", key(id), List.of(id, existing.get().itemTypeId()), summary(existing.get()), null);
        return true;
    }

    /** False when the principal already held the role. */
    @Transactional
    public boolean assign(UUID roleId, String principalType, UUID principalId) {
        boolean added = roleWriter.addAssignment(new Role.Assignment(roleId, principalType, principalId));
        if (added) {
            changeLog.append("role.assigned", key(roleId), List.of(roleId, principalId), null,
                    Map.of("principalType", principalType, "principalId", principalId));
        }
        return added;
    }

    /** False when the principal didn't hold the role. */
    @Transactional
    public boolean unassign(UUID roleId, String principalType, UUID principalId) {
        boolean removed = roleWriter.removeAssignment(new Role.Assignment(roleId, principalType, principalId));
        if (removed) {
            changeLog.append("role.unassigned", key(roleId), List.of(roleId, principalId),
                    Map.of("principalType", principalType, "principalId", principalId), null);
        }
        return removed;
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
