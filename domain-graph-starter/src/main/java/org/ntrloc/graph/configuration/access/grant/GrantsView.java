/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import org.ntrloc.graph.configuration.access.grant.GrantStoreReader.ItemTypeGrantRecord;
import org.ntrloc.graph.configuration.access.grant.GrantStoreReader.LinkPerspectiveGrantRecord;
import org.ntrloc.graph.configuration.access.grant.GrantStoreReader.BinaryLinkGrantRecord;
import org.ntrloc.graph.configuration.access.grant.GrantStoreReader.CategoryGrantRecord;
import org.ntrloc.graph.configuration.access.grant.GrantStoreReader.CategoryScopedGrantRecord;
import org.ntrloc.graph.configuration.access.grant.GrantStoreReader.PropertyGrantRecord;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Every grant definition, in memory (item categories stay a query): one for live, one per draft, each replaced whole on
 * change. Indexed by grantee, so a principal's grants are a union over them and their groups, and membership changes
 * need no rebuild.
 */
public final class GrantsView {

    private static final String OP_CREATE = "create";
    private static final String OP_DELETE = "delete";

    private static final String PRINCIPAL_USER = "USER";
    private static final String PRINCIPAL_GROUP = "USER_GROUP";

    /** item-type grant permission -> the grants API's op. */
    private static final Map<String, String> PERMISSION_OPS = Map.of(GrantStoreReader.ITEM_TYPE_READ, "read", GrantStoreReader.ITEM_TYPE_CREATE, OP_CREATE);

    private record PrincipalKey(String principalType, UUID principalId) {}

    private record PrincipalOpKey(String principalType, UUID principalId, String operation) {}

    /**
     * Every grant row, as read from the store's tables.
     *
     * @param itemTypeGrants type grants
     * @param categoryGrants category grants
     * @param propertyGrants property grants
     * @param linkPropertyGrants link property grants
     * @param linkPerspectiveGrants link list grants
     * @param binaryLinkGrants binary link grants
     * @param binaryLinkPropertyGrants binary link property grants
     * @param transitionGrants transition grants
     * @param stateMachineStartGrants state machine start grants
     */
    public record Rows(List<ItemTypeGrantRecord> itemTypeGrants, List<CategoryGrantRecord> categoryGrants,
                List<PropertyGrantRecord> propertyGrants, List<PropertyGrantRecord> linkPropertyGrants,
                List<LinkPerspectiveGrantRecord> linkPerspectiveGrants, List<BinaryLinkGrantRecord> binaryLinkGrants,
                List<PropertyGrantRecord> binaryLinkPropertyGrants, List<CategoryScopedGrantRecord> transitionGrants,
                List<CategoryScopedGrantRecord> stateMachineStartGrants) {}

    private final Map<PrincipalOpKey, Set<UUID>> itemTypeGrants = new HashMap<>();
    private final Map<PrincipalKey, Set<UUID>> itemReadCategories = new HashMap<>();
    private final Map<PrincipalKey, Set<UUID>> itemDeleteCategories = new HashMap<>();
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> propertyReadGrants = new HashMap<>();
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> propertyWriteGrants = new HashMap<>();
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> linkPropertyReadGrants = new HashMap<>();
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> linkPropertyWriteGrants = new HashMap<>();
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> linkPerspectiveCreateGrants = new HashMap<>();
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> linkPerspectiveReadGrants = new HashMap<>();
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> linkPerspectiveDeleteGrants = new HashMap<>();
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> binaryLinkCreateGrants = new HashMap<>();
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> binaryLinkReadGrants = new HashMap<>();
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> binaryLinkDeleteGrants = new HashMap<>();
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> binaryLinkPropertyReadGrants = new HashMap<>();
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> binaryLinkPropertyWriteGrants = new HashMap<>();
    /** Existence-only grants (transition:execute, state-machine:start): a row present == granted. */
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> transitionExecuteGrants = new HashMap<>();
    private final Map<PrincipalKey, Map<UUID, Set<UUID>>> stateMachineStartGrants = new HashMap<>();
    /** Each grantee's own permissions, as the grants API lists them. */
    private final Map<PrincipalKey, Set<Permission>> permissions = new HashMap<>();

    private final Rows rows;

