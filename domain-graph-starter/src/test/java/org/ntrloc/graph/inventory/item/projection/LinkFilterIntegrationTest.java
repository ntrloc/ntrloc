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
import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.lang.AndPredicate;
import org.ntrloc.graph.inventory.lang.LinkPredicate;
import org.ntrloc.graph.inventory.lang.LinkedItemPredicate;
import org.ntrloc.graph.inventory.lang.NotPredicate;
import org.ntrloc.graph.inventory.lang.Operator;
import org.ntrloc.graph.inventory.lang.OrPredicate;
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
 * Search filters through links (LINK): inside one, the subject is the link (its own properties), and LINKED_ITEM moves
 * on to the item at its far end; everything in one LINK holds for the same link. Only links the caller may see count.
 * Products are tagged by colour, one tag per test; the fixture's product sees its contributors through "products", a
 * contributor its products through "contributors".
 */
class LinkFilterIntegrationTest extends AbstractIntegrationTest {

    private static final String PRODUCT = "CoordinatorTestProduct";
    private static final String TO_CONTRIBUTORS = "products";
    private static final String TO_PRODUCTS = "contributors";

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
        var user = userStore.createUser("Root", "lf-root-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        tag = UUID.randomUUID().toString();
    }

    @Test
    void aLinkedItemsProperty_findsTheItemsLinkedToOneWithIt() {
        UUID withAda = product("With Ada");
        link(withAda, contributor("Ada"), "Author");
        link(product("With Bo"), contributor("Bo"), "Author");

        assertThat(names(admin, contributorNamed("Ada"))).containsExactly("With Ada");
    }

    @Test
    void aLinksOwnProperty_findsTheItemsWithSuchALink() {
        link(product("Translated"), contributor("Ada"), "Translator");
        link(product("Written"), contributor("Bo"), "Author");

        assertThat(names(admin, link(TO_CONTRIBUTORS, role("Translator")))).containsExactly("Translated");
    }

    @Test
    void everythingInOneLink_holdsForTheSameLink_whileTwoLinksMayBeDifferentOnes() {
        UUID split = product("Ada writes, Bo translates");
        link(split, contributor("Ada"), "Author");
        link(split, contributor("Bo"), "Translator");
        link(product("Ada translates"), contributor("Ada"), "Translator");

        Predicate oneLink = link(TO_CONTRIBUTORS, new AndPredicate(List.of(role("Translator"), new LinkedItemPredicate(name("Ada")))));
        Predicate twoLinks = new AndPredicate(List.of(link(TO_CONTRIBUTORS, role("Translator")), contributorNamed("Ada")));

        assertThat(names(admin, oneLink)).containsExactly("Ada translates");
        assertThat(names(admin, twoLinks)).containsExactlyInAnyOrder("Ada writes, Bo translates", "Ada translates");
    }

    @Test
    void insideALink_factsCombine_asAnyFilterDoes() {
        link(product("Translated"), contributor("Bo"), "Translator");
        link(product("By Ada"), contributor("Ada"), "Author");
        link(product("By Cy"), contributor("Cy"), "Author");

        Predicate translatedOrByAda = link(TO_CONTRIBUTORS, new OrPredicate(List.of(role("Translator"), new LinkedItemPredicate(name("Ada")))));

        assertThat(names(admin, translatedOrByAda)).containsExactlyInAnyOrder("Translated", "By Ada");
    }

    @Test
    void aLinkWithNoPredicate_isAnyLink_andNotSaysThereIsNone() {
        link(product("Linked"), contributor("Ada"), "Author");
        product("Alone");

        assertThat(names(admin, new LinkPredicate(TO_CONTRIBUTORS, null))).containsExactly("Linked");
        assertThat(names(admin, new NotPredicate(new LinkPredicate(TO_CONTRIBUTORS, null)))).containsExactly("Alone");
    }

    @Test
    void aLinkedItem_canBeTestedThroughItsOwnLinks() {
        UUID ada = contributor("Ada");
        link(product("First"), ada, "Author");
        link(product("Second"), ada, "Author");
        link(product("Third"), contributor("Bo"), "Author");

        // Products with a contributor who also contributed to "Second".
        Predicate sharesAContributorWithSecond = link(TO_CONTRIBUTORS, new LinkedItemPredicate(link(TO_PRODUCTS, new LinkedItemPredicate(name("Second")))));

        assertThat(names(admin, sharesAContributorWithSecond)).containsExactlyInAnyOrder("First", "Second");
    }

