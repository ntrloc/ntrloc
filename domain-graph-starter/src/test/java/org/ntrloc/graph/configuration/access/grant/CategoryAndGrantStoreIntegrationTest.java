/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.inventory.item.RegisterStore;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Covers CategoryStore and GrantStore category/grant CRUD against the category_grant + child-table shape. Illegal
// states that used to need a DB CHECK constraint (property_id required only for property-scoped operations) are now
// structurally unrepresentable -- category_grant_property always has a property_id column, item-level flags live on
// category_grant with no property_id at all -- so there's nothing left to test a constraint for.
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

    /**
     * Not static/final: needs a real, backed security_user row now that ledger_entry.created_by has a NOT NULL
     * FK to security_user.id -- created fresh per test in setUp() via the already-autowired userStore, which a static
     * initializer can't reach.
     */
    private NtrlocPrincipal actor;

    @BeforeEach
    void setUpActor() {
        // Without the default pipeline, an item carries only the categories assigned here.
        fixture.removeAutoCreatedPipelines();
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