    /**
     * Builds the view from the grant rows.
     *
     * @param rows the grant rows
     */
    public GrantsView(Rows rows) {
        this.rows = rows;
        for (var row : rows.itemTypeGrants()) {
            itemTypeGrants.computeIfAbsent(new PrincipalOpKey(row.principalType(), row.principalId(), row.permission()), k -> new HashSet<>())
                    .add(row.itemTypeId());
        }
        for (var row : rows.categoryGrants()) {
            var key = new PrincipalKey(row.principalType(), row.principalId());
            if (row.itemCanRead()) itemReadCategories.computeIfAbsent(key, k -> new HashSet<>()).add(row.categoryId());
            if (row.itemCanDelete()) itemDeleteCategories.computeIfAbsent(key, k -> new HashSet<>()).add(row.categoryId());
        }
        indexPropertyGrants(rows.propertyGrants(), propertyReadGrants, propertyWriteGrants);
        indexPropertyGrants(rows.linkPropertyGrants(), linkPropertyReadGrants, linkPropertyWriteGrants);
        indexLinkPerspectiveGrants(rows.linkPerspectiveGrants());
        indexBinaryLinkGrants(rows.binaryLinkGrants());
        indexPropertyGrants(rows.binaryLinkPropertyGrants(), binaryLinkPropertyReadGrants, binaryLinkPropertyWriteGrants);
        indexExistenceGrants(rows.transitionGrants(), transitionExecuteGrants);
        indexExistenceGrants(rows.stateMachineStartGrants(), stateMachineStartGrants);
        indexPermissions(rows);
    }

    private void indexLinkPerspectiveGrants(List<LinkPerspectiveGrantRecord> rows) {
        for (var row : rows) {
            var key = new PrincipalKey(row.principalType(), row.principalId());
            if (row.canCreate()) addToNestedSet(linkPerspectiveCreateGrants, key, row.categoryId(), row.perspectiveId());
            if (row.canRead()) addToNestedSet(linkPerspectiveReadGrants, key, row.categoryId(), row.perspectiveId());
            if (row.canDelete()) addToNestedSet(linkPerspectiveDeleteGrants, key, row.categoryId(), row.perspectiveId());
        }
    }

    private void indexBinaryLinkGrants(List<BinaryLinkGrantRecord> rows) {
        for (var row : rows) {
            var key = new PrincipalKey(row.principalType(), row.principalId());
            if (row.canCreate()) addToNestedSet(binaryLinkCreateGrants, key, row.categoryId(), row.perspectiveId());
            if (row.canRead()) addToNestedSet(binaryLinkReadGrants, key, row.categoryId(), row.perspectiveId());
            if (row.canDelete()) addToNestedSet(binaryLinkDeleteGrants, key, row.categoryId(), row.perspectiveId());
        }
    }

    private void indexPermissions(Rows rows) {
        for (var row : rows.itemTypeGrants()) {
            String op = PERMISSION_OPS.get(row.permission());
            if (op != null) addPermission(row.principalType(), row.principalId(), Permission.itemType(row.itemTypeId(), op));
        }
        indexItemPermissions(rows.categoryGrants());
        indexPropertyPermissions(rows.propertyGrants(), Permission.AREA_PROPERTY);
        indexPropertyPermissions(rows.linkPropertyGrants(), Permission.AREA_LINK_PROPERTY);
        indexPerspectivePermissions(rows.linkPerspectiveGrants());
        for (var row : rows.binaryLinkGrants()) {
            if (row.canRead()) addPermission(row.principalType(), row.principalId(), Permission.forCategory(row.categoryId(), Permission.AREA_BINARY_LINK, row.perspectiveId(), "read"));
            if (row.canCreate()) addPermission(row.principalType(), row.principalId(), Permission.forCategory(row.categoryId(), Permission.AREA_BINARY_LINK, row.perspectiveId(), OP_CREATE));
            if (row.canDelete()) addPermission(row.principalType(), row.principalId(), Permission.forCategory(row.categoryId(), Permission.AREA_BINARY_LINK, row.perspectiveId(), OP_DELETE));
        }
        indexPropertyPermissions(rows.binaryLinkPropertyGrants(), Permission.AREA_BINARY_LINK_PROPERTY);
        for (var row : rows.transitionGrants()) {
            addPermission(row.principalType(), row.principalId(), Permission.forCategory(row.categoryId(), Permission.AREA_TRANSITION, row.targetId(), null));
        }
        for (var row : rows.stateMachineStartGrants()) {
            addPermission(row.principalType(), row.principalId(), Permission.forCategory(row.categoryId(), Permission.AREA_START, row.targetId(), null));
        }
    }

    private void indexItemPermissions(List<CategoryGrantRecord> rows) {
        for (var row : rows) {
            if (row.itemCanRead()) addPermission(row.principalType(), row.principalId(), Permission.forCategory(row.categoryId(), Permission.AREA_ITEM, null, "read"));
            if (row.itemCanDelete()) addPermission(row.principalType(), row.principalId(), Permission.forCategory(row.categoryId(), Permission.AREA_ITEM, null, OP_DELETE));
        }
    }

