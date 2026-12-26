/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import org.springframework.context.event.EventListener;
import org.ntrloc.graph.runtime.event.DatabaseReplacedEvent;
import com.hazelcast.topic.ITopic;
import org.ntrloc.graph.runtime.cluster.ClusterService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The Grant Store: category grants compiled from roles, with their child tables, and type visibility derived from role
 * assignments. Reads through GrantStoreReader, writes through GrantStoreWriter.
 */
@Component
public class GrantStore implements GrantStoreReader, GrantStoreWriter {

    private static final String COL_ITEM_TYPE_ID = "item_type_id";
    private static final String COL_CATEGORY_ID = "category_id";
    private static final String COL_PRINCIPAL_TYPE = "principal_type";
    private static final String COL_PRINCIPAL_ID = "principal_id";
    private static final String COL_PROPERTY_ID = "property_id";
    private static final String COL_PERSPECTIVE_ID = "perspective_id";
    private static final String COL_CAN_READ = "can_read";
    private static final String COL_CAN_WRITE = "can_write";
    private static final String PARAM_PRINCIPAL_TYPE = "principalType";
    private static final String PARAM_PRINCIPAL_ID = "principalId";
    private static final String PARAM_CATEGORY_ID = "categoryId";
    private static final String PARAM_PROPERTY_ID = "propertyId";
    private static final String PARAM_PERSPECTIVE_ID = "perspectiveId";
    private static final String PARAM_CAN_READ = "canRead";
    private static final String PARAM_CAN_WRITE = "canWrite";

    private static final String GRANTS_CHANGED_TOPIC = "authorizationChanged";
    private static final String PARAM_GRANT_ID = "grantId";

    private final JdbcClient jdbcClient;
    private final ClusterService clusterService;
    private final ITopic<String> grantsChangedTopic;
    /**
     * AtomicReference: a rebuild can run on the Hazelcast listener thread (another node's change) as well as on the
     * writing thread -- same as SchemaService's cachedAdminSchema.
     */
    private final AtomicReference<GrantsView> grants = new AtomicReference<>();

    /**
     * Grant lookups are answered from an in-memory GrantsView of every grant definition, rebuilt after each grant write
     * (so a write then read is always consistent) and on every other node through the cluster topic -- the same pattern
     * as SchemaService. Callers can't tell; that's the point.
     *
     * @param jdbcClient runs the SQL
     * @param clusterService tells other nodes to rebuild their view
     */
    public GrantStore(JdbcClient jdbcClient, ClusterService clusterService) {
        this.jdbcClient = jdbcClient;
        this.clusterService = clusterService;
        rebuildGrants();
        this.grantsChangedTopic = clusterService.getTopic(GRANTS_CHANGED_TOPIC);
        grantsChangedTopic.addMessageListener(message -> {
            if (!message.getPublishingMember().equals(clusterService.getLocalMember())) {
                rebuildGrants();
            }
        });
    }

    @EventListener(DatabaseReplacedEvent.class)
    void onDatabaseReplaced() {
        rebuildGrants();
    }

    private void rebuildGrants() {
        grants.set(new GrantsView(grantRows(null)));
    }

    /**
     * After every grant write: rebuild this node's view, then tell the other nodes. Inside a transaction that waits for
     * the commit (once per transaction), so neither sees uncommitted or rolled-back rows.
     */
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

    @Override
    public Set<Permission> getPermissions(String principalType, UUID principalId) {
        return grants.get().permissionsOf(principalType, principalId);
    }

    @Override
    public GrantsView getGrantsView() {
        return grants.get();
    }

