/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.ntrloc.graph.configuration.access.role.Role.Assignment;
import org.ntrloc.graph.configuration.access.role.Role.RoleBinaryLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleProperty;
import com.hazelcast.topic.ITopic;
import org.ntrloc.graph.runtime.cluster.ClusterService;
import org.ntrloc.graph.configuration.schema.SchemaAppliedEvent;
import org.ntrloc.graph.runtime.event.DatabaseReplacedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

// The Role Store: roles (authorization_role and its child tables) and their assignments
// (docs/ntrloc-roles-plan.md A.1). A role is written and read whole; replacing one rewrites its children.
// Reads through RoleStoreReader, writes through RoleStoreWriter.
//
// The roles a user holds, asked on every create and edit, are answered from an in-memory snapshot of every role
// and assignment, loaded when first asked for. Any committed role write clears it here and, through a cluster
// topic, on the other nodes; so does an applied schema change, since deleting an item type deletes its roles by
// cascade. Everything else reads the database.
@Component
public class RoleStore implements RoleStoreReader, RoleStoreWriter {

    private static final String ROLE_ID = "roleId";
    private static final String PARAM_VALUE = "value";
    private static final String COL_ROLE_ID = "role_id";
    private static final String PARAM_DESCRIPTION = "description";
    private static final String PARAM_PRINCIPAL_TYPE = "principalType";

    private static final String TOPIC_NAME = "rolesChanged";
    // Roles of a removed item type are dormant with it (docs/ntrloc-schema-evolution-plan.md decision 48).
    private static final String LIVE_TYPE = " JOIN schema_item ri ON ri.id = r.item_type_id AND ri.removal_id IS NULL";

    private final JdbcClient jdbcClient;
    private final ClusterService clusterService;
    private final ITopic<String> topic;
    private final AtomicReference<Snapshot> snapshot = new AtomicReference<>();
    // Bumped on every clear: a load that began before a clear isn't kept, since it may hold what the clear was for.
    private final AtomicLong generation = new AtomicLong();

    public RoleStore(JdbcClient jdbcClient, ClusterService clusterService) {
        this.jdbcClient = jdbcClient;
        this.clusterService = clusterService;
        this.topic = clusterService.getTopic(TOPIC_NAME);
        topic.addMessageListener(message -> {
            if (!message.getPublishingMember().equals(clusterService.getLocalMember())) clear();
        });
    }

    // --- The snapshot ---

    private record Snapshot(Map<UUID, List<Role>> rolesByItemType, List<Assignment> assignments) {}

    @Override
    public List<Role> getHeldRoles(UUID userId, Set<UUID> groupIds, UUID itemTypeId, Role.Kind kind) {
        Snapshot current = snapshot();
        Set<UUID> held = new HashSet<>();
        for (Assignment a : current.assignments()) {
            boolean mine = "USER".equals(a.principalType()) ? a.principalId().equals(userId) : groupIds.contains(a.principalId());
            if (mine) held.add(a.roleId());
        }
        return current.rolesByItemType().getOrDefault(itemTypeId, List.of()).stream()
                .filter(r -> r.kind() == kind && held.contains(r.id())).toList();
    }

    private Snapshot snapshot() {
        Snapshot current = snapshot.get();
        if (current != null) return current;
        long loadedAt = generation.get();
        Map<UUID, List<Role>> byType = new HashMap<>();
        getAllRoles().forEach(r -> byType.computeIfAbsent(r.itemTypeId(), _ -> new ArrayList<>()).add(r));
        Snapshot loaded = new Snapshot(byType, getAllAssignments());
        if (generation.get() == loadedAt) snapshot.compareAndSet(null, loaded);
        return loaded;
    }

