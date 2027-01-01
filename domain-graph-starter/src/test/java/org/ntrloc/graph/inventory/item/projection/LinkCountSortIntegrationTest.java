/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.group.DefaultUserGroupInitializer;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkEndpoint;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.inventory.item.projection.lang.AggregateSpec;
import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.GroupedLinkCountSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.LinkCountSpec;
import org.ntrloc.graph.inventory.item.projection.lang.SortSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.lang.AndPredicate;
import org.ntrloc.graph.inventory.lang.LinkedItemPredicate;
import org.ntrloc.graph.inventory.lang.Operator;
import org.ntrloc.graph.inventory.lang.Predicate;
import org.ntrloc.graph.inventory.lang.PropertyValuePredicate;
import org.ntrloc.graph.inventory.lang.StateValuePredicate;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Collections counting each item's links (LINK_COUNT, optionally only links passing a predicate whose subject is the
 * link) and sorted by those counts, a key at a time (SortSpec). Only links the caller may see count. Products are tagged
 * by colour, one tag per test; the fixture's product sees its contributors through "products".
 */
class LinkCountSortIntegrationTest extends AbstractIntegrationTest {

    private static final String PRODUCT = "CoordinatorTestProduct";
    private static final String TO_CONTRIBUTORS = "products";
    private static final Map<String, AggregateSpec> CONTRIBUTOR_COUNT = Map.of("contributorCount", new LinkCountSpec(TO_CONTRIBUTORS, null));
    private static final List<SortSpec> MOST_CONTRIBUTORS_FIRST = List.of(new SortSpec.ByAggregate("contributorCount", "DESC"),
            new SortSpec.ByProperty("name", "ASC"));

    @Autowired private ItemReadService itemReadService;
    @Autowired private LedgerRegisterCoordinator coordinator;
    @Autowired private CoordinatorTestDomainInitializer fixture;
    @Autowired private ManualCategoryAssignmentService categoryAssignmentService;
    @Autowired private TestRoles roles;
    @Autowired private CategoryStore categoryStore;
    @Autowired private UserStore userStore;
    @Autowired private UserGroupStore userGroupStore;
    @Autowired private DefaultUserGroupInitializer defaultUserGroupInitializer;

    private NtrlocPrincipal admin;
    private String tag;