    // --- Grants compiled from roles --- A role's grants are replaced whole: its rows go (children by cascade) and the
    // compiled ones go in. They aren't logged one by one -- the role change that caused them is (RoleService).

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
                    .param(PARAM_GRANT_ID, grantId).param(PARAM_PROPERTY_ID, propertyId)
                    .param(PARAM_CAN_READ, access.read()).param(PARAM_CAN_WRITE, access.write()).update());
            grant.linkProperties().forEach((propertyId, access) -> jdbcClient.sql("""
                    INSERT INTO category_grant_item_item_link_property (category_grant_id, property_id, can_read, can_write)
                    VALUES (:grantId, :propertyId, :canRead, :canWrite)""")
                    .param(PARAM_GRANT_ID, grantId).param(PARAM_PROPERTY_ID, propertyId)
                    .param(PARAM_CAN_READ, access.read()).param(PARAM_CAN_WRITE, access.write()).update());
            grant.linkLists().forEach((perspectiveId, access) -> jdbcClient.sql("""
                    INSERT INTO category_grant_item_item_link_perspective (category_grant_id, perspective_id, can_create, can_read, can_delete)
                    VALUES (:grantId, :perspectiveId, :canCreate, :canRead, :canDelete)""")
                    .param(PARAM_GRANT_ID, grantId).param(PARAM_PERSPECTIVE_ID, perspectiveId)
                    .param("canCreate", access.create()).param(PARAM_CAN_READ, access.read()).param("canDelete", access.delete()).update());
            grant.binaryLinkProperties().forEach((propertyId, access) -> jdbcClient.sql("""
                    INSERT INTO category_grant_item_binary_link_property (category_grant_id, property_id, can_read, can_write)
                    VALUES (:grantId, :propertyId, :canRead, :canWrite)""")
                    .param(PARAM_GRANT_ID, grantId).param(PARAM_PROPERTY_ID, propertyId)
                    .param(PARAM_CAN_READ, access.read()).param(PARAM_CAN_WRITE, access.write()).update());
            grant.binaryLinks().forEach((perspectiveId, access) -> jdbcClient.sql("""
                    INSERT INTO category_grant_item_binary_link_perspective (category_grant_id, perspective_id, can_create, can_read, can_delete)
                    VALUES (:grantId, :perspectiveId, :canCreate, :canRead, :canDelete)""")
                    .param(PARAM_GRANT_ID, grantId).param(PARAM_PERSPECTIVE_ID, perspectiveId)
                    .param("canCreate", access.create()).param(PARAM_CAN_READ, access.read()).param("canDelete", access.delete()).update());
            for (UUID transitionId : grant.transitionIds()) {
                jdbcClient.sql("INSERT INTO category_grant_transition (category_grant_id, transition_id) VALUES (:grantId, :id)")
                        .param(PARAM_GRANT_ID, grantId).param("id", transitionId).update();
            }
            for (UUID stateMachineId : grant.stateMachineStartIds()) {
                jdbcClient.sql("INSERT INTO category_grant_state_machine_start (category_grant_id, state_machine_id) VALUES (:grantId, :id)")
                        .param(PARAM_GRANT_ID, grantId).param("id", stateMachineId).update();
            }
        }
        grantsChanged();
    }

    // Each node calls this itself on a schema change (SchemaService), so there's nothing to publish. Also
    // after a role's own rows went by cascade.
    @Override
    public void reloadAfterCascade() {
        rebuildGrants();
    }

    // Grant tables refer to principals by a bare UUID, so nothing cascades when a user or group goes.
    @Override
    public void deleteGrantsForPrincipals(String principalType, Collection<UUID> principalIds) {
        if (principalIds.isEmpty()) return;
        for (String table : List.of("category_grant")) {
            jdbcClient.sql("DELETE FROM " + table + " WHERE principal_type = :principalType AND principal_id IN (:principalIds)")
                    .param(PARAM_PRINCIPAL_TYPE, principalType).param("principalIds", principalIds).update();
        }
        grantsChanged();
    }

    // --- Bulk reads: the snapshot rebuild, and the access admin overview (item-type and category grants) ---

    /** One principal, to narrow the loaders below; null for every principal. */
    private record Principal(String type, UUID id) {}

    private JdbcClient.StatementSpec rows(String sql, String alias, Principal only) {
        if (only == null) return jdbcClient.sql(sql);
        return jdbcClient.sql(sql + " WHERE " + alias + "principal_type = :onlyType AND " + alias + "principal_id = :onlyId")
                .param("onlyType", only.type()).param("onlyId", only.id());
    }

    @Override
    public List<ItemTypeGrantRecord> getAllItemTypeGrants() {
        return itemTypeGrants(null);
    }

    @Override
    public List<CategoryGrantRecord> getAllCategoryGrants() {
        return categoryGrants(null);
    }

    // Type visibility and create come from roles: holding any role on a type makes the type visible;
    // holding a creator role on it allows create.
    private List<ItemTypeGrantRecord> itemTypeGrants(Principal only) {
        return rows("""
                SELECT a.principal_type, a.principal_id, r.item_type_id, r.kind
                FROM authorization_role_assignment a JOIN authorization_role r ON r.id = a.role_id
                JOIN schema_item i ON i.id = r.item_type_id AND i.removal_id IS NULL""", "a.", only)
                .query((rs, _) -> {
                    String type = rs.getString(COL_PRINCIPAL_TYPE);
                    UUID id = rs.getObject(COL_PRINCIPAL_ID, UUID.class);
                    UUID itemTypeId = rs.getObject(COL_ITEM_TYPE_ID, UUID.class);
                    return "CREATOR".equals(rs.getString("kind"))
                            ? List.of(new ItemTypeGrantRecord(type, id, ITEM_TYPE_READ, itemTypeId), new ItemTypeGrantRecord(type, id, ITEM_TYPE_CREATE, itemTypeId))
                            : List.of(new ItemTypeGrantRecord(type, id, ITEM_TYPE_READ, itemTypeId));
                })
                .list().stream().flatMap(List::stream).distinct().toList();
    }

    private List<CategoryGrantRecord> categoryGrants(Principal only) {
        return rows("SELECT principal_type, principal_id, category_id, item_can_read, item_can_delete FROM category_grant", "", only)
                .query((rs, _) -> new CategoryGrantRecord(
                        rs.getString(COL_PRINCIPAL_TYPE),
                        rs.getObject(COL_PRINCIPAL_ID, UUID.class),
                        rs.getObject(COL_CATEGORY_ID, UUID.class),
                        rs.getBoolean("item_can_read"),
                        rs.getBoolean("item_can_delete")))
                .list();
    }

    private List<PropertyGrantRecord> propertyGrants(Principal only) {
        return rows("""
                SELECT mg.principal_type, mg.principal_id, mg.category_id, mgp.property_id, mgp.can_read, mgp.can_write
                FROM category_grant_property mgp JOIN category_grant mg ON mg.id = mgp.category_grant_id""", "mg.", only)
                .query((rs, _) -> new PropertyGrantRecord(
                        rs.getString(COL_PRINCIPAL_TYPE), rs.getObject(COL_PRINCIPAL_ID, UUID.class), rs.getObject(COL_CATEGORY_ID, UUID.class),
                        rs.getObject(COL_PROPERTY_ID, UUID.class), rs.getBoolean(COL_CAN_READ), rs.getBoolean(COL_CAN_WRITE)))
                .list();
    }

    private List<PropertyGrantRecord> linkPropertyGrants(Principal only) {
        return rows("""
                SELECT mg.principal_type, mg.principal_id, mg.category_id, mgp.property_id, mgp.can_read, mgp.can_write
                FROM category_grant_item_item_link_property mgp JOIN category_grant mg ON mg.id = mgp.category_grant_id""", "mg.", only)
                .query((rs, _) -> new PropertyGrantRecord(
                        rs.getString(COL_PRINCIPAL_TYPE), rs.getObject(COL_PRINCIPAL_ID, UUID.class), rs.getObject(COL_CATEGORY_ID, UUID.class),
                        rs.getObject(COL_PROPERTY_ID, UUID.class), rs.getBoolean(COL_CAN_READ), rs.getBoolean(COL_CAN_WRITE)))
                .list();
    }

    private List<LinkPerspectiveGrantRecord> linkPerspectiveGrants(Principal only) {
        return rows("""
                SELECT mg.principal_type, mg.principal_id, mg.category_id, mglp.perspective_id, mglp.can_create, mglp.can_read, mglp.can_delete
                FROM category_grant_item_item_link_perspective mglp JOIN category_grant mg ON mg.id = mglp.category_grant_id""", "mg.", only)
                .query((rs, _) -> new LinkPerspectiveGrantRecord(
                        rs.getString(COL_PRINCIPAL_TYPE), rs.getObject(COL_PRINCIPAL_ID, UUID.class), rs.getObject(COL_CATEGORY_ID, UUID.class),
                        rs.getObject(COL_PERSPECTIVE_ID, UUID.class), rs.getBoolean("can_create"), rs.getBoolean(COL_CAN_READ), rs.getBoolean("can_delete")))
                .list();
    }

    private List<BinaryLinkGrantRecord> binaryLinkGrants(Principal only) {
        return rows("""
                SELECT mg.principal_type, mg.principal_id, mg.category_id, bl.perspective_id, bl.can_create, bl.can_read, bl.can_delete
                FROM category_grant_item_binary_link_perspective bl JOIN category_grant mg ON mg.id = bl.category_grant_id""", "mg.", only)
                .query((rs, _) -> new BinaryLinkGrantRecord(
                        rs.getString(COL_PRINCIPAL_TYPE), rs.getObject(COL_PRINCIPAL_ID, UUID.class), rs.getObject(COL_CATEGORY_ID, UUID.class),
                        rs.getObject(COL_PERSPECTIVE_ID, UUID.class), rs.getBoolean("can_create"), rs.getBoolean(COL_CAN_READ), rs.getBoolean("can_delete")))
                .list();
    }

    private List<PropertyGrantRecord> binaryLinkPropertyGrants(Principal only) {
        return rows("""
                SELECT mg.principal_type, mg.principal_id, mg.category_id, bp.property_id, bp.can_read, bp.can_write
                FROM category_grant_item_binary_link_property bp JOIN category_grant mg ON mg.id = bp.category_grant_id""", "mg.", only)
                .query((rs, _) -> new PropertyGrantRecord(
                        rs.getString(COL_PRINCIPAL_TYPE), rs.getObject(COL_PRINCIPAL_ID, UUID.class), rs.getObject(COL_CATEGORY_ID, UUID.class),
                        rs.getObject(COL_PROPERTY_ID, UUID.class), rs.getBoolean(COL_CAN_READ), rs.getBoolean(COL_CAN_WRITE)))
                .list();
    }

    private List<CategoryScopedGrantRecord> transitionGrants(Principal only) {
        return rows("""
                SELECT mg.principal_type, mg.principal_id, mg.category_id, mgt.transition_id
                FROM category_grant_transition mgt JOIN category_grant mg ON mg.id = mgt.category_grant_id""", "mg.", only)
                .query((rs, _) -> new CategoryScopedGrantRecord(
                        rs.getString(COL_PRINCIPAL_TYPE), rs.getObject(COL_PRINCIPAL_ID, UUID.class),
                        rs.getObject(COL_CATEGORY_ID, UUID.class), rs.getObject("transition_id", UUID.class)))
                .list();
    }

    private List<CategoryScopedGrantRecord> stateMachineStartGrants(Principal only) {
        return rows("""
                SELECT mg.principal_type, mg.principal_id, mg.category_id, mgs.state_machine_id
                FROM category_grant_state_machine_start mgs JOIN category_grant mg ON mg.id = mgs.category_grant_id""", "mg.", only)
                .query((rs, _) -> new CategoryScopedGrantRecord(
                        rs.getString(COL_PRINCIPAL_TYPE), rs.getObject(COL_PRINCIPAL_ID, UUID.class),
                        rs.getObject(COL_CATEGORY_ID, UUID.class), rs.getObject("state_machine_id", UUID.class)))
                .list();
    }

    private GrantsView.Rows grantRows(Principal only) {
        return new GrantsView.Rows(itemTypeGrants(only), categoryGrants(only), propertyGrants(only), linkPropertyGrants(only),
                linkPerspectiveGrants(only), binaryLinkGrants(only), binaryLinkPropertyGrants(only), transitionGrants(only),
                stateMachineStartGrants(only));
    }
}