    // Roles or assignments changed: clear once the caller's transaction commits, here and on every node.
    private void changed() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            clearEverywhere();
            return;
        }
        if (TransactionSynchronizationManager.hasResource(this)) return;
        TransactionSynchronizationManager.bindResource(this, Boolean.TRUE);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                TransactionSynchronizationManager.unbindResource(RoleStore.this);
                // Rolled back: a snapshot loaded inside the transaction may hold what it wrote, so it goes too.
                if (status == STATUS_COMMITTED) clearEverywhere();
                else clear();
            }
        });
    }

    private void clearEverywhere() {
        clear();
        topic.publish(UUID.randomUUID().toString());
    }

    @EventListener(SchemaAppliedEvent.class)
    void onSchemaApplied() {
        clearEverywhere();
    }

    // Only this node's: whoever replaced the database tells each node.
    @EventListener(DatabaseReplacedEvent.class)
    void onDatabaseReplaced() {
        clear();
    }

    private void clear() {
        generation.incrementAndGet();
        snapshot.set(null);
    }

    // --- Writing ---

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Role createRole(Role role) {
        // A role a changeset made keeps the id it had there.
        UUID id = jdbcClient.sql("""
                INSERT INTO authorization_role (id, item_type_id, name, description, kind, can_delete)
                VALUES (COALESCE(CAST(:id AS uuid), uuidv7()), :itemTypeId, :name, :description, :kind, :canDelete) RETURNING id
                """)
                .param("id", role.id()).param("itemTypeId", role.itemTypeId()).param("name", role.name())
                .param(PARAM_DESCRIPTION, role.description()).param("kind", role.kind().name())
                .param("canDelete", role.canDelete())
                .query(UUID.class).single();
        insertChildren(id, role);
        changed();
        return role.withId(id);
    }

    // The item type and kind are fixed at creation: what a role's rows mean depends on both.
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean replaceRole(Role role) {
        int updated = jdbcClient.sql("""
                UPDATE authorization_role SET name = :name, description = :description, can_delete = :canDelete
                WHERE id = :id
                """)
                .param("id", role.id()).param("name", role.name()).param(PARAM_DESCRIPTION, role.description())
                .param("canDelete", role.canDelete())
                .update();
        if (updated == 0) return false;
        deleteChildren(role.id());
        insertChildren(role.id(), role);
        changed();
        return true;
    }

    @Override
    public boolean deleteRole(UUID id) {
        boolean deleted = jdbcClient.sql("DELETE FROM authorization_role WHERE id = :id").param("id", id).update() > 0;
        if (deleted) changed();
        return deleted;
    }

    @Override
    public boolean lockRole(UUID id) {
        // NO KEY UPDATE, not UPDATE: an assignment insert already holds a key-share lock on this row (its foreign
        // key), which FOR UPDATE would deadlock against; NO KEY UPDATE still queues one locker behind another.
        return jdbcClient.sql("SELECT id FROM authorization_role WHERE id = :roleId FOR NO KEY UPDATE")
                .param(ROLE_ID, id).query(UUID.class).optional().isPresent();
    }

    @Override
    public boolean addAssignment(Assignment assignment) {
        boolean added = jdbcClient.sql("""
                INSERT INTO authorization_role_assignment (role_id, principal_type, principal_id)
                VALUES (:roleId, :principalType, :principalId) ON CONFLICT DO NOTHING
                """)
                .param(ROLE_ID, assignment.roleId()).param(PARAM_PRINCIPAL_TYPE, assignment.principalType())
                .param("principalId", assignment.principalId())
                .update() > 0;
        if (added) changed();
        return added;
    }

    @Override
    public boolean removeAssignment(Assignment assignment) {
        boolean removed = jdbcClient.sql("""
                DELETE FROM authorization_role_assignment
                WHERE role_id = :roleId AND principal_type = :principalType AND principal_id = :principalId
                """)
                .param(ROLE_ID, assignment.roleId()).param(PARAM_PRINCIPAL_TYPE, assignment.principalType())
                .param("principalId", assignment.principalId())
                .update() > 0;
        if (removed) changed();
        return removed;
    }

    @Override
    public Set<UUID> removeAssignmentsForPrincipals(String principalType, java.util.Collection<UUID> principalIds) {
        if (principalIds.isEmpty()) return Set.of();
        Set<UUID> roles = new HashSet<>(jdbcClient.sql("""
                DELETE FROM authorization_role_assignment
                WHERE principal_type = :principalType AND principal_id IN (:principalIds) RETURNING role_id
                """)
                .param(PARAM_PRINCIPAL_TYPE, principalType).param("principalIds", principalIds)
                .query(UUID.class).list());
        if (!roles.isEmpty()) changed();
        return roles;
    }

    // Links (and with them their categories and properties) and the role's own properties cascade from
    // these deletes; allowed values cascade from the properties.
    private void deleteChildren(UUID roleId) {
        for (String table : List.of("authorization_role_category", "authorization_role_item_item_link",
                "authorization_role_item_binary_link", "authorization_role_property",
                "authorization_role_transition", "authorization_role_state_machine_start")) {
            jdbcClient.sql("DELETE FROM " + table + " WHERE role_id = :roleId").param(ROLE_ID, roleId).update();
        }
    }

    private void insertChildren(UUID roleId, Role role) {
        for (UUID category : role.categoryIds()) {
            jdbcClient.sql("INSERT INTO authorization_role_category (role_id, category_id) VALUES (:roleId, :categoryId)")
                    .param(ROLE_ID, roleId).param("categoryId", category).update();
        }
        for (RoleProperty property : role.properties()) {
            insertProperty(new PropertyOwner(roleId, null, null), false, property);
        }
        for (RoleLink link : role.links()) {
            insertLink(roleId, link);
        }
        for (RoleBinaryLink link : role.binaryLinks()) {
            insertBinaryLink(roleId, link);
        }
        for (UUID transition : role.transitionIds()) {
            jdbcClient.sql("INSERT INTO authorization_role_transition (role_id, transition_id) VALUES (:roleId, :id)")
                    .param(ROLE_ID, roleId).param("id", transition).update();
        }
        for (UUID stateMachine : role.stateMachineStartIds()) {
            jdbcClient.sql("INSERT INTO authorization_role_state_machine_start (role_id, state_machine_id) VALUES (:roleId, :id)")
                    .param(ROLE_ID, roleId).param("id", stateMachine).update();
        }
    }

    private void insertLink(UUID roleId, RoleLink link) {
        UUID linkId = jdbcClient.sql("""
                INSERT INTO authorization_role_item_item_link (role_id, perspective_id, can_add, can_edit, can_remove)
                VALUES (:roleId, :perspectiveId, :canAdd, :canEdit, :canRemove) RETURNING id
                """)
                .param(ROLE_ID, roleId).param("perspectiveId", link.perspectiveId())
                .param("canAdd", link.canAdd()).param("canEdit", link.canEdit()).param("canRemove", link.canRemove())
                .query(UUID.class).single();
        for (UUID category : link.farCategoryIds()) {
            jdbcClient.sql("INSERT INTO authorization_role_item_item_link_category (role_link_id, category_id) VALUES (:linkId, :categoryId)")
                    .param("linkId", linkId).param("categoryId", category).update();
        }
        for (RoleProperty property : link.properties()) {
            insertProperty(new PropertyOwner(null, linkId, null), false, property);
        }
        for (RoleProperty property : link.addProperties()) {
            insertProperty(new PropertyOwner(null, linkId, null), true, property);
        }
    }

    private void insertBinaryLink(UUID roleId, RoleBinaryLink link) {
        UUID linkId = jdbcClient.sql("""
                INSERT INTO authorization_role_item_binary_link (role_id, perspective_id, can_add, can_edit, can_remove)
                VALUES (:roleId, :perspectiveId, :canAdd, :canEdit, :canRemove) RETURNING id
                """)
                .param(ROLE_ID, roleId).param("perspectiveId", link.perspectiveId())
                .param("canAdd", link.canAdd()).param("canEdit", link.canEdit()).param("canRemove", link.canRemove())
                .query(UUID.class).single();
        for (RoleProperty property : link.properties()) {
            insertProperty(new PropertyOwner(null, null, linkId), false, property);
        }
        for (RoleProperty property : link.addProperties()) {
            insertProperty(new PropertyOwner(null, null, linkId), true, property);
        }
    }

    // What a role property is under: the role itself, one of its item links, or one of its binary links (one of the three).
    private record PropertyOwner(UUID roleId, UUID roleLinkId, UUID roleBinaryLinkId) {}

    private void insertProperty(PropertyOwner owner, boolean onAdd, RoleProperty property) {
        UUID id = jdbcClient.sql("""
                INSERT INTO authorization_role_property (role_id, role_link_id, role_binary_link_id, on_add, property_id, property_group_id, prefill)
                VALUES (:roleId, :roleLinkId, :roleBinaryLinkId, :onAdd, :propertyId, :propertyGroupId, CAST(:prefill AS jsonb)) RETURNING id
                """)
                .param(ROLE_ID, owner.roleId()).param("roleLinkId", owner.roleLinkId()).param("roleBinaryLinkId", owner.roleBinaryLinkId())
                .param("onAdd", onAdd)
                .param("propertyId", property.propertyId()).param("propertyGroupId", property.propertyGroupId())
                .param("prefill", property.prefillJson())
                .query(UUID.class).single();
        for (String value : property.allowedValues()) {
            jdbcClient.sql("INSERT INTO authorization_role_allowed_value (role_property_id, value) VALUES (:id, :value)")
                    .param("id", id).param(PARAM_VALUE, value).update();
        }
    }

    // --- Reading ---

    @Override
    public Optional<Role> findRole(UUID id) {
        return loadRoles(" WHERE r.id = :value", id).stream().findFirst();
    }

    @Override
    public List<Role> getRolesForItemType(UUID itemTypeId) {
        return loadRoles(" WHERE r.item_type_id = :value", itemTypeId);
    }

    @Override
    public List<Role> getAllRoles() {
        return loadRoles("", null);
    }

    @Override
    public List<UUID> getRoleIdsOfRemovedItemTypes() {
        return jdbcClient.sql("SELECT r.id FROM authorization_role r JOIN schema_item i ON i.id = r.item_type_id WHERE i.removal_id IS NOT NULL")
                .query(UUID.class).list();
    }

    @Override
    public List<Assignment> getAssignments(UUID roleId) {
        return jdbcClient.sql("""
                SELECT role_id, principal_type, principal_id FROM authorization_role_assignment
                WHERE role_id = :roleId ORDER BY principal_type, principal_id
                """)
                .param(ROLE_ID, roleId)
                .query((rs, _) -> new Assignment(rs.getObject(COL_ROLE_ID, UUID.class), rs.getString("principal_type"),
                        rs.getObject("principal_id", UUID.class)))
                .list();
    }

    @Override
    public List<Assignment> getAllAssignments() {
        return jdbcClient.sql("SELECT role_id, principal_type, principal_id FROM authorization_role_assignment")
                .query((rs, _) -> new Assignment(rs.getObject(COL_ROLE_ID, UUID.class), rs.getString("principal_type"),
                        rs.getObject("principal_id", UUID.class)))
                .list();
    }

    private record Header(UUID id, UUID itemTypeId, String name, String description, Role.Kind kind, boolean canDelete) {}

    private record LinkRecord(UUID id, UUID roleId, UUID perspectiveId, boolean canAdd, boolean canEdit, boolean canRemove) {}

    private record PropertyRecord(UUID id, UUID roleId, UUID roleLinkId, UUID roleBinaryLinkId, boolean onAdd, UUID propertyId, UUID propertyGroupId,
                               String prefill) {}

    // One query per table, each restricted to the selected roles by the same condition on authorization_role.
    private List<Role> loadRoles(String where, UUID value) {
        String roles = "SELECT r.id FROM authorization_role r" + LIVE_TYPE + where;

        Map<UUID, Header> headers = new LinkedHashMap<>();
        query("SELECT r.id, r.item_type_id, r.name, r.description, r.kind, r.can_delete FROM authorization_role r" + LIVE_TYPE + where
                + " ORDER BY r.name", value, rs -> {
            UUID id = rs.getObject("id", UUID.class);
            headers.put(id, new Header(id, rs.getObject("item_type_id", UUID.class), rs.getString("name"),
                    rs.getString(PARAM_DESCRIPTION), Role.Kind.valueOf(rs.getString("kind")), rs.getBoolean("can_delete")));
        });
        if (headers.isEmpty()) return List.of();

        Map<UUID, Set<UUID>> categories = new HashMap<>();
        query("SELECT role_id, category_id FROM authorization_role_category WHERE role_id IN (" + roles + ")", value,
                rs -> add(categories, rs.getObject(COL_ROLE_ID, UUID.class), rs.getObject("category_id", UUID.class)));

        Map<UUID, Set<UUID>> transitions = new HashMap<>();
        query("SELECT role_id, transition_id FROM authorization_role_transition WHERE role_id IN (" + roles + ")", value,
                rs -> add(transitions, rs.getObject(COL_ROLE_ID, UUID.class), rs.getObject("transition_id", UUID.class)));

        Map<UUID, Set<UUID>> starts = new HashMap<>();
        query("SELECT role_id, state_machine_id FROM authorization_role_state_machine_start WHERE role_id IN (" + roles + ")", value,
                rs -> add(starts, rs.getObject(COL_ROLE_ID, UUID.class), rs.getObject("state_machine_id", UUID.class)));

        List<LinkRecord> links = new ArrayList<>();
        query("SELECT id, role_id, perspective_id, can_add, can_edit, can_remove FROM authorization_role_item_item_link WHERE role_id IN (" + roles
                + ") ORDER BY id", value, rs -> links.add(new LinkRecord(rs.getObject("id", UUID.class), rs.getObject(COL_ROLE_ID, UUID.class),
                rs.getObject("perspective_id", UUID.class), rs.getBoolean("can_add"), rs.getBoolean("can_edit"),
                rs.getBoolean("can_remove"))));
        String linkIds = "SELECT l.id FROM authorization_role_item_item_link l WHERE l.role_id IN (" + roles + ")";

        List<LinkRecord> binaryLinks = new ArrayList<>();
        query("SELECT id, role_id, perspective_id, can_add, can_edit, can_remove FROM authorization_role_item_binary_link WHERE role_id IN ("
                + roles + ") ORDER BY id", value, rs -> binaryLinks.add(new LinkRecord(rs.getObject("id", UUID.class),
                rs.getObject(COL_ROLE_ID, UUID.class), rs.getObject("perspective_id", UUID.class), rs.getBoolean("can_add"),
                rs.getBoolean("can_edit"), rs.getBoolean("can_remove"))));
        String binaryLinkIds = "SELECT b.id FROM authorization_role_item_binary_link b WHERE b.role_id IN (" + roles + ")";
        String ownedByTheseRoles = " p.role_id IN (" + roles + ") OR p.role_link_id IN (" + linkIds + ") OR p.role_binary_link_id IN ("
                + binaryLinkIds + ")";

        Map<UUID, Set<UUID>> farCategories = new HashMap<>();
        query("SELECT role_link_id, category_id FROM authorization_role_item_item_link_category WHERE role_link_id IN (" + linkIds + ")", value,
                rs -> add(farCategories, rs.getObject("role_link_id", UUID.class), rs.getObject("category_id", UUID.class)));

        List<PropertyRecord> properties = new ArrayList<>();
        query("SELECT p.id, p.role_id, p.role_link_id, p.role_binary_link_id, p.on_add, p.property_id, p.property_group_id,"
                + " p.prefill::text AS prefill FROM authorization_role_property p WHERE" + ownedByTheseRoles + " ORDER BY p.id", value,
                rs -> properties.add(new PropertyRecord(rs.getObject("id", UUID.class), rs.getObject(COL_ROLE_ID, UUID.class),
                        rs.getObject("role_link_id", UUID.class), rs.getObject("role_binary_link_id", UUID.class), rs.getBoolean("on_add"), rs.getObject("property_id", UUID.class),
                        rs.getObject("property_group_id", UUID.class), rs.getString("prefill"))));

        Map<UUID, Set<String>> allowedValues = new HashMap<>();
        query("SELECT v.role_property_id, v.value FROM authorization_role_allowed_value v JOIN authorization_role_property p"
                + " ON p.id = v.role_property_id WHERE" + ownedByTheseRoles, value,
                rs -> allowedValues.computeIfAbsent(rs.getObject("role_property_id", UUID.class), _ -> new HashSet<>())
                        .add(rs.getString(PARAM_VALUE)));

        Map<UUID, List<RoleProperty>> propertiesByRole = new HashMap<>();
        Map<UUID, List<RoleProperty>> propertiesByLink = new HashMap<>();
        Map<UUID, List<RoleProperty>> addPropertiesByLink = new HashMap<>();
        Map<UUID, List<RoleProperty>> propertiesByBinaryLink = new HashMap<>();
        Map<UUID, List<RoleProperty>> addPropertiesByBinaryLink = new HashMap<>();
        for (PropertyRecord row : properties) {
            RoleProperty roleProperty = new RoleProperty(row.propertyId(), row.propertyGroupId(),
                    allowedValues.getOrDefault(row.id(), Set.of()), row.prefill());
            if (row.roleId() != null) propertiesByRole.computeIfAbsent(row.roleId(), _ -> new ArrayList<>()).add(roleProperty);
            else if (row.roleLinkId() != null) (row.onAdd() ? addPropertiesByLink : propertiesByLink)
                    .computeIfAbsent(row.roleLinkId(), _ -> new ArrayList<>()).add(roleProperty);
            else (row.onAdd() ? addPropertiesByBinaryLink : propertiesByBinaryLink)
                    .computeIfAbsent(row.roleBinaryLinkId(), _ -> new ArrayList<>()).add(roleProperty);
        }

        Map<UUID, List<RoleBinaryLink>> binaryLinksByRole = new HashMap<>();
        for (LinkRecord row : binaryLinks) {
            binaryLinksByRole.computeIfAbsent(row.roleId(), _ -> new ArrayList<>()).add(new RoleBinaryLink(row.perspectiveId(), row.canAdd(),
                    row.canEdit(), row.canRemove(), propertiesByBinaryLink.getOrDefault(row.id(), List.of()),
                    addPropertiesByBinaryLink.getOrDefault(row.id(), List.of())));
        }

        Map<UUID, List<RoleLink>> linksByRole = new HashMap<>();
        for (LinkRecord row : links) {
            linksByRole.computeIfAbsent(row.roleId(), _ -> new ArrayList<>()).add(new RoleLink(row.perspectiveId(), row.canAdd(),
                    row.canEdit(), row.canRemove(), farCategories.getOrDefault(row.id(), Set.of()),
                    propertiesByLink.getOrDefault(row.id(), List.of()), addPropertiesByLink.getOrDefault(row.id(), List.of())));
        }

        List<Role> result = new ArrayList<>(headers.size());
        for (Header h : headers.values()) {
            result.add(new Role(h.id(), h.itemTypeId(), h.name(), h.description(), h.kind(), h.canDelete(),
                    categories.getOrDefault(h.id(), Set.of()), propertiesByRole.getOrDefault(h.id(), List.of()),
                    linksByRole.getOrDefault(h.id(), List.of()), binaryLinksByRole.getOrDefault(h.id(), List.of()),
                    transitions.getOrDefault(h.id(), Set.of()),
                    starts.getOrDefault(h.id(), Set.of())));
        }
        return result;
    }

    private void query(String sql, UUID value, RowCallbackHandler handler) {
        JdbcClient.StatementSpec spec = jdbcClient.sql(sql);
        if (sql.contains(":value")) spec = spec.param(PARAM_VALUE, value);
        spec.query(handler);
    }

    private static <K, V> void add(Map<K, Set<V>> map, K key, V value) {
        map.computeIfAbsent(key, _ -> new HashSet<>()).add(value);
    }
}