    @Test
    void aUser_matchesOnlyThroughLinksTheyMaySee() {
        UUID product = product("Visible product");
        UUID ada = contributor("Ada");
        link(product, ada, "Author");
        var user = newUser();
        grantItemRead(product, fixture.productTypeId(), user, fixture.colorPropertyId(), fixture.namePropertyId());
        // Contributors' names are readable to them, on another contributor; Ada herself isn't.
        grantItemRead(contributor("Cy"), fixture.contributorTypeId(), user, fixture.contributorNamePropertyId());

        assertThat(names(user, contributorNamed("Ada"))).as("the contributor itself is hidden").isEmpty();

        grantItemRead(ada, fixture.contributorTypeId(), user, fixture.contributorNamePropertyId());
        assertThat(names(user, contributorNamed("Ada"))).as("the link isn't readable").isEmpty();

        grantLinkRead(product, user);
        assertThat(names(user, contributorNamed("Ada"))).containsExactly("Visible product");
    }

    @Test
    void aUser_mayNotFilterOnPropertiesTheyCantRead() {
        var user = newUser();
        grantItemRead(product("Any"), fixture.productTypeId(), user, fixture.colorPropertyId());

        assertThatThrownBy(() -> names(user, contributorNamed("Ada"))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Not permitted to filter, sort, or facet on property: name");
        assertThatThrownBy(() -> names(user, link(TO_CONTRIBUTORS, role("Author")))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Not permitted to filter on link property: role");
    }

    @Test
    void eachPredicate_isForItsOwnSubject() {
        assertThatThrownBy(() -> names(admin, new LinkedItemPredicate(name("Ada")))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("LINKED_ITEM only inside a LINK");
        assertThatThrownBy(() -> names(admin, link(TO_CONTRIBUTORS, new StateValuePredicate("Lifecycle", "Draft"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("STATE_VALUE tests an item, not a link");
        assertThatThrownBy(() -> names(admin, link(TO_CONTRIBUTORS, link(TO_PRODUCTS, null))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("LINK tests an item, not a link");
        assertThatThrownBy(() -> names(admin, new LinkPredicate("suppliers", null))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("No link 'suppliers' on " + PRODUCT);
    }

    /** The names of this test's products that pass the filter, as the principal sees them. */
    private List<String> names(NtrlocPrincipal principal, Predicate filter) {
        Predicate tagged = new AndPredicate(List.of(new PropertyValuePredicate("color", Operator.EQUALS, tag), filter));
        return itemReadService.project(new CollectionProjectionSpec(PRODUCT, "name", "ASC", tagged), "http://binary", principal).items().stream()
                .map(ProjectedItem::displayLabel).toList();
    }

    private static Predicate contributorNamed(String name) {
        return link(TO_CONTRIBUTORS, new LinkedItemPredicate(name(name)));
    }

    private static LinkPredicate link(String link, Predicate predicate) {
        return new LinkPredicate(link, predicate);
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
        var user = userStore.createUser("Restricted", "lf-" + UUID.randomUUID() + "@example.com", false);
        UUID everyone = defaultUserGroupInitializer.getDefaultUserGroupId();
        userGroupStore.addUserToUserGroup(user.id(), everyone);
        roles.typeVisibleTo(fixture.productTypeId(), "USER", user.id());
        roles.typeVisibleTo(fixture.contributorTypeId(), "USER", user.id());
        return TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(everyone), false);
    }

    private void grantItemRead(UUID itemId, UUID typeId, NtrlocPrincipal principal, UUID... properties) {
        var category = categoryStore.createCategory("lf-" + UUID.randomUUID(), "test fixture", "ITEM_TYPE", typeId);
        categoryAssignmentService.addItemCategory(itemId, category.id(), admin, "test reason");
        roles.viewer(typeId).categories(category.id()).properties(properties).grantToUser(principal.id());
    }

    /** link:read (and its role property) through the product's own category, for the way it sees its contributors. */
    private void grantLinkRead(UUID product, NtrlocPrincipal principal) {
        var category = categoryStore.createCategory("lf-" + UUID.randomUUID(), "test fixture", "ITEM_TYPE", fixture.productTypeId());
        categoryAssignmentService.addItemCategory(product, category.id(), admin, "test reason");
        roles.viewer(fixture.productTypeId()).categories(category.id()).link(fixture.productPerspectiveId(), false, false, fixture.rolePropertyId())
                .grantToUser(principal.id());
    }
}
