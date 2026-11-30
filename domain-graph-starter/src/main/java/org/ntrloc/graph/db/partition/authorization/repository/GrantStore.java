package org.ntrloc.graph.db.partition.authorization.repository;

import com.hazelcast.topic.ITopic;
import org.ntrloc.graph.cluster.ClusterService;
import org.ntrloc.graph.db.partition.changelog.ChangeLog;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

// The Grant Store: item-type grants, and category grants with their child tables (docs/ntrloc-drafts-plan.md
// step 1.1). Reads through GrantStoreReader, writes through GrantStoreWriter.
@Component
public class GrantStore implements GrantStoreReader, GrantStoreWriter {

    private static final String COL_ITEM_TYPE_ID = "item_type_id";
    private static final String COL_PERMISSION = "permission";
    private static final String COL_CATEGORY_ID = "category_id";
    private static final String COL_PRINCIPAL_TYPE = "principal_type";
    private static final String COL_PRINCIPAL_ID = "principal_id";
    private static final String COL_PROPERTY_ID = "property_id";
    private static final String COL_PERSPECTIVE_ID = "perspective_id";
    private static final String COL_CAN_READ = "can_read";
    private static final String COL_CAN_WRITE = "can_write";
    private static final String PARAM_ITEM_TYPE_ID = "itemTypeId";
    private static final String PARAM_PRINCIPAL_TYPE = "principalType";
    private static final String PARAM_PRINCIPAL_ID = "principalId";
    private static final String PARAM_PERMISSION = "permission";
    private static final String PARAM_CATEGORY_ID = "categoryId";
    private static final String PARAM_CATEGORY_GRANT_ID = "categoryGrantId";
    private static final String PARAM_PROPERTY_ID = "propertyId";
    private static final String PARAM_PERSPECTIVE_ID = "perspectiveId";
    private static final String PARAM_CAN_READ = "canRead";
    private static final String PARAM_CAN_WRITE = "canWrite";

    private static final String GRANTS_CHANGED_TOPIC = "authorizationChanged";

    private final JdbcClient jdbcClient;
    private final ClusterService clusterService;
    private final ChangeLog changeLog;
    private final ITopic<String> grantsChangedTopic;
    // AtomicReference: a rebuild can run on the Hazelcast listener thread (another node's change) as
    // well as on the writing thread -- same as SchemaService's cachedAdminSchema.
    private final AtomicReference<GrantsView> grants = new AtomicReference<>();

    // Grant lookups are answered from an in-memory GrantsView of every grant definition, rebuilt after
    // each grant write (so a write then read is always consistent) and on every other node through the
    // cluster topic -- the same pattern as SchemaService. Callers can't tell; that's the point.
    public GrantStore(JdbcClient jdbcClient, ClusterService clusterService, ChangeLog changeLog) {
        this.jdbcClient = jdbcClient;
        this.clusterService = clusterService;
        this.changeLog = changeLog;
        rebuildGrants();
        this.grantsChangedTopic = clusterService.getTopic(GRANTS_CHANGED_TOPIC);
        grantsChangedTopic.addMessageListener(message -> {
            if (!message.getPublishingMember().equals(clusterService.getLocalMember())) {
                rebuildGrants();
            }
        });
    }

    private void rebuildGrants() {
        grants.set(new GrantsView(grantRows(null)));
    }