    @BeforeEach
    void setUp() {
        var user = userStore.createUser("Root", "lcs-root-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        tag = UUID.randomUUID().toString();
    }

    @Test
    void itemsSortByHowManyLinksTheyHave_tiesByTheNextKey_andEachComesBackWithItsCount() {
        UUID two = product("Two");
        link(two, contributor("Ada"), "Author");
        link(two, contributor("Bo"), "Editor");
        link(product("One B"), contributor("Cy"), "Author");
        link(product("One A"), contributor("Di"), "Author");
        product("None");

        List<ProjectedItem> items = project(admin, CONTRIBUTOR_COUNT, MOST_CONTRIBUTORS_FIRST);

        assertThat(items).extracting(ProjectedItem::displayLabel).containsExactly("Two", "One A", "One B", "None");
        assertThat(items).extracting(i -> i.aggregates().get("contributorCount")).containsExactly(2L, 1L, 1L, 0L);
    }

    @Test
    void aCountsPredicate_countsOnlyTheLinksPassingIt_asInsideALinkFilter() {
        UUID translated = product("Twice translated");
        link(translated, contributor("Ada"), "Translator");
        link(translated, contributor("Bo"), "Translator");
        link(translated, contributor("Cy"), "Author");
        UUID once = product("Once translated");
        link(once, contributor("Di"), "Translator");
        link(once, contributor("Ada"), "Author");
        link(once, contributor("Bo"), "Author");

        Predicate translatorByAda = new AndPredicate(List.of(role("Translator"), new LinkedItemPredicate(name("Ada"))));
        List<ProjectedItem> items = project(admin, Map.of(
                "translators", new LinkCountSpec(TO_CONTRIBUTORS, role("Translator")),
                "adaTranslating", new LinkCountSpec(TO_CONTRIBUTORS, translatorByAda)),
                List.of(new SortSpec.ByAggregate("translators", "DESC")));

        assertThat(items).extracting(ProjectedItem::displayLabel).containsExactly("Twice translated", "Once translated");
        assertThat(items).extracting(i -> i.aggregates().get("translators")).containsExactly(2L, 1L);
        assertThat(items).extracting(i -> i.aggregates().get("adaTranslating")).containsExactly(1L, 0L);
    }

    @Test
    void aUser_countsOnlyTheLinksTheyMaySee() {
        UUID product = product("Product");
        UUID readable = contributor("Ada");
        link(product, readable, "Author");
        link(product, contributor("Hidden"), "Author");
        var user = newUser();
        grantItemRead(product, fixture.productTypeId(), user, fixture.colorPropertyId(), fixture.namePropertyId());
        grantItemRead(readable, fixture.contributorTypeId(), user);
        grantLinkRead(product, user);

        assertThat(project(user, CONTRIBUTOR_COUNT, MOST_CONTRIBUTORS_FIRST)).extracting(i -> i.aggregates().get("contributorCount")).containsExactly(1L);
    }

    @Test
    void aSingleItem_canBeGivenALinkCountToo() {
        UUID product = product("Product");
        link(product, contributor("Ada"), "Translator");
        link(product, contributor("Bo"), "Author");

        ProjectedItem item = itemReadService.project(new ItemProjectionSpec(PRODUCT, product, Map.of(), null, null, null, null, Map.of(),
                Map.of("translators", new LinkCountSpec(TO_CONTRIBUTORS, role("Translator")))), "http://binary", admin).orElseThrow();

        assertThat(item.aggregates()).isEqualTo(Map.of("translators", 1L));
    }

    @Test
    void whatACollectionMayNotAskFor_isRefused() {
        assertThatThrownBy(() -> project(admin, Map.of("linkCounts", new GroupedLinkCountSpec()), null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("'linkCounts' can only be worked out in a single-item projection, not for a whole collection");
        assertThatThrownBy(() -> project(admin, null, List.of(new SortSpec.ByAggregate("contributorCount", "DESC"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("No aggregate 'contributorCount' to sort by: name it in aggregates");
        assertThatThrownBy(() -> project(admin, Map.of("count", new LinkCountSpec("suppliers", null)), null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("No link 'suppliers' on " + PRODUCT);
        assertThatThrownBy(() -> project(admin, Map.of("count", new LinkCountSpec(TO_CONTRIBUTORS, new StateValuePredicate("Lifecycle", "Draft"))), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("STATE_VALUE tests an item, not a link");
        assertThatThrownBy(() -> project(admin, null, List.of(new SortSpec.BySystem("colour", "ASC")))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Not a field every item has: colour");
    }

    /** This test's products, with these aggregates, in this order, as the principal sees them. */
    private List<ProjectedItem> project(NtrlocPrincipal principal, Map<String, AggregateSpec> aggregates, List<SortSpec> sort) {
        Predicate tagged = new PropertyValuePredicate("color", Operator.EQUALS, tag);
        return itemReadService.project(new CollectionProjectionSpec(PRODUCT, null, sort, tagged, null, null, null, null, null, Map.of(), null, null,
                null, null, null, null, aggregates), "http://binary", principal).items();
    }

    private static Predicate name(String name) {
        return new PropertyValuePredicate("name", Operator.EQUALS, name);
    }

    private static Predicate role(String role) {
        return new PropertyValuePredicate("role", Operator.EQUALS, role);
    }

    private UUID product(String name) {
        return create(fixture.productTypeId(), Map.of(fixture.namePropertyId(), name, fixture.colorPropertyId(), tag));
    }

    private UUID contributor(String name) {
        return create(fixture.contributorTypeId(), Map.of(fixture.contributorNamePropertyId(), name));
    }

    private UUID create(UUID itemTypeId, Map<UUID, Object> properties) {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, itemTypeId, properties, Map.of(), Set.of())), txn, admin.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    private void link(UUID product, UUID contributor, String role) {
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkCreateEntry(UUID.randomUUID(), fixture.linkTypeId(),
                new ItemLinkEndpoint(fixture.productPerspectiveId(), product),
                new ItemLinkEndpoint(fixture.contributorPerspectiveId(), contributor),
                Map.of(fixture.rolePropertyId(), role))), txn, admin.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
    }

    /** A user who can see both types, and no items until granted. */
    private NtrlocPrincipal newUser() {
        var user = userStore.createUser("Restricted", "lcs-" + UUID.randomUUID() + "@example.com", false);
        UUID everyone = defaultUserGroupInitializer.getDefaultUserGroupId();
        userGroupStore.addUserToUserGroup(user.id(), everyone);
        roles.typeVisibleTo(fixture.productTypeId(), "USER", user.id());
        roles.typeVisibleTo(fixture.contributorTypeId(), "USER", user.id());
        return TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(everyone), false);
    }

    private void grantItemRead(UUID itemId, UUID typeId, NtrlocPrincipal principal, UUID... properties) {
        var category = categoryStore.createCategory("lcs-" + UUID.randomUUID(), "test fixture", "ITEM_TYPE", typeId);
        categoryAssignmentService.addItemCategory(itemId, category.id(), admin, "test reason");
        roles.viewer(typeId).categories(category.id()).properties(properties).grantToUser(principal.id());
    }

    /** link:read (and its role property) through the product's own category, for the way it sees its contributors. */
    private void grantLinkRead(UUID product, NtrlocPrincipal principal) {
        var category = categoryStore.createCategory("lcs-" + UUID.randomUUID(), "test fixture", "ITEM_TYPE", fixture.productTypeId());
        categoryAssignmentService.addItemCategory(product, category.id(), admin, "test reason");
        roles.viewer(fixture.productTypeId()).categories(category.id()).link(fixture.productPerspectiveId(), false, false, fixture.rolePropertyId())
                .grantToUser(principal.id());
    }
}
