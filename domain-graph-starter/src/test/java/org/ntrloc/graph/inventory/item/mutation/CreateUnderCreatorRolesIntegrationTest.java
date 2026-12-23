/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateControlledListMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.NewControlledListReference;
import org.ntrloc.graph.configuration.schema.mutation.SetPropertyControlledListMutation;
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

// Creates checked against creator roles (docs/ntrloc-roles-plan.md B.2), on the Cover example (notes §35.1,
// §37.4): a Cover must link to exactly one Product, and that link has a required "active" property. Before
// roles, a non-admin couldn't create a Cover at all -- the new Cover had no categories to grant the link under.
class CreateUnderCreatorRolesIntegrationTest extends AbstractIntegrationTest {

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

    private String cover;
    private String product;
    private UUID coverTypeId;
    private UUID productTypeId;
    private UUID title;
    private UUID medium;
    private UUID note;
    private UUID productPerspective;
    private UUID relatedPerspective;
    private UUID remark;
    private UUID tradeOfficial;
    private UUID tradeProduct;
    private NtrlocPrincipal admin;
    private NtrlocPrincipal author;

    @BeforeEach
    void coversAndProducts() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        cover = "Cover" + suffix;
        product = "Product" + suffix;
        schemaService.applyMutations(List.of(
                new CreateItemDefinitionMutation(cover, "d", List.of(optional("title"), optional("medium"), optional("note")), null, false, null),
                new CreateItemDefinitionMutation(product, "d", List.of(optional("name")), null, false, null)));
        coverTypeId = type(cover).id();
        productTypeId = type(product).id();
        title = propertyOf(cover, "title");
        medium = propertyOf(cover, "medium");
        note = propertyOf(cover, "note");
        schemaService.applyMutations(List.of(
                new CreateControlledListMutation("media", "Media " + suffix, PropertyType.STRING,
                        List.of(new CreateControlledListMutation.Entry("PRINT", null), new CreateControlledListMutation.Entry("DIGITAL", null))),
                new SetPropertyControlledListMutation(medium, new NewControlledListReference("media")),
                new CreateLinkDefinitionMutation(List.of(
                        new CreatePropertyDefinitionMutation("active", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false),
                        optional("remark")), List.of(
                        new CreatePerspectiveDefinitionMutation(coverTypeId, "product", "d", 1, 1),
                        new CreatePerspectiveDefinitionMutation(productTypeId, "cover", "d", 0, 1))),
                new CreateLinkDefinitionMutation(List.of(), List.of(
                        new CreatePerspectiveDefinitionMutation(coverTypeId, "related", "d", 0, null),
                        new CreatePerspectiveDefinitionMutation(productTypeId, "relatedCovers", "d", 0, null)))));
        productPerspective = type(cover).links().get("product").getFirst().id();
        relatedPerspective = type(cover).links().get("related").getFirst().id();
        UUID coverLink = type(cover).links().get("product").getFirst().linkId();
        remark = schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(coverLink))
                .flatMap(l -> l.properties().stream()).filter(p -> p.name().equals("remark")).findFirst().orElseThrow().id();

        var adminUser = userStore.createUser("Admin", "cucr-admin-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(adminUser.id(), "Admin", adminUser.email(), Set.of(), true);
        var authorUser = userStore.createUser("Cover author", "cucr-" + UUID.randomUUID() + "@example.com", false);
        author = TestPrincipals.of(authorUser.id(), "Cover author", authorUser.email(), Set.of(), false);

        tradeOfficial = roles.category(productTypeId);
        tradeProduct = productIn(tradeOfficial);
        // The author can see Trade Official products (writing requires reading; notes §36).
        roles.viewer(productTypeId).categories(tradeOfficial).grantToUser(author.id());
    }

    private static CreatePropertyDefinitionMutation optional(String name) {
        return new CreatePropertyDefinitionMutation(name, "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false);
    }

    private AdminItemDefinitionView type(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }

    private UUID propertyOf(String typeName, String property) {
        return type(typeName).properties().stream().filter(p -> p.name().equals(property)).findFirst().orElseThrow().id();
    }

    private UUID productIn(UUID category) {
        UUID id = processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, product, Map.of("name", "P"))), List.of()), admin)
                .items().getFirst().itemId();
        if (category != null) categoryAssignment.addItemCategory(id, category, admin, "test");
        return id;
    }

    // A Cover with its required link to `productId`, plus whatever else is given.
    private MutationResponse createCover(Map<String, Object> coverProperties, UUID productId, Map<String, Object> linkProperties,
                                         ItemLinkCreateMutation... more) {
        List<ItemLinkMutation> links = new java.util.ArrayList<>(List.of(new ItemLinkCreateMutation(
                new NewItemReference("c"), "product", new ExistingItemReference(productId), linkProperties)));
        links.addAll(List.of(more));
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation("c", cover, coverProperties)), links), author);
    }

    private static void refused(Runnable create, String reason) {
        assertThatThrownBy(create::run).isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().contains("Not permitted to create this item") && err.message().contains(reason)));
    }

    private TestRoles.Builder coverAuthors() {
        return roles.creator(coverTypeId).link(productPerspective, false, false, Set.of(tradeOfficial));
    }

    @Test
    void aCoverWithItsRequiredProductLink_isCreated_underACreatorRole() {
        coverAuthors().grantToUser(author.id());

        MutationResponse response = createCover(Map.of(), tradeProduct, Map.of("active", "yes"));

        assertThat(response.items()).hasSize(1);
        assertThat(response.itemLinks()).hasSize(1);
    }

    @Test
    void aProductOutsideTheRolesCategories_isRefused() {
        coverAuthors().grantToUser(author.id());
        UUID otherCategory = roles.category(productTypeId);
        roles.viewer(productTypeId).categories(otherCategory).grantToUser(author.id());
        UUID educationProduct = productIn(otherCategory);

        refused(() -> createCover(Map.of(), educationProduct, Map.of("active", "yes")), "isn't in a category this role links to");
    }

    @Test
    void aProductTheAuthorCantSee_isRefused() {
        roles.creator(coverTypeId).grantToUser(author.id()); // the required link is implied; no far categories
        UUID hidden = productIn(null);

        refused(() -> createCover(Map.of(), hidden, Map.of("active", "yes")), "you can't see the item linked through 'product'");
    }

    @Test
    void optionalProperties_mustBeIncluded_andWithinTheAllowedValues() {
        coverAuthors().properties(title).allowedValues(medium, "PRINT").grantToUser(author.id());

        assertThat(createCover(Map.of("title", "T", "medium", "PRINT"), tradeProduct, Map.of("active", "yes")).items()).hasSize(1);
        refused(() -> createCover(Map.of("note", "N"), tradeProduct, Map.of("active", "yes")), "property 'note' can't be set when creating");
        refused(() -> createCover(Map.of("medium", "DIGITAL"), tradeProduct, Map.of("active", "yes")), "property 'medium' must be one of [PRINT]");
    }

    @Test
    void optionalLinks_mustBePermitted() {
        coverAuthors().grantToUser(author.id());
        ItemLinkCreateMutation related = new ItemLinkCreateMutation(new NewItemReference("c"), "related", new ExistingItemReference(tradeProduct), Map.of());

        refused(() -> createCover(Map.of(), tradeProduct, Map.of("active", "yes"), related), "links through 'related' aren't permitted");
    }

    @Test
    void anOptionalLinkProperty_mustBeIncluded() {
        coverAuthors().grantToUser(author.id());

        refused(() -> createCover(Map.of(), tradeProduct, Map.of("active", "yes", "remark", "r")), "'product' link property 'remark'");
    }

    // One role authorizes a create; roles aren't combined property by property (notes §37.3).
    @Test
    void rolesArentCombined() {
        coverAuthors().properties(title).grantToUser(author.id());
        coverAuthors().properties(note).grantToUser(author.id());

        assertThat(createCover(Map.of("title", "T"), tradeProduct, Map.of("active", "yes")).items()).hasSize(1);
        refused(() -> createCover(Map.of("title", "T", "note", "N"), tradeProduct, Map.of("active", "yes")), "none of your roles allows this create on its own");
    }

    @Test
    void withoutACreatorRole_theTypeCantBeCreatedAtAll() {
        assertThatThrownBy(() -> createCover(Map.of(), tradeProduct, Map.of("active", "yes")))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors()).anyMatch(err -> err.message().contains("Not permitted to create items of type")));
    }
}
