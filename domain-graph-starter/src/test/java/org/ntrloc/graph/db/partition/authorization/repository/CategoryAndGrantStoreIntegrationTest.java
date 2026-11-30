package org.ntrloc.graph.db.partition.authorization.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.coordinator.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.db.coordinator.LedgerRegisterCoordinator;
import org.ntrloc.graph.db.partition.register.RegisterStore;
import org.ntrloc.graph.db.partition.authorization.ManualCategoryAssignmentService;
import org.ntrloc.graph.db.partition.ledger.ItemCreateEntry;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.ntrloc.graph.principal.TestPrincipals;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Covers CategoryStore and GrantStore category/grant CRUD against the category_grant + child-table shape
// (see docs/ntrloc-marker-admin-ui-design-notes.md). Illegal states that used to need a DB CHECK
// constraint (property_id required only for property-scoped operations) are now structurally
// unrepresentable -- category_grant_property always has a property_id column, item-level flags live
// on category_grant with no property_id at all -- so there's nothing left to test a constraint for.
class CategoryAndGrantStoreIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private GrantStore grantStore;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private RegisterStore registerStore;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private ManualCategoryAssignmentService categoryAssignmentService;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private JdbcClient jdbcClient;

    // Not static/final: needs a real, backed security_user row now that ledger_entry.created_by
    // (Part E) has a NOT NULL FK to security_user.id -- created fresh per test in setUp() via the
    // already-autowired userStore, which a static initializer can't reach.
    private NtrlocPrincipal actor;

    @BeforeEach
    void setUpActor() {
        var user = userStore.createUser("Authorization Test Actor", "arm-actor-" + UUID.randomUUID() + "@example.com", true);
        actor = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
    }

    private UUID createItem() {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(), Map.of(fixture.namePropertyId(), "Widget"), Map.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    @Test
    void createCategory_persistsScopeAndReturnsRow() {
        var category = categoryStore.createCategory("arm-" + UUID.randomUUID(), "a description", "ITEM_TYPE", fixture.productTypeId());
        assertThat(category.id()).isNotNull();
        assertThat(category.description()).isEqualTo("a description");
        assertThat(category.scopeKind()).isEqualTo("ITEM_TYPE");
        assertThat(category.scopeId()).isEqualTo(fixture.productTypeId());
    }

    @Test
    void updateCategory_forACategorySomeoneElseDeleted_isEmpty() {
        var category = categoryStore.createCategory("arm-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId());
        categoryStore.deleteCategory(category.id());

        assertThat(categoryStore.updateCategory(category.id(), "renamed", null)).isEmpty();
    }

    @Test
    void ensureCategoryGrant_isIdempotent() {
        var category = categoryStore.createCategory("arm-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId());
        var group = userGroupStore.createUserGroup("arm-" + UUID.randomUUID());

        UUID first = grantStore.ensureCategoryGrant(category.id(), "USER_GROUP", group.id());
        UUID second = grantStore.ensureCategoryGrant(category.id(), "USER_GROUP", group.id());

        assertThat(second).isEqualTo(first);
        Long rows = jdbcClient.sql("SELECT COUNT(*) FROM category_grant WHERE category_id = :categoryId")
                .param("categoryId", category.id()).query(Long.class).single();
        assertThat(rows).isEqualTo(1L);
    }

    @Test
    void findCategoryGrant_findsAnEnsuredGrant() {
        var category = categoryStore.createCategory("arm-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId());
        var group = userGroupStore.createUserGroup("arm-" + UUID.randomUUID());
        UUID grantId = grantStore.ensureCategoryGrant(category.id(), "USER_GROUP", group.id());

        assertThat(grantStore.findCategoryGrant(category.id(), "USER_GROUP", group.id())).contains(grantId);
    }

    @Test
    void setItemPermissions_persistsTheFlags() {
        var category = categoryStore.createCategory("arm-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId());
        var group = userGroupStore.createUserGroup("arm-" + UUID.randomUUID());
        UUID grantId = grantStore.ensureCategoryGrant(category.id(), "USER_GROUP", group.id());

        grantStore.setItemPermissions(grantId, true, false);

        var row = jdbcClient.sql("SELECT item_can_read, item_can_delete FROM category_grant WHERE id = :id")
                .param("id", grantId).query((rs, _) -> Map.entry(rs.getBoolean("item_can_read"), rs.getBoolean("item_can_delete"))).single();
        assertThat(row.getKey()).isTrue();
        assertThat(row.getValue()).isFalse();
    }

    @Test
    void grantPropertyAccess_upsertsOnConflict() {
        var category = categoryStore.createCategory("arm-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId());
        var group = userGroupStore.createUserGroup("arm-" + UUID.randomUUID());
        UUID grantId = grantStore.ensureCategoryGrant(category.id(), "USER_GROUP", group.id());

        grantStore.grantPropertyAccess(grantId, fixture.namePropertyId(), true, false);
        grantStore.grantPropertyAccess(grantId, fixture.namePropertyId(), true, true);

        var row = jdbcClient.sql("SELECT can_read, can_write FROM category_grant_property WHERE category_grant_id = :id AND property_id = :propId")
                .param("id", grantId).param("propId", fixture.namePropertyId())
                .query((rs, _) -> Map.entry(rs.getBoolean("can_read"), rs.getBoolean("can_write"))).single();
        assertThat(row.getKey()).isTrue();
        assertThat(row.getValue()).isTrue();
        Long rows = jdbcClient.sql("SELECT COUNT(*) FROM category_grant_property WHERE category_grant_id = :id")
                .param("id", grantId).query(Long.class).single();
        assertThat(rows).isEqualTo(1L);
    }

    @Test
    void grantLinkPerspectiveAccess_upsertsOnConflict() {
        var category = categoryStore.createCategory("arm-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId());
        var group = userGroupStore.createUserGroup("arm-" + UUID.randomUUID());
        UUID grantId = grantStore.ensureCategoryGrant(category.id(), "USER_GROUP", group.id());

        grantStore.grantLinkPerspectiveAccess(grantId, fixture.productPerspectiveId(), false, true, false);
        grantStore.grantLinkPerspectiveAccess(grantId, fixture.productPerspectiveId(), true, true, true);

        var row = jdbcClient.sql("""
                SELECT can_create, can_read, can_delete FROM category_grant_link_perspective
                WHERE category_grant_id = :id AND perspective_id = :perspId
                """)
                .param("id", grantId).param("perspId", fixture.productPerspectiveId())
                .query((rs, _) -> List.of(rs.getBoolean("can_create"), rs.getBoolean("can_read"), rs.getBoolean("can_delete"))).single();
        assertThat(row).containsExactly(true, true, true);
    }

    @Test
    void grantLinkPropertyAccess_persists() {
        var category = categoryStore.createCategory("arm-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId());
        var group = userGroupStore.createUserGroup("arm-" + UUID.randomUUID());
        UUID grantId = grantStore.ensureCategoryGrant(category.id(), "USER_GROUP", group.id());

        grantStore.grantLinkPropertyAccess(grantId, fixture.rolePropertyId(), true, true);

        Long rows = jdbcClient.sql("""
                SELECT COUNT(*) FROM category_grant_link_property WHERE category_grant_id = :id AND property_id = :propId AND can_read AND can_write
                """)
                .param("id", grantId).param("propId", fixture.rolePropertyId()).query(Long.class).single();
        assertThat(rows).isEqualTo(1L);
    }

    @Test
    void deleteCategoryGrant_cascadesToChildTables() {
        var category = categoryStore.createCategory("arm-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId());
        var group = userGroupStore.createUserGroup("arm-" + UUID.randomUUID());
        UUID grantId = grantStore.ensureCategoryGrant(category.id(), "USER_GROUP", group.id());
        grantStore.grantPropertyAccess(grantId, fixture.namePropertyId(), true, false);
        grantStore.grantLinkPerspectiveAccess(grantId, fixture.productPerspectiveId(), false, true, false);

        grantStore.deleteCategoryGrant(grantId);

        assertThat(grantStore.findCategoryGrant(category.id(), "USER_GROUP", group.id())).isEmpty();
        Long propertyRows = jdbcClient.sql("SELECT COUNT(*) FROM category_grant_property WHERE category_grant_id = :id")
                .param("id", grantId).query(Long.class).single();
        Long perspectiveRows = jdbcClient.sql("SELECT COUNT(*) FROM category_grant_link_perspective WHERE category_grant_id = :id")
                .param("id", grantId).query(Long.class).single();
        assertThat(propertyRows).isEqualTo(0L);
        assertThat(perspectiveRows).isEqualTo(0L);
    }

    @Test
    void getCategoryIdsForItem_returnsAssignedCategories() {
        UUID itemId = createItem();
        var category = categoryStore.createCategory("arm-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId());
        categoryAssignmentService.addItemCategory(itemId, category.id(), actor, "test reason");

        assertThat(registerStore.getCategoryIdsForItem(itemId)).containsExactly(category.id());
    }

    @Test
    void getCategoryIdsForItems_batchesAcrossMultipleItems() {
        UUID item1 = createItem();
        UUID item2 = createItem();
        var category1 = categoryStore.createCategory("arm-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId());
        var category2 = categoryStore.createCategory("arm-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId());
        categoryAssignmentService.addItemCategory(item1, category1.id(), actor, "test reason");
        categoryAssignmentService.addItemCategory(item2, category2.id(), actor, "test reason");

        Map<UUID, Set<UUID>> byItem = registerStore.getCategoryIdsForItems(Set.of(item1, item2));

        assertThat(byItem.get(item1)).containsExactly(category1.id());
        assertThat(byItem.get(item2)).containsExactly(category2.id());
    }
}