    // After every grant write: rebuild this node's view, then tell the other nodes. Inside a transaction
    // that waits for the commit (once per transaction), so neither sees uncommitted or rolled-back rows.
    private void grantsChanged() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            publishGrantsChanged();
            return;
        }
        if (TransactionSynchronizationManager.hasResource(this)) {
            return;
        }
        TransactionSynchronizationManager.bindResource(this, Boolean.TRUE);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                TransactionSynchronizationManager.unbindResource(GrantStore.this);
                if (status == STATUS_COMMITTED) {
                    publishGrantsChanged();
                }
            }
        });
    }

    private void publishGrantsChanged() {
        rebuildGrants();
        grantsChangedTopic.publish(UUID.randomUUID().toString());
    }

    // --- Grant lookups (from the snapshot) ---

    @Override
    public boolean hasItemTypeGrant(UUID userId, Set<UUID> groupIds, UUID itemTypeId, String permission) {
        return grants.get().grantedItemTypeIds(userId, groupIds, permission).contains(itemTypeId);
    }

    @Override
    public Set<UUID> getGrantedItemTypeIds(UUID userId, Set<UUID> groupIds, String permission) {
        return grants.get().grantedItemTypeIds(userId, groupIds, permission);
    }

    @Override
    public Set<UUID> getGrantedItemReadCategoryIds(UUID userId, Set<UUID> groupIds) {
        return grants.get().itemReadCategoryIds(userId, groupIds);
    }

    @Override
    public Set<UUID> getGrantedItemDeleteCategoryIds(UUID userId, Set<UUID> groupIds) {
        return grants.get().itemDeleteCategoryIds(userId, groupIds);
    }

    @Override
    public Map<UUID, Set<UUID>> getPropertyReadGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return grants.get().propertyReadGrantsByCategory(userId, groupIds);
    }

    @Override
    public Map<UUID, Set<UUID>> getPropertyWriteGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return grants.get().propertyWriteGrantsByCategory(userId, groupIds);
    }

    @Override
    public Map<UUID, Set<UUID>> getLinkPropertyReadGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return grants.get().linkPropertyReadGrantsByCategory(userId, groupIds);
    }

    @Override
    public Map<UUID, Set<UUID>> getLinkPropertyWriteGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return grants.get().linkPropertyWriteGrantsByCategory(userId, groupIds);
    }

    @Override
    public Map<UUID, Set<UUID>> getLinkPerspectiveCreateGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return grants.get().linkPerspectiveCreateGrantsByCategory(userId, groupIds);
    }

    @Override
    public Map<UUID, Set<UUID>> getLinkPerspectiveReadGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return grants.get().linkPerspectiveReadGrantsByCategory(userId, groupIds);
    }

    @Override
    public Map<UUID, Set<UUID>> getLinkPerspectiveDeleteGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return grants.get().linkPerspectiveDeleteGrantsByCategory(userId, groupIds);
    }

    @Override
    public Map<UUID, Set<UUID>> getTransitionExecuteGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return grants.get().transitionExecuteGrantsByCategory(userId, groupIds);
    }

    @Override
    public Map<UUID, Set<UUID>> getStateMachineStartGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return grants.get().stateMachineStartGrantsByCategory(userId, groupIds);
    }

    // --- Direct item-type grant writes (each rebuilds the grant snapshot) ---

    @Override
    public void grantItemType(UUID itemTypeId, String principalType, UUID principalId, String permission) {
        logged(principalType, principalId, () -> {
            jdbcClient.sql("""
                    INSERT INTO authorization_item_type_grant (item_type_id, principal_type, principal_id, permission)
                    VALUES (:itemTypeId, :principalType, :principalId, :permission)
                    """)
                    .param(PARAM_ITEM_TYPE_ID, itemTypeId).param(PARAM_PRINCIPAL_TYPE, principalType)
                    .param(PARAM_PRINCIPAL_ID, principalId).param(PARAM_PERMISSION, permission)
                    .update();
            grantsChanged();
        });
    }

    @Override
    public void grantItemTypeIfAbsent(UUID itemTypeId, String principalType, UUID principalId, String permission) {
        logged(principalType, principalId, () -> {
            jdbcClient.sql("""
                    INSERT INTO authorization_item_type_grant (id, item_type_id, principal_type, principal_id, permission)
                    VALUES (gen_random_uuid(), :itemTypeId, :principalType, :principalId, :permission)
                    ON CONFLICT DO NOTHING
                    """)
                    .param(PARAM_ITEM_TYPE_ID, itemTypeId).param(PARAM_PRINCIPAL_TYPE, principalType)
                    .param(PARAM_PRINCIPAL_ID, principalId).param(PARAM_PERMISSION, permission)
                    .update();
            grantsChanged();
        });
    }

    @Override
    public Optional<UUID> findItemTypeGrant(UUID itemTypeId, String principalType, UUID principalId, String permission) {
        return jdbcClient.sql("""
                SELECT id FROM authorization_item_type_grant
                WHERE item_type_id = :itemTypeId AND principal_type = :principalType
                  AND principal_id = :principalId AND permission = :permission
                """)
                .param(PARAM_ITEM_TYPE_ID, itemTypeId).param(PARAM_PRINCIPAL_TYPE, principalType)
                .param(PARAM_PRINCIPAL_ID, principalId).param(PARAM_PERMISSION, permission)
                .query((rs, _) -> rs.getObject("id", UUID.class))
                .optional();
    }

    @Override
    public void deleteItemTypeGrant(UUID grantId) {
        loggedForItemTypeGrant(grantId, () -> {
            jdbcClient.sql("DELETE FROM authorization_item_type_grant WHERE id = :id")
                    .param("id", grantId).update();
            grantsChanged();
        });
    }

    @Override
    public Set<Permission> getPermissions(String principalType, UUID principalId) {
        return grants.get().permissionsOf(principalType, principalId);
    }

    @Override
    public GrantsView getGrantsView() {
        return grants.get();
    }

    // One permission is one op on one row; the row's other ops are read first and kept.
    @Override
    public void setPermission(String principalType, UUID principalId, Permission permission, boolean value) {
        logged(principalType, principalId, () -> {
            if (Permission.ITEM_TYPE.equals(permission.kind())) {
                setItemTypePermission(principalType, principalId, permission, value);
                return;
            }
            UUID categoryId = permission.categoryId();
            UUID targetId = permission.targetId();
            String op = permission.op();
            switch (permission.area()) {
                case Permission.AREA_ITEM -> {
                    var current = getItemPermissionsForCategory(categoryId, principalType, principalId);
                    setItemPermissions(ensureCategoryGrant(categoryId, principalType, principalId),
                            opOr(op, "read", value, current.canRead()), opOr(op, "delete", value, current.canDelete()));
                }
                case Permission.AREA_PROPERTY -> {
                    var current = propertyAccess(getPropertyGrantsForCategory(categoryId, principalType, principalId), targetId);
                    grantPropertyAccess(ensureCategoryGrant(categoryId, principalType, principalId), targetId,
                            opOr(op, "read", value, current.canRead()), opOr(op, "write", value, current.canWrite()));
                }
                case Permission.AREA_LINK_PROPERTY -> {
                    var current = propertyAccess(getLinkPropertyGrantsForCategory(categoryId, principalType, principalId), targetId);
                    grantLinkPropertyAccess(ensureCategoryGrant(categoryId, principalType, principalId), targetId,
                            opOr(op, "read", value, current.canRead()), opOr(op, "write", value, current.canWrite()));
                }
                case Permission.AREA_PERSPECTIVE -> setPerspectivePermission(principalType, principalId, categoryId, targetId, op, value);
                case Permission.AREA_TRANSITION -> {
                    if (value) grantTransitionExecute(ensureCategoryGrant(categoryId, principalType, principalId), targetId);
                    else findCategoryGrant(categoryId, principalType, principalId).ifPresent(id -> revokeTransitionExecute(id, targetId));
                }
                case Permission.AREA_START -> {
                    if (value) grantStateMachineStart(ensureCategoryGrant(categoryId, principalType, principalId), targetId);
                    else findCategoryGrant(categoryId, principalType, principalId).ifPresent(id -> revokeStateMachineStart(id, targetId));
                }
                default -> throw new IllegalArgumentException("unknown area " + permission.area());
            }
        });
    }

    private void setItemTypePermission(String principalType, UUID principalId, Permission permission, boolean value) {
        String grant = "item-type:" + permission.op();
        if (value) {
            grantItemTypeIfAbsent(permission.itemTypeId(), principalType, principalId, grant);
        } else {
            findItemTypeGrant(permission.itemTypeId(), principalType, principalId, grant).ifPresent(this::deleteItemTypeGrant);
        }
    }

    private void setPerspectivePermission(String principalType, UUID principalId, UUID categoryId, UUID perspectiveId, String op, boolean value) {
        var current = getLinkPerspectiveGrantsForCategory(categoryId, principalType, principalId).stream()
                .filter(r -> r.perspectiveId().equals(perspectiveId)).findFirst()
                .orElse(new LinkPerspectiveAccessRow(perspectiveId, false, false, false));
        grantLinkPerspectiveAccess(ensureCategoryGrant(categoryId, principalType, principalId), perspectiveId,
                opOr(op, "create", value, current.canCreate()), opOr(op, "read", value, current.canRead()),
                opOr(op, "delete", value, current.canDelete()));
    }

    // The new value for the op being set; the row's current value for each of its other ops.
    private static boolean opOr(String op, String rowOp, boolean value, boolean current) {
        return rowOp.equals(op) ? value : current;
    }

    private static PropertyAccessRow propertyAccess(List<PropertyAccessRow> rows, UUID propertyId) {
        return rows.stream().filter(r -> r.propertyId().equals(propertyId)).findFirst()
                .orElse(new PropertyAccessRow(propertyId, false, false));
    }

    // --- Admin permission reads (low-traffic admin-panel listings; not cached) ---

    @Override
    public List<GrantRow> getItemTypeGrantsForPrincipal(String principalType, UUID principalId) {
        return jdbcClient.sql("""
                SELECT g.id AS grant_id, g.item_type_id, si.name AS item_type_name, g.permission
                FROM authorization_item_type_grant g
                JOIN schema_item si ON si.id = g.item_type_id
                WHERE g.principal_type = :principalType AND g.principal_id = :principalId
                ORDER BY si.name, g.permission
                """)
                .param(PARAM_PRINCIPAL_TYPE, principalType)
                .param(PARAM_PRINCIPAL_ID, principalId)
                .query((rs, _) -> new GrantRow(
                        rs.getObject("grant_id", UUID.class),
                        rs.getObject(COL_ITEM_TYPE_ID, UUID.class),
                        rs.getString("item_type_name"),
                        rs.getString(COL_PERMISSION)))
                .list();
    }

    @Override
    public List<GrantRow> getItemTypeGrantsForUserGroups(Set<UUID> groupIds) {
        if (groupIds.isEmpty()) {
            return List.of();
        }
        return jdbcClient.sql("""
                SELECT g.id AS grant_id, g.item_type_id, si.name AS item_type_name, g.permission
                FROM authorization_item_type_grant g
                JOIN schema_item si ON si.id = g.item_type_id
                WHERE g.principal_type = 'USER_GROUP' AND g.principal_id IN (:groupIds)
                ORDER BY si.name, g.permission
                """)
                .param("groupIds", groupIds)
                .query((rs, _) -> new GrantRow(
                        rs.getObject("grant_id", UUID.class),
                        rs.getObject(COL_ITEM_TYPE_ID, UUID.class),
                        rs.getString("item_type_name"),
                        rs.getString(COL_PERMISSION)))
                .list();
    }


    // --- Grants compiled from roles (docs/ntrloc-roles-plan.md A.3) ---
    // A role's grants are replaced whole: its rows go (children by cascade) and the compiled ones go in.
    // They aren't logged one by one -- the role change that caused them is (RoleService).

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void replaceRoleGrants(UUID roleId, List<CompiledGrant> compiled) {
        jdbcClient.sql("DELETE FROM category_grant WHERE role_id = :roleId").param("roleId", roleId).update();
        for (CompiledGrant grant : compiled) {
            UUID grantId = jdbcClient.sql("""
                    INSERT INTO category_grant (role_id, category_id, principal_type, principal_id, item_can_read, item_can_delete)
                    VALUES (:roleId, :categoryId, :principalType, :principalId, :itemRead, :itemDelete) RETURNING id
                    """)
                    .param("roleId", roleId).param(PARAM_CATEGORY_ID, grant.categoryId())
                    .param(PARAM_PRINCIPAL_TYPE, grant.principalType()).param(PARAM_PRINCIPAL_ID, grant.principalId())
                    .param("itemRead", grant.itemRead()).param("itemDelete", grant.itemDelete())
                    .query(UUID.class).single();
            grant.properties().forEach((propertyId, access) -> jdbcClient.sql("""
                    INSERT INTO category_grant_property (category_grant_id, property_id, can_read, can_write)
                    VALUES (:grantId, :propertyId, :canRead, :canWrite)""")
                    .param("grantId", grantId).param(PARAM_PROPERTY_ID, propertyId)
                    .param(PARAM_CAN_READ, access.read()).param(PARAM_CAN_WRITE, access.write()).update());
            grant.linkProperties().forEach((propertyId, access) -> jdbcClient.sql("""
                    INSERT INTO category_grant_link_property (category_grant_id, property_id, can_read, can_write)
                    VALUES (:grantId, :propertyId, :canRead, :canWrite)""")
                    .param("grantId", grantId).param(PARAM_PROPERTY_ID, propertyId)
                    .param(PARAM_CAN_READ, access.read()).param(PARAM_CAN_WRITE, access.write()).update());
            grant.linkLists().forEach((perspectiveId, access) -> jdbcClient.sql("""
                    INSERT INTO category_grant_link_perspective (category_grant_id, perspective_id, can_create, can_read, can_delete)
                    VALUES (:grantId, :perspectiveId, :canCreate, :canRead, :canDelete)""")
                    .param("grantId", grantId).param(PARAM_PERSPECTIVE_ID, perspectiveId)
                    .param("canCreate", access.create()).param(PARAM_CAN_READ, access.read()).param("canDelete", access.delete()).update());
            for (UUID transitionId : grant.transitionIds()) {
                jdbcClient.sql("INSERT INTO category_grant_transition (category_grant_id, transition_id) VALUES (:grantId, :id)")
                        .param("grantId", grantId).param("id", transitionId).update();
            }
            for (UUID stateMachineId : grant.stateMachineStartIds()) {
                jdbcClient.sql("INSERT INTO category_grant_state_machine_start (category_grant_id, state_machine_id) VALUES (:grantId, :id)")
                        .param("grantId", grantId).param("id", stateMachineId).update();
            }
        }
        grantsChanged();
    }

    // --- Category grant writes (each rebuilds the grant snapshot) ---
    // One category_grant row per (category, principal) pair -- item_can_read/item_can_delete live
    // directly on it (strictly 1:1: the only "item" a grant's item-level verbs ever reference is
    // whatever item carries the category). Everything else (properties, link perspectives, link
    // properties, transitions) is genuinely one-to-many per grant and gets its own child table.

    @Override
    public UUID ensureCategoryGrant(UUID categoryId, String principalType, UUID principalId) {
        UUID existing = jdbcClient.sql("""
                SELECT id FROM category_grant WHERE category_id = :categoryId AND principal_type = :principalType AND principal_id = :principalId AND role_id IS NULL
                """)
                .param(PARAM_CATEGORY_ID, categoryId).param(PARAM_PRINCIPAL_TYPE, principalType).param(PARAM_PRINCIPAL_ID, principalId)
                .query(UUID.class).optional().orElse(null);
        if (existing != null) return existing;
        return jdbcClient.sql("""
                INSERT INTO category_grant (category_id, principal_type, principal_id) VALUES (:categoryId, :principalType, :principalId)
                RETURNING id
                """)
                .param(PARAM_CATEGORY_ID, categoryId).param(PARAM_PRINCIPAL_TYPE, principalType).param(PARAM_PRINCIPAL_ID, principalId)
                .query(UUID.class).single();
    }

    @Override
    public void setItemPermissions(UUID categoryGrantId, boolean canRead, boolean canDelete) {
        loggedForCategoryGrant(categoryGrantId, () -> {
            jdbcClient.sql("UPDATE category_grant SET item_can_read = :canRead, item_can_delete = :canDelete WHERE id = :categoryGrantId")
                    .param(PARAM_CAN_READ, canRead).param("canDelete", canDelete).param(PARAM_CATEGORY_GRANT_ID, categoryGrantId)
                    .update();
            grantsChanged();
        });
    }

    @Override
    public void grantPropertyAccess(UUID categoryGrantId, UUID propertyId, boolean canRead, boolean canWrite) {
        loggedForCategoryGrant(categoryGrantId, () -> {
            jdbcClient.sql("""
                    INSERT INTO category_grant_property (category_grant_id, property_id, can_read, can_write)
                    VALUES (:categoryGrantId, :propertyId, :canRead, :canWrite)
                    ON CONFLICT (category_grant_id, property_id) DO UPDATE
                        SET can_read = EXCLUDED.can_read, can_write = EXCLUDED.can_write
                    """)
                    .param(PARAM_CATEGORY_GRANT_ID, categoryGrantId).param(PARAM_PROPERTY_ID, propertyId)
                    .param(PARAM_CAN_READ, canRead).param(PARAM_CAN_WRITE, canWrite)
                    .update();
            grantsChanged();
        });
    }

    @Override
    public void grantLinkPropertyAccess(UUID categoryGrantId, UUID propertyId, boolean canRead, boolean canWrite) {
        loggedForCategoryGrant(categoryGrantId, () -> {
            jdbcClient.sql("""
                    INSERT INTO category_grant_link_property (category_grant_id, property_id, can_read, can_write)
                    VALUES (:categoryGrantId, :propertyId, :canRead, :canWrite)
                    ON CONFLICT (category_grant_id, property_id) DO UPDATE
                        SET can_read = EXCLUDED.can_read, can_write = EXCLUDED.can_write
                    """)
                    .param(PARAM_CATEGORY_GRANT_ID, categoryGrantId).param(PARAM_PROPERTY_ID, propertyId)
                    .param(PARAM_CAN_READ, canRead).param(PARAM_CAN_WRITE, canWrite)
                    .update();
            grantsChanged();
        });
    }

    // create/read/delete of links reachable through this perspective -- link:read/create/delete are
    // anchored to the *source* item's own category via a named perspective, never to a category on the
    // link itself (link categories don't exist -- see docs/ntrloc-marker-admin-ui-design-notes.md).
    @Override
    public void grantLinkPerspectiveAccess(UUID categoryGrantId, UUID perspectiveId, boolean canCreate, boolean canRead, boolean canDelete) {
        loggedForCategoryGrant(categoryGrantId, () -> {
            jdbcClient.sql("""
                    INSERT INTO category_grant_link_perspective (category_grant_id, perspective_id, can_create, can_read, can_delete)
                    VALUES (:categoryGrantId, :perspectiveId, :canCreate, :canRead, :canDelete)
                    ON CONFLICT (category_grant_id, perspective_id) DO UPDATE
                        SET can_create = EXCLUDED.can_create, can_read = EXCLUDED.can_read, can_delete = EXCLUDED.can_delete
                    """)
                    .param(PARAM_CATEGORY_GRANT_ID, categoryGrantId).param(PARAM_PERSPECTIVE_ID, perspectiveId)
                    .param("canCreate", canCreate).param(PARAM_CAN_READ, canRead).param("canDelete", canDelete)
                    .update();
            grantsChanged();
        });
    }

    // Plain existence grant -- execute is a single boolean-shaped verb (see schema comment).
    @Override
    public void grantTransitionExecute(UUID categoryGrantId, UUID transitionId) {
        loggedForCategoryGrant(categoryGrantId, () -> {
            jdbcClient.sql("""
                    INSERT INTO category_grant_transition (category_grant_id, transition_id) VALUES (:categoryGrantId, :transitionId)
                    ON CONFLICT DO NOTHING
                    """)
                    .param(PARAM_CATEGORY_GRANT_ID, categoryGrantId).param("transitionId", transitionId)
                    .update();
            grantsChanged();
        });
    }

    @Override
    public void revokeTransitionExecute(UUID categoryGrantId, UUID transitionId) {
        loggedForCategoryGrant(categoryGrantId, () -> {
            jdbcClient.sql("DELETE FROM category_grant_transition WHERE category_grant_id = :categoryGrantId AND transition_id = :transitionId")
                    .param(PARAM_CATEGORY_GRANT_ID, categoryGrantId).param("transitionId", transitionId)
                    .update();
            grantsChanged();
        });
    }

    // Plain existence grant -- "start" is a single boolean-shaped verb, like transition:execute.
    @Override
    public void grantStateMachineStart(UUID categoryGrantId, UUID stateMachineId) {
        loggedForCategoryGrant(categoryGrantId, () -> {
            jdbcClient.sql("""
                    INSERT INTO category_grant_state_machine_start (category_grant_id, state_machine_id) VALUES (:categoryGrantId, :stateMachineId)
                    ON CONFLICT DO NOTHING
                    """)
                    .param(PARAM_CATEGORY_GRANT_ID, categoryGrantId).param("stateMachineId", stateMachineId)
                    .update();
            grantsChanged();
        });
    }

    @Override
    public void revokeStateMachineStart(UUID categoryGrantId, UUID stateMachineId) {
        loggedForCategoryGrant(categoryGrantId, () -> {
            jdbcClient.sql("DELETE FROM category_grant_state_machine_start WHERE category_grant_id = :categoryGrantId AND state_machine_id = :stateMachineId")
                    .param(PARAM_CATEGORY_GRANT_ID, categoryGrantId).param("stateMachineId", stateMachineId)
                    .update();
            grantsChanged();
        });
    }

    // Before a category is deleted (CategoryStore): its grants go first, here, so the grants view is
    // rebuilt -- rather than leaving them to the database cascade, which this store wouldn't see.
    @Override
    public void deleteGrantsForCategory(UUID categoryId) {
        jdbcClient.sql("DELETE FROM category_grant WHERE category_id = :categoryId").param(PARAM_CATEGORY_ID, categoryId).update();
        grantsChanged();
    }

    // Each node calls this itself on a schema change (SchemaService), so there's nothing to publish.
    @Override
    public void reloadAfterCascade() {
        rebuildGrants();
    }

    // Grant tables refer to principals by a bare UUID, so nothing cascades when a user or group goes.
    @Override
    public void deleteGrantsForPrincipals(String principalType, Collection<UUID> principalIds) {
        if (principalIds.isEmpty()) return;
        for (String table : List.of("authorization_item_type_grant", "category_grant")) {
            jdbcClient.sql("DELETE FROM " + table + " WHERE principal_type = :principalType AND principal_id IN (:principalIds)")
                    .param("principalType", principalType).param("principalIds", principalIds).update();
        }
        grantsChanged();
    }

    @Override
    public void deleteCategoryGrant(UUID categoryGrantId) {
        loggedForCategoryGrant(categoryGrantId, () -> {
            jdbcClient.sql("DELETE FROM category_grant WHERE id = :id")
                    .param("id", categoryGrantId).update();
            grantsChanged();
        });
    }

    // Admin-panel read for the category grant's item-level Read/Delete pair (see ItemLevelAccessRow).
    // Not cache-backed -- low-traffic admin UI, same rationale as getPropertyGrantsForCategory below.
    @Override
    public ItemLevelAccessRow getItemPermissionsForCategory(UUID categoryId, String principalType, UUID principalId) {
        return jdbcClient.sql("""
                SELECT item_can_read, item_can_delete FROM category_grant
                WHERE category_id = :categoryId AND principal_type = :principalType AND principal_id = :principalId AND role_id IS NULL
                """)
                .param(PARAM_CATEGORY_ID, categoryId).param(PARAM_PRINCIPAL_TYPE, principalType).param(PARAM_PRINCIPAL_ID, principalId)
                .query((rs, _) -> new ItemLevelAccessRow(rs.getBoolean("item_can_read"), rs.getBoolean("item_can_delete")))
                .optional()
                .orElse(new ItemLevelAccessRow(false, false));
    }

    @Override
    public Optional<UUID> findCategoryGrant(UUID categoryId, String principalType, UUID principalId) {
        return jdbcClient.sql("""
                SELECT id FROM category_grant WHERE category_id = :categoryId AND principal_type = :principalType AND principal_id = :principalId AND role_id IS NULL
                """)
                .param(PARAM_CATEGORY_ID, categoryId).param(PARAM_PRINCIPAL_TYPE, principalType).param(PARAM_PRINCIPAL_ID, principalId)
                .query(UUID.class).optional();
    }

    // Admin-panel read (low-traffic; a live query, unlike the snapshot-backed grant lookups) -- hydrates the property-grant checkbox grid for one (category,
    // principal) pair. A property absent from the result has no grant row at all, equivalent to
    // read/write both false.
    @Override
    public List<PropertyAccessRow> getPropertyGrantsForCategory(UUID categoryId, String principalType, UUID principalId) {
        return jdbcClient.sql("""
                SELECT mgp.property_id, mgp.can_read, mgp.can_write
                FROM category_grant_property mgp
                JOIN category_grant mg ON mg.id = mgp.category_grant_id
                WHERE mg.category_id = :categoryId AND mg.principal_type = :principalType AND mg.principal_id = :principalId AND mg.role_id IS NULL
                """)
                .param(PARAM_CATEGORY_ID, categoryId).param(PARAM_PRINCIPAL_TYPE, principalType).param(PARAM_PRINCIPAL_ID, principalId)
                .query((rs, _) -> new PropertyAccessRow(
                        rs.getObject(COL_PROPERTY_ID, UUID.class), rs.getBoolean(COL_CAN_READ), rs.getBoolean(COL_CAN_WRITE)))
                .list();
    }

    // Same shape as getPropertyGrantsForCategory, over category_grant_link_property instead -- a link
    // type's own properties are granted exactly like an item type's, just via a different child table.
    @Override
    public List<PropertyAccessRow> getLinkPropertyGrantsForCategory(UUID categoryId, String principalType, UUID principalId) {
        return jdbcClient.sql("""
                SELECT mgp.property_id, mgp.can_read, mgp.can_write
                FROM category_grant_link_property mgp
                JOIN category_grant mg ON mg.id = mgp.category_grant_id
                WHERE mg.category_id = :categoryId AND mg.principal_type = :principalType AND mg.principal_id = :principalId AND mg.role_id IS NULL
                """)
                .param(PARAM_CATEGORY_ID, categoryId).param(PARAM_PRINCIPAL_TYPE, principalType).param(PARAM_PRINCIPAL_ID, principalId)
                .query((rs, _) -> new PropertyAccessRow(
                        rs.getObject(COL_PROPERTY_ID, UUID.class), rs.getBoolean(COL_CAN_READ), rs.getBoolean(COL_CAN_WRITE)))
                .list();
    }

    @Override
    public List<LinkPerspectiveAccessRow> getLinkPerspectiveGrantsForCategory(UUID categoryId, String principalType, UUID principalId) {
        return jdbcClient.sql("""
                SELECT mglp.perspective_id, mglp.can_create, mglp.can_read, mglp.can_delete
                FROM category_grant_link_perspective mglp
                JOIN category_grant mg ON mg.id = mglp.category_grant_id
                WHERE mg.category_id = :categoryId AND mg.principal_type = :principalType AND mg.principal_id = :principalId AND mg.role_id IS NULL
                """)
                .param(PARAM_CATEGORY_ID, categoryId).param(PARAM_PRINCIPAL_TYPE, principalType).param(PARAM_PRINCIPAL_ID, principalId)
                .query((rs, _) -> new LinkPerspectiveAccessRow(
                        rs.getObject(COL_PERSPECTIVE_ID, UUID.class), rs.getBoolean("can_create"),
                        rs.getBoolean(COL_CAN_READ), rs.getBoolean("can_delete")))
                .list();
    }

    // Existence-only grant -- a transition either has an execute grant row or it doesn't, no
    // read/write shape (see grantTransitionExecute's own comment).
    @Override
    public Set<UUID> getTransitionGrantsForCategory(UUID categoryId, String principalType, UUID principalId) {
        return Set.copyOf(jdbcClient.sql("""
                SELECT mgt.transition_id
                FROM category_grant_transition mgt
                JOIN category_grant mg ON mg.id = mgt.category_grant_id
                WHERE mg.category_id = :categoryId AND mg.principal_type = :principalType AND mg.principal_id = :principalId AND mg.role_id IS NULL
                """)
                .param(PARAM_CATEGORY_ID, categoryId).param(PARAM_PRINCIPAL_TYPE, principalType).param(PARAM_PRINCIPAL_ID, principalId)
                .query((rs, _) -> rs.getObject("transition_id", UUID.class))
                .list());
    }

    // Existence-only, same shape as getTransitionGrantsForCategory -- the granted state-machine ids.
    @Override
    public Set<UUID> getStateMachineStartGrantsForCategory(UUID categoryId, String principalType, UUID principalId) {
        return Set.copyOf(jdbcClient.sql("""
                SELECT mgs.state_machine_id
                FROM category_grant_state_machine_start mgs
                JOIN category_grant mg ON mg.id = mgs.category_grant_id
                WHERE mg.category_id = :categoryId AND mg.principal_type = :principalType AND mg.principal_id = :principalId AND mg.role_id IS NULL
                """)
                .param(PARAM_CATEGORY_ID, categoryId).param(PARAM_PRINCIPAL_TYPE, principalType).param(PARAM_PRINCIPAL_ID, principalId)
                .query((rs, _) -> rs.getObject("state_machine_id", UUID.class))
                .list());
    }

    // --- The changelog (docs/ntrloc-system-model-notes.md §13.6): one entry per permission a write changes,
    // found by reading the principal's permissions from the tables before and after. Only the outermost
    // write logs: setPermission's nested writes would otherwise log the same change twice. Deletions of a
    // whole principal or category are logged by whoever deletes it (UserService, AccessService), as one entry. ---

    private final ThreadLocal<Boolean> logging = new ThreadLocal<>();

    private void logged(String principalType, UUID principalId, Runnable write) {
        if (logging.get() != null) {
            write.run();
            return;
        }
        logging.set(Boolean.TRUE);
        try {
            var principal = new Principal(principalType, principalId);
            Set<Permission> before = permissionsInTables(principal);
            write.run();
            Set<Permission> after = permissionsInTables(principal);
            after.stream().filter(p -> !before.contains(p)).forEach(p -> logGrant("grant.granted", principal, p));
            before.stream().filter(p -> !after.contains(p)).forEach(p -> logGrant("grant.revoked", principal, p));
        } finally {
            logging.remove();
        }
    }

    private void loggedForCategoryGrant(UUID categoryGrantId, Runnable write) {
        principalOf("SELECT principal_type, principal_id FROM category_grant WHERE id = :id", categoryGrantId)
                .ifPresentOrElse(p -> logged(p.type(), p.id(), write), write);
    }

    private void loggedForItemTypeGrant(UUID grantId, Runnable write) {
        principalOf("SELECT principal_type, principal_id FROM authorization_item_type_grant WHERE id = :id", grantId)
                .ifPresentOrElse(p -> logged(p.type(), p.id(), write), write);
    }

    private Optional<Principal> principalOf(String sql, UUID id) {
        return jdbcClient.sql(sql).param("id", id)
                .query((rs, _) -> new Principal(rs.getString(COL_PRINCIPAL_TYPE), rs.getObject(COL_PRINCIPAL_ID, UUID.class)))
                .optional();
    }

    private Set<Permission> permissionsInTables(Principal principal) {
        return new GrantsView(grantRows(principal)).permissionsOf(principal.type(), principal.id());
    }

    private void logGrant(String kind, Principal principal, Permission p) {
        Map<String, Object> grant = new java.util.LinkedHashMap<>();
        grant.put("principalType", principal.type());
        grant.put("principalId", principal.id());
        grant.put("permission", p);
        changeLog.append(kind, "grant:" + principal.type() + ":" + principal.id() + ":" + permissionKey(p),
                java.util.Arrays.asList(principal.id(), p.itemTypeId(), p.categoryId(), p.targetId()),
                kind.equals("grant.revoked") ? grant : null, kind.equals("grant.granted") ? grant : null);
    }

    // The same key the admin UI uses (grantModel.permissionKey).
    private static String permissionKey(Permission p) {
        return java.util.stream.Stream.of(p.kind(), p.itemTypeId(), p.categoryId(), p.area(), p.targetId(), p.op())
                .map(v -> v == null ? "" : v.toString()).collect(java.util.stream.Collectors.joining("|"));
    }

    // --- Bulk reads: the snapshot rebuild, and the access admin overview (item-type and category grants) ---

    // One principal, to narrow the loaders below; null for every principal.
    private record Principal(String type, UUID id) {}

    private JdbcClient.StatementSpec rows(String sql, String alias, Principal only) {
        if (only == null) return jdbcClient.sql(sql);
        return jdbcClient.sql(sql + " WHERE " + alias + "principal_type = :onlyType AND " + alias + "principal_id = :onlyId")
                .param("onlyType", only.type()).param("onlyId", only.id());
    }

    @Override
    public List<ItemTypeGrantRow> getAllItemTypeGrants() {
        return itemTypeGrants(null);
    }

    @Override
    public List<CategoryGrantRow> getAllCategoryGrants() {
        return categoryGrants(null);
    }

    private List<ItemTypeGrantRow> itemTypeGrants(Principal only) {
        return rows("SELECT principal_type, principal_id, permission, item_type_id FROM authorization_item_type_grant", "", only)
                .query((rs, _) -> new ItemTypeGrantRow(
                        rs.getString(COL_PRINCIPAL_TYPE),
                        rs.getObject(COL_PRINCIPAL_ID, UUID.class),
                        rs.getString(COL_PERMISSION),
                        rs.getObject(COL_ITEM_TYPE_ID, UUID.class)))
                .list();
    }

    private List<CategoryGrantRow> categoryGrants(Principal only) {
        return rows("SELECT principal_type, principal_id, category_id, item_can_read, item_can_delete FROM category_grant", "", only)
                .query((rs, _) -> new CategoryGrantRow(
                        rs.getString(COL_PRINCIPAL_TYPE),
                        rs.getObject(COL_PRINCIPAL_ID, UUID.class),
                        rs.getObject(COL_CATEGORY_ID, UUID.class),
                        rs.getBoolean("item_can_read"),
                        rs.getBoolean("item_can_delete")))
                .list();
    }

    private List<PropertyGrantRow> propertyGrants(Principal only) {
        return rows("""
                SELECT mg.principal_type, mg.principal_id, mg.category_id, mgp.property_id, mgp.can_read, mgp.can_write
                FROM category_grant_property mgp JOIN category_grant mg ON mg.id = mgp.category_grant_id""", "mg.", only)
                .query((rs, _) -> new PropertyGrantRow(
                        rs.getString(COL_PRINCIPAL_TYPE), rs.getObject(COL_PRINCIPAL_ID, UUID.class), rs.getObject(COL_CATEGORY_ID, UUID.class),
                        rs.getObject(COL_PROPERTY_ID, UUID.class), rs.getBoolean(COL_CAN_READ), rs.getBoolean(COL_CAN_WRITE)))
                .list();
    }

    private List<PropertyGrantRow> linkPropertyGrants(Principal only) {
        return rows("""
                SELECT mg.principal_type, mg.principal_id, mg.category_id, mgp.property_id, mgp.can_read, mgp.can_write
                FROM category_grant_link_property mgp JOIN category_grant mg ON mg.id = mgp.category_grant_id""", "mg.", only)
                .query((rs, _) -> new PropertyGrantRow(
                        rs.getString(COL_PRINCIPAL_TYPE), rs.getObject(COL_PRINCIPAL_ID, UUID.class), rs.getObject(COL_CATEGORY_ID, UUID.class),
                        rs.getObject(COL_PROPERTY_ID, UUID.class), rs.getBoolean(COL_CAN_READ), rs.getBoolean(COL_CAN_WRITE)))
                .list();
    }

    private List<LinkPerspectiveGrantRow> linkPerspectiveGrants(Principal only) {
        return rows("""
                SELECT mg.principal_type, mg.principal_id, mg.category_id, mglp.perspective_id, mglp.can_create, mglp.can_read, mglp.can_delete
                FROM category_grant_link_perspective mglp JOIN category_grant mg ON mg.id = mglp.category_grant_id""", "mg.", only)
                .query((rs, _) -> new LinkPerspectiveGrantRow(
                        rs.getString(COL_PRINCIPAL_TYPE), rs.getObject(COL_PRINCIPAL_ID, UUID.class), rs.getObject(COL_CATEGORY_ID, UUID.class),
                        rs.getObject(COL_PERSPECTIVE_ID, UUID.class), rs.getBoolean("can_create"), rs.getBoolean(COL_CAN_READ), rs.getBoolean("can_delete")))
                .list();
    }

    private List<CategoryScopedGrantRow> transitionGrants(Principal only) {
        return rows("""
                SELECT mg.principal_type, mg.principal_id, mg.category_id, mgt.transition_id
                FROM category_grant_transition mgt JOIN category_grant mg ON mg.id = mgt.category_grant_id""", "mg.", only)
                .query((rs, _) -> new CategoryScopedGrantRow(
                        rs.getString(COL_PRINCIPAL_TYPE), rs.getObject(COL_PRINCIPAL_ID, UUID.class),
                        rs.getObject(COL_CATEGORY_ID, UUID.class), rs.getObject("transition_id", UUID.class)))
                .list();
    }

    private List<CategoryScopedGrantRow> stateMachineStartGrants(Principal only) {
        return rows("""
                SELECT mg.principal_type, mg.principal_id, mg.category_id, mgs.state_machine_id
                FROM category_grant_state_machine_start mgs JOIN category_grant mg ON mg.id = mgs.category_grant_id""", "mg.", only)
                .query((rs, _) -> new CategoryScopedGrantRow(
                        rs.getString(COL_PRINCIPAL_TYPE), rs.getObject(COL_PRINCIPAL_ID, UUID.class),
                        rs.getObject(COL_CATEGORY_ID, UUID.class), rs.getObject("state_machine_id", UUID.class)))
                .list();
    }

    private GrantsView.Rows grantRows(Principal only) {
        return new GrantsView.Rows(itemTypeGrants(only), categoryGrants(only), propertyGrants(only), linkPropertyGrants(only),
                linkPerspectiveGrants(only), transitionGrants(only), stateMachineStartGrants(only));
    }
}