    private void indexPerspectivePermissions(List<LinkPerspectiveGrantRecord> rows) {
        for (var row : rows) {
            if (row.canRead()) addPermission(row.principalType(), row.principalId(), Permission.forCategory(row.categoryId(), Permission.AREA_PERSPECTIVE, row.perspectiveId(), "read"));
            if (row.canCreate()) addPermission(row.principalType(), row.principalId(), Permission.forCategory(row.categoryId(), Permission.AREA_PERSPECTIVE, row.perspectiveId(), OP_CREATE));
            if (row.canDelete()) addPermission(row.principalType(), row.principalId(), Permission.forCategory(row.categoryId(), Permission.AREA_PERSPECTIVE, row.perspectiveId(), OP_DELETE));
        }
    }

    private void indexPropertyPermissions(List<PropertyGrantRecord> rows, String area) {
        for (var row : rows) {
            if (row.canRead()) addPermission(row.principalType(), row.principalId(), Permission.forCategory(row.categoryId(), area, row.propertyId(), "read"));
            if (row.canWrite()) addPermission(row.principalType(), row.principalId(), Permission.forCategory(row.categoryId(), area, row.propertyId(), "write"));
        }
    }

    private void addPermission(String principalType, UUID principalId, Permission permission) {
        permissions.computeIfAbsent(new PrincipalKey(principalType, principalId), k -> new HashSet<>()).add(permission);
    }

    /**
     * One user's effective grants: their own and those of each of their groups.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the user's grants
     */
    public UserGrantsView forUser(UUID userId, Set<UUID> groupIds) {
        return new UserGrantsView(false,
                grantedItemTypeIds(userId, groupIds, GrantStoreReader.ITEM_TYPE_READ),
                grantedItemTypeIds(userId, groupIds, GrantStoreReader.ITEM_TYPE_CREATE),
                itemReadCategoryIds(userId, groupIds),
                itemDeleteCategoryIds(userId, groupIds),
                propertyReadGrantsByCategory(userId, groupIds),
                propertyWriteGrantsByCategory(userId, groupIds),
                linkPropertyReadGrantsByCategory(userId, groupIds),
                linkPropertyWriteGrantsByCategory(userId, groupIds),
                linkPerspectiveCreateGrantsByCategory(userId, groupIds),
                linkPerspectiveReadGrantsByCategory(userId, groupIds),
                linkPerspectiveDeleteGrantsByCategory(userId, groupIds),
                transitionExecuteGrantsByCategory(userId, groupIds),
                stateMachineStartGrantsByCategory(userId, groupIds),
                new UserGrantsView.BinaryLinkGrants(
                        effectiveNestedSet(binaryLinkCreateGrants, userId, groupIds),
                        effectiveNestedSet(binaryLinkReadGrants, userId, groupIds),
                        effectiveNestedSet(binaryLinkDeleteGrants, userId, groupIds),
                        effectiveNestedSet(binaryLinkPropertyReadGrants, userId, groupIds),
                        effectiveNestedSet(binaryLinkPropertyWriteGrants, userId, groupIds)));
    }

    /**
     * The rows this view was built from.
     *
     * @return the rows
     */
    public Rows rows() {
        return rows;
    }

    /**
     * A principal's own permissions.
     *
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @return the permissions
     */
    public Set<Permission> permissionsOf(String principalType, UUID principalId) {
        return Set.copyOf(permissions.getOrDefault(new PrincipalKey(principalType, principalId), Set.of()));
    }

    private static void indexPropertyGrants(List<PropertyGrantRecord> rows, Map<PrincipalKey, Map<UUID, Set<UUID>>> readGrants,
                                            Map<PrincipalKey, Map<UUID, Set<UUID>>> writeGrants) {
        for (var row : rows) {
            var key = new PrincipalKey(row.principalType(), row.principalId());
            if (row.canRead()) addToNestedSet(readGrants, key, row.categoryId(), row.propertyId());
            if (row.canWrite()) addToNestedSet(writeGrants, key, row.categoryId(), row.propertyId());
        }
    }

    private static void indexExistenceGrants(List<CategoryScopedGrantRecord> rows, Map<PrincipalKey, Map<UUID, Set<UUID>>> grants) {
        for (var row : rows) {
            addToNestedSet(grants, new PrincipalKey(row.principalType(), row.principalId()), row.categoryId(), row.targetId());
        }
    }

    private static void addToNestedSet(Map<PrincipalKey, Map<UUID, Set<UUID>>> index, PrincipalKey key, UUID categoryId, UUID objectId) {
        index.computeIfAbsent(key, k -> new HashMap<>()).computeIfAbsent(categoryId, k -> new HashSet<>()).add(objectId);
    }

