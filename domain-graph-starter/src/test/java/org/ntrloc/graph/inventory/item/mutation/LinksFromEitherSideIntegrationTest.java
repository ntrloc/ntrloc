/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.role.Role.RoleLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleProperty;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Links between existing items, changed from either side (docs/ntrloc-roles-plan.md B.4; notes §40.3, the
// Contributor/Product example): one editor role on either end's type, over that end's categories, including
// that end's link list -- with the other end readable and in the role's far categories, where it names any.
class LinksFromEitherSideIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private TestRoles roles;

    @Autowired
    private ManualCategoryAssignmentService categoryAssignment;

    @Autowired
    private UserStore userStore;

    private String contributor;
    private String product;
    private UUID contributorTypeId;
    private UUID productTypeId;
    private UUID contributorProducts; // Contributor's link list
    private UUID productContributors; // Product's link list
    private UUID role; // the link property
    private UUID authors;
    private UUID trade;
    private UUID education;
    private UUID ada;
    private UUID tradeBook;
    private UUID educationBook;
    private NtrlocPrincipal admin;
    private NtrlocPrincipal user;

    @BeforeEach
    void contributorsAndProducts() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        contributor = "Contributor" + suffix;
        product = "Product" + suffix;
        schemaService.applyMutations(List.of(
                new CreateItemDefinitionMutation(contributor, "d", List.of(), null, false, null),
                new CreateItemDefinitionMutation(product, "d", List.of(), null, false, null)));
        contributorTypeId = type(contributor).id();
        productTypeId = type(product).id();
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(
                new CreatePropertyDefinitionMutation("role", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                List.of(new CreatePerspectiveDefinitionMutation(contributorTypeId, "products", "d", 0, null),
                        new CreatePerspectiveDefinitionMutation(productTypeId, "contributors", "d", 0, null)))));
        contributorProducts = type(contributor).links().get("products").getFirst().id();
        productContributors = type(product).links().get("contributors").getFirst().id();
        UUID linkTypeId = type(contributor).links().get("products").getFirst().linkId();
        role = schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(linkTypeId))
                .flatMap(l -> l.properties().stream()).findFirst().orElseThrow().id();

        var adminUser = userStore.createUser("Admin", "lfes-admin-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(adminUser.id(), "Admin", adminUser.email(), Set.of(), true);
        var plainUser = userStore.createUser("User", "lfes-" + UUID.randomUUID() + "@example.com", false);
        user = TestPrincipals.of(plainUser.id(), "User", plainUser.email(), Set.of(), false);

        authors = roles.category(contributorTypeId);
        trade = roles.category(productTypeId);
        education = roles.category(productTypeId);
        ada = item(contributor, authors);
        tradeBook = item(product, trade);
        educationBook = item(product, education);
    }

    private AdminItemDefinitionView type(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }

    private UUID item(String typeName, UUID category) {
        UUID id = processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), admin)
                .items().getFirst().itemId();
        categoryAssignment.addItemCategory(id, category, admin, "test");
        return id;
    }

    private ItemLinkCreateMutation link(UUID productId, Map<String, Object> properties) {
        return new ItemLinkCreateMutation(new ExistingItemReference(ada), "products", new ExistingItemReference(productId), properties);
    }

    private MutationResponse as(NtrlocPrincipal principal, ItemLinkMutation mutation) {
        return processor.process(new MutationRequest(List.of(), List.of(mutation)), principal);
    }

    private UUID linkedByAdmin(UUID productId) {
        return as(admin, link(productId, Map.of())).itemLinks().getFirst().linkId();
    }

    private void refused(ItemLinkMutation mutation, String reason) {
        assertThatThrownBy(() -> as(user, mutation)).isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().startsWith("Not permitted to") && err.message().contains(reason)));
    }

    private void seesProducts(UUID... categories) {
        roles.viewer(productTypeId).categories(categories).grantToUser(user.id());
    }

    private void seesContributors() {
        roles.viewer(contributorTypeId).categories(authors).grantToUser(user.id());
    }

    @Test
    void aContributorEditorAlone_addsAndRemovesLinks_withNoRoleOnTheProductSide() {
        roles.editor(contributorTypeId).categories(authors).link(contributorProducts, true, true).grantToUser(user.id());
        seesProducts(trade);

        UUID linkId = as(user, link(tradeBook, Map.of())).itemLinks().getFirst().linkId();
        assertThat(as(user, new ItemLinkDeleteMutation(linkId)).itemLinks()).extracting(r -> r.operation().name()).containsExactly("DELETE");
    }

    @Test
    void aProductEditorAlone_works_fromTheOtherSide() {
        roles.editor(productTypeId).categories(trade).link(productContributors, true, false).grantToUser(user.id());
        seesContributors();

        assertThat(as(user, link(tradeBook, Map.of())).itemLinks()).hasSize(1);
    }

    @Test
    void theRolesFarCategories_limitWhichProductsItLinksTo() {
        roles.editor(contributorTypeId).categories(authors).link(contributorProducts, true, false, Set.of(trade)).grantToUser(user.id());
        seesProducts(trade, education);

        assertThat(as(user, link(tradeBook, Map.of())).itemLinks()).hasSize(1);
        refused(link(educationBook, Map.of()), "isn't in a category this role links to");
    }

    @Test
    void aProductTheUserCantSee_cantBeLinked() {
        roles.editor(contributorTypeId).categories(authors).link(contributorProducts, true, false).grantToUser(user.id());

        refused(link(tradeBook, Map.of()), "you can't see the item at the other end");
    }

    @Test
    void addingAndRemoving_areSeparateCapabilities() {
        roles.editor(contributorTypeId).categories(authors).link(contributorProducts, false, true).grantToUser(user.id());
        seesProducts(trade);

        refused(link(tradeBook, Map.of()), "this role doesn't add these links");
        assertThat(as(user, new ItemLinkDeleteMutation(linkedByAdmin(tradeBook))).itemLinks()).hasSize(1);
    }

    @Test
    void aLinkProperty_mustBeIncludedInTheRoleThatMakesTheChange() {
        roles.editor(contributorTypeId).categories(authors).link(contributorProducts, true, false).grantToUser(user.id());
        roles.editor(productTypeId).categories(trade).link(productContributors, false, false, role).grantToUser(user.id());
        seesContributors();
        seesProducts(trade);

        // One role adds but doesn't set "role"; the other sets "role" but doesn't add: neither does both.
        refused(link(tradeBook, Map.of("role", "author")), "none of your roles allows this link change on its own");
        UUID linkId = as(user, link(tradeBook, Map.of())).itemLinks().getFirst().linkId();
        assertThat(as(user, new ItemLinkUpdateMutation(linkId, Map.of("role", "author"))).itemLinks()).hasSize(1);
    }

    // An editor may set a link property when adding a link without being able to change it afterwards...
    @Test
    void settingALinkPropertyWhenAdding_doesntAllowChangingItLater() {
        roles.editor(contributorTypeId).categories(authors).link(new RoleLink(contributorProducts, true, false, false, Set.of(),
                List.of(), List.of(RoleProperty.property(role)))).grantToUser(user.id());
        seesProducts(trade);

        UUID linkId = as(user, link(tradeBook, Map.of("role", "author"))).itemLinks().getFirst().linkId();
        refused(new ItemLinkUpdateMutation(linkId, Map.of("role", "editor")), "this role doesn't edit these links");
    }

    // ...and change it on existing links without being able to add any.
    @Test
    void changingALinkProperty_doesntAllowAddingLinks() {
        roles.editor(contributorTypeId).categories(authors).link(new RoleLink(contributorProducts, false, true, false, Set.of(),
                List.of(RoleProperty.property(role)), List.of())).grantToUser(user.id());
        seesProducts(trade);

        refused(link(tradeBook, Map.of()), "this role doesn't add these links");
        assertThat(as(user, new ItemLinkUpdateMutation(linkedByAdmin(tradeBook), Map.of("role", "editor"))).itemLinks()).hasSize(1);
    }

    // The Collection/Photograph case (notes §35.3): if only one side's roles include the link list, the other
    // side can't change membership, however much else it may edit.
    @Test
    void withoutARoleIncludingEitherLinkList_nothingChanges() {
        roles.editor(productTypeId).categories(trade).grantToUser(user.id());
        roles.editor(contributorTypeId).categories(authors).grantToUser(user.id());

        refused(link(tradeBook, Map.of()), "you hold no role that changes these links, on either side");
    }
}