    /**
     * The item types a user, or one of their groups, has a type-level permission on.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @param permission the permission
     * @return the types' ids
     */
    public Set<UUID> grantedItemTypeIds(UUID userId, Set<UUID> groupIds, String permission) {
        Set<UUID> result = new HashSet<>(itemTypeGrants.getOrDefault(new PrincipalOpKey(PRINCIPAL_USER, userId, permission), Set.of()));
        for (UUID groupId : groupIds) {
            result.addAll(itemTypeGrants.getOrDefault(new PrincipalOpKey(PRINCIPAL_GROUP, groupId, permission), Set.of()));
        }
        return result;
    }

    /**
     * The categories a user may read items through.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the categories' ids
     */
    public Set<UUID> itemReadCategoryIds(UUID userId, Set<UUID> groupIds) {
        return effectiveSet(itemReadCategories, userId, groupIds);
    }

    /**
     * The categories a user may delete items through.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the categories' ids
     */
    public Set<UUID> itemDeleteCategoryIds(UUID userId, Set<UUID> groupIds) {
        return effectiveSet(itemDeleteCategories, userId, groupIds);
    }

    /**
     * The properties each category lets a user read.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the property ids, by category
     */
    public Map<UUID, Set<UUID>> propertyReadGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return effectiveNestedSet(propertyReadGrants, userId, groupIds);
    }

    /**
     * The properties each category lets a user write.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the property ids, by category
     */
    public Map<UUID, Set<UUID>> propertyWriteGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return effectiveNestedSet(propertyWriteGrants, userId, groupIds);
    }

    /**
     * The link properties each category lets a user read.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the property ids, by category
     */
    public Map<UUID, Set<UUID>> linkPropertyReadGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return effectiveNestedSet(linkPropertyReadGrants, userId, groupIds);
    }

    /**
     * The link properties each category lets a user write.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the property ids, by category
     */
    public Map<UUID, Set<UUID>> linkPropertyWriteGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return effectiveNestedSet(linkPropertyWriteGrants, userId, groupIds);
    }

    /**
     * The perspectives each category lets a user make links through.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the perspective ids, by category
     */
    public Map<UUID, Set<UUID>> linkPerspectiveCreateGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return effectiveNestedSet(linkPerspectiveCreateGrants, userId, groupIds);
    }

    /**
     * The perspectives each category lets a user read links through.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the perspective ids, by category
     */
    public Map<UUID, Set<UUID>> linkPerspectiveReadGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return effectiveNestedSet(linkPerspectiveReadGrants, userId, groupIds);
    }

    /**
     * The perspectives each category lets a user remove links through.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the perspective ids, by category
     */
    public Map<UUID, Set<UUID>> linkPerspectiveDeleteGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return effectiveNestedSet(linkPerspectiveDeleteGrants, userId, groupIds);
    }

    /**
     * The transitions each category lets a user take.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the transition ids, by category
     */
    public Map<UUID, Set<UUID>> transitionExecuteGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return effectiveNestedSet(transitionExecuteGrants, userId, groupIds);
    }

    /**
     * The state machines each category lets a user start.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the state machine ids, by category
     */
    public Map<UUID, Set<UUID>> stateMachineStartGrantsByCategory(UUID userId, Set<UUID> groupIds) {
        return effectiveNestedSet(stateMachineStartGrants, userId, groupIds);
    }

    private static Set<UUID> effectiveSet(Map<PrincipalKey, Set<UUID>> index, UUID userId, Set<UUID> groupIds) {
        Set<UUID> result = new HashSet<>(index.getOrDefault(new PrincipalKey(PRINCIPAL_USER, userId), Set.of()));
        for (UUID groupId : groupIds) {
            result.addAll(index.getOrDefault(new PrincipalKey(PRINCIPAL_GROUP, groupId), Set.of()));
        }
        return result;
    }

    private static Map<UUID, Set<UUID>> effectiveNestedSet(Map<PrincipalKey, Map<UUID, Set<UUID>>> index, UUID userId, Set<UUID> groupIds) {
        Map<UUID, Set<UUID>> result = new HashMap<>();
        mergeInto(result, index.get(new PrincipalKey(PRINCIPAL_USER, userId)));
        for (UUID groupId : groupIds) {
            mergeInto(result, index.get(new PrincipalKey(PRINCIPAL_GROUP, groupId)));
        }
        return result;
    }

    private static void mergeInto(Map<UUID, Set<UUID>> target, Map<UUID, Set<UUID>> source) {
        if (source == null) return;
        source.forEach((categoryId, objectIds) -> target.computeIfAbsent(categoryId, k -> new HashSet<>()).addAll(objectIds));
    }
}
