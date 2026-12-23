/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemMutationResult;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationValidationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.Condition;
import org.ntrloc.graph.configuration.access.lang.End;
import org.ntrloc.graph.configuration.access.lang.Gate;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import org.ntrloc.graph.configuration.access.lang.Route;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.Start;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;
import org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStore;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.configuration.access.role.RoleStoreReader;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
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
import org.ntrloc.graph.inventory.item.mutation.lang.MutationValidationResponse.Requirement;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationValidationResponse.Subject;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationValidationResponse.Way;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Guided assembly of a mutation request (notes §50), on the Cover example: a Cover needs exactly one Product, and
// the Cover author's role links Covers only to Trade Products. A Product's owner (Trade or Education) decides its
// category. The author may create Products of either owner. /api/mutation/validate says, at each step, what's
// still needed -- down to which property to set, on which item, to what.
class GuidedAssemblyIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private TestRoles roles;

    @Autowired
    private RoleStoreReader roleReader;

    @Autowired
    private CategoryDecisionPipelineStore pipelines;

    @Autowired
    private RegisterStoreReader register;

    @Autowired
    private UserStore userStore;

    private String cover;
    private String product;
    private String tradeName;
    private UUID tradeProduct;
    private UUID educationProduct;
    private NtrlocPrincipal author;
    private NtrlocPrincipal admin;

    @BeforeEach
    void coversAndProducts() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        cover = "Cover" + suffix;
        product = "Product" + suffix;
        schemaService.applyMutations(List.of(
                new CreateItemDefinitionMutation(cover, "d", List.of(), null, false, null),
                new CreateItemDefinitionMutation(product, "d", List.of(new CreatePropertyDefinitionMutation("owner", "d", PropertyType.STRING,
                        PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false)), null, false, null)));
        UUID coverTypeId = type(cover).id();
        UUID productTypeId = type(product).id();
        UUID owner = type(product).properties().getFirst().id();
        schemaService.applyMutations(List.of(
                new CreateControlledListMutation("units", "Units " + suffix, PropertyType.STRING,
                        List.of(new CreateControlledListMutation.Entry("Trade", null), new CreateControlledListMutation.Entry("Education", null))),
                new SetPropertyControlledListMutation(owner, new NewControlledListReference("units")),
                new CreateLinkDefinitionMutation(List.of(), List.of(
                        new CreatePerspectiveDefinitionMutation(coverTypeId, "product", "d", 1, 1),
                        new CreatePerspectiveDefinitionMutation(productTypeId, "cover", "d", 0, 1)), List.of())));
        UUID productList = type(cover).links().get("product").getFirst().id();

        tradeProduct = roles.category(productTypeId);
        educationProduct = roles.category(productTypeId);
        tradeName = schemaCategoryName(tradeProduct);
        ownerDecides(productTypeId, owner, Map.of("Trade", tradeProduct, "Education", educationProduct));

        var adminUser = userStore.createUser("Admin", "ga-admin-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(adminUser.id(), "Admin", adminUser.email(), Set.of(), true);
        var authorUser = userStore.createUser("Author", "ga-" + UUID.randomUUID() + "@example.com", false);
        author = TestPrincipals.of(authorUser.id(), "Author", authorUser.email(), Set.of(), false);
        roles.creator(coverTypeId).link(productList, false, false, Set.of(tradeProduct)).grantToUser(author.id());
        roles.creator(productTypeId).allowedValues(owner, "Trade").grantToUser(author.id());
        roles.creator(productTypeId).allowedValues(owner, "Education").grantToUser(author.id());
    }

    @Test
    void aCoverAlone_needsAProduct_anExistingTradeProduct_orANewOneOwnedByTrade() {
        MutationValidationResponse validation = validate(author, coverItem());

        assertThat(validation.ready()).isFalse();
        Requirement needsProduct = only(validation);
        assertThat(needsProduct.subject()).isEqualTo(Subject.link("$cover", cover, "product"));
        assertThat(needsProduct.predicate()).containsEntry("type", "LINK_COUNT").containsEntry("min", 1).containsEntry("max", 1);
        assertThat(needsProduct.current()).isEqualTo(0);

        Way existing = needsProduct.ways().get(0);
        assertThat(existing.kind()).isEqualTo("EXISTING");
        assertThat(existing.filter()).containsEntry("type", "IN_CATEGORY").containsEntry("categories", Set.of(tradeName));
        Way created = needsProduct.ways().get(1);
        assertThat(created.kind()).isEqualTo("NEW");
        assertThat(created.steps()).singleElement().satisfies(step -> {
            assertThat(step.subject()).isEqualTo(Subject.property("$new", product, "owner"));
            assertThat(step.predicate()).containsEntry("type", "STRING_EQUALS").containsEntry("value", "Trade");
        });
    }

    @Test
    void aProductAlone_withNoOwner_isOfferedTheOwnersItsRolesAllow() {
        Requirement owner = only(validate(author, productItem(Map.of())));

        assertThat(owner.subject()).isEqualTo(Subject.property("$product", product, "owner"));
        assertThat(owner.predicate()).containsEntry("type", "ONE_OF");
        assertThat(owner.predicate()).containsEntry("values", List.of("Trade", "Education"));
    }

    @Test
    void aNewBlankProduct_isToldToSetItsOwnerToTrade() {
        Requirement owner = only(validate(author, coverItem(), productItem(Map.of()), coverToProduct()));

        assertThat(owner.subject()).isEqualTo(Subject.property("$product", product, "owner"));
        assertThat(owner.predicate()).containsEntry("type", "STRING_EQUALS").containsEntry("value", "Trade");
        assertThat(owner.current()).isNull();
        assertThat(owner.because()).anyMatch(b -> b.contains("only to items in '" + tradeName + "'"));
    }

    @Test
    void anEducationProduct_isToldToChangeItsOwnerToTrade() {
        Requirement owner = only(validate(author, coverItem(), productItem(Map.of("owner", "Education")), coverToProduct()));

        assertThat(owner.subject()).isEqualTo(Subject.property("$product", product, "owner"));
        assertThat(owner.predicate()).containsEntry("value", "Trade");
        assertThat(owner.current()).isEqualTo("Education");
    }

    // The new Product's category is decided in the request as the write will decide it, so the Cover's role is
    // satisfied by a Product created alongside it.
    @Test
    void aTradeProduct_makesTheRequestReady_andItExecutes() {
        Object[] parts = {coverItem(), productItem(Map.of("owner", "Trade")), coverToProduct()};
        MutationValidationResponse validation = validate(author, parts);
        assertThat(validation.ready()).isTrue();
        assertThat(validation.requirements()).isEmpty();
        assertThat(validation.problems()).isEmpty();

        MutationResponse response = processor.process(request(parts), author);
        UUID productId = response.items().stream().filter(r -> "product".equals(r.refId())).findFirst().orElseThrow().itemId();
        assertThat(register.getCategoryIdsForItem(productId)).contains(tradeProduct);
    }

    // When the Cover may link to a Trade or an Education Product, a new Product is one way, its owner either.
    @Test
    void aCoverThatMayLinkToEitherCategory_offersOneNewProduct_ownedByEither() {
        Requirement needsProduct = only(validate(eitherAuthor(), coverItem()));

        assertThat(needsProduct.ways()).extracting(Way::kind).containsExactly("EXISTING", "NEW");
        assertThat(needsProduct.ways().get(1).steps()).singleElement().satisfies(step -> {
            assertThat(step.subject()).isEqualTo(Subject.property("$new", product, "owner"));
            assertThat(step.predicate()).containsEntry("type", "ONE_OF").containsEntry("values", List.of("Trade", "Education"));
        });
    }

    @Test
    void aNewBlankProduct_forACoverThatMayLinkToEither_isAskedForEitherOwner_once() {
        Requirement owner = only(validate(eitherAuthor(), coverItem(), productItem(Map.of()), coverToProduct()));

        assertThat(owner.subject()).isEqualTo(Subject.property("$product", product, "owner"));
        assertThat(owner.predicate()).containsEntry("type", "ONE_OF").containsEntry("values", List.of("Trade", "Education"));
    }

    // Creates Covers linked to Trade or Education Products, and Products of either owner.
    private NtrlocPrincipal eitherAuthor() {
        var user = userStore.createUser("Either", "ga-e-" + UUID.randomUUID() + "@example.com", false);
        NtrlocPrincipal either = TestPrincipals.of(user.id(), "Either", user.email(), Set.of(), false);
        UUID owner = type(product).properties().getFirst().id();
        roles.creator(type(cover).id()).link(type(cover).links().get("product").getFirst().id(), false, false,
                Set.of(tradeProduct, educationProduct)).grantToUser(either.id());
        roles.creator(type(product).id()).allowedValues(owner, "Trade").grantToUser(either.id());
        roles.creator(type(product).id()).allowedValues(owner, "Education").grantToUser(either.id());
        return either;
    }

    // --- Warnings: what the user won't see once it's saved (roles plan E.1, E.2) ---
    // (No role here reads Covers, so a new Cover is always warned about too; these look at the Product.)

    @Test
    void creatingAProductNoneOfYourRolesSee_isReady_butWarned_withTheLinkToItToo() {
        MutationValidationResponse validation = validate(author, coverItem(), productItem(Map.of("owner", "Trade")), coverToProduct());

        assertThat(validation.ready()).isTrue();
        Requirement unseen = warningOn("$product", validation);
        assertThat(unseen.predicate()).containsEntry("type", "READABLE");
        assertThat(unseen.because()).anyMatch(b -> b.contains("'" + tradeName + "'"));
        assertThat(unseen.because()).contains("nor its 'cover' link");
        assertThat(unseen.ways()).isEmpty();
    }

    @Test
    void withAViewerRoleOnTradeProducts_anEducationProductIsWarned_andToldWhatWouldKeepItInSight() {
        NtrlocPrincipal either = eitherAuthor();
        roles.viewer(type(product).id()).categories(tradeProduct).grantToUser(either.id());

        Requirement unseen = warningOn("$product", validate(either, coverItem(), productItem(Map.of("owner", "Education")), coverToProduct()));

        assertThat(unseen.ways()).singleElement().satisfies(way -> assertThat(way.steps()).singleElement().satisfies(step -> {
            assertThat(step.subject()).isEqualTo(Subject.property("$product", product, "owner"));
            assertThat(step.predicate()).containsEntry("type", "STRING_EQUALS").containsEntry("value", "Trade");
        }));
        assertThat(warningsOn("$product", validate(either, coverItem(), productItem(Map.of("owner", "Trade")), coverToProduct()))).isEmpty();
    }

    // Whether it'll be seen depends on the owner, which isn't chosen yet: nothing to warn about until it is.
    @Test
    void aBlankProduct_thatCouldStillBeSeen_isntWarnedYet() {
        NtrlocPrincipal either = eitherAuthor();
        roles.viewer(type(product).id()).categories(tradeProduct).grantToUser(either.id());

        assertThat(warningsOn("$product", validate(either, coverItem(), productItem(Map.of()), coverToProduct()))).isEmpty();
    }

    @Test
    void anEditThatTakesAProductOutOfSight_isWarned() {
        Object[] tradeProductAndCover = {coverItem(), productItem(Map.of("owner", "Trade")), coverToProduct()};
        UUID productId = processor.process(request(tradeProductAndCover), admin).items().stream()
                .filter(r -> "product".equals(r.refId())).findFirst().orElseThrow().itemId();
        var user = userStore.createUser("Trade editor", "ga-t-" + UUID.randomUUID() + "@example.com", false);
        NtrlocPrincipal tradeEditor = TestPrincipals.of(user.id(), "Trade editor", user.email(), Set.of(), false);
        roles.editor(type(product).id()).categories(tradeProduct).properties(type(product).properties().getFirst().id())
                .grantToUser(tradeEditor.id());

        MutationValidationResponse validation = validate(tradeEditor, new ItemUpdateMutation(productId, Map.of("owner", "Education")));

        assertThat(validation.ready()).isTrue();
        Requirement unseen = onlyWarning(validation);
        assertThat(unseen.subject()).isEqualTo(Subject.item(productId.toString(), product));
        assertThat(unseen.because()).singleElement().asString()
                .contains("leave '" + tradeName + "'").contains("'" + schemaCategoryName(educationProduct) + "'");
        assertThat(validate(tradeEditor, new ItemUpdateMutation(productId, Map.of("owner", "Trade"))).warnings()).isEmpty();
    }

    // --- Edits and deletes (roles plan E.3) ---

    @Test
    void anEditOutsideTheRolesAllowedValues_isToldWhichValuesItAllows() {
        UUID productId = tradeProductWithCover().product();
        NtrlocPrincipal tradeEditor = person("Trade editor");
        roles.editor(type(product).id()).categories(tradeProduct).allowedValues(ownerId(), "Trade").grantToUser(tradeEditor.id());

        Requirement owner = only(validate(tradeEditor, new ItemUpdateMutation(productId, Map.of("owner", "Education"))));

        assertThat(owner.subject()).isEqualTo(Subject.property(productId.toString(), product, "owner"));
        assertThat(owner.predicate()).containsEntry("type", "ONE_OF");
        assertThat(owner.current()).isEqualTo("Education");
    }

    @Test
    void anEditOfAPropertyTheRoleDoesntEdit_isToldToLeaveItAsItWas() {
        UUID productId = tradeProductWithCover().product();
        NtrlocPrincipal tradeEditor = person("Trade editor");
        roles.editor(type(product).id()).categories(tradeProduct).grantToUser(tradeEditor.id());

        Requirement owner = only(validate(tradeEditor, new ItemUpdateMutation(productId, Map.of("owner", "Education"))));

        assertThat(owner.subject()).isEqualTo(Subject.property(productId.toString(), product, "owner"));
        assertThat(owner.predicate()).containsEntry("type", "UNCHANGED");
    }

    // The Cover needs its one Product: deleting the Product is offered with its ways out -- link the Cover another,
    // or delete it too -- and deleting both is ready.
    @Test
    void deletingAProductACoverNeeds_offersLinkingAnother_orDeletingTheCoverToo() {
        CoverAndProduct made = tradeProductWithCover();

        Requirement needsProduct = only(validate(admin, new ItemDeleteMutation(made.product())));

        assertThat(needsProduct.subject()).isEqualTo(Subject.link(made.cover().toString(), cover, "product"));
        assertThat(needsProduct.current()).isEqualTo(0);
        assertThat(needsProduct.ways()).extracting(Way::kind).containsExactly("EXISTING", "DELETE");
        assertThat(validate(admin, new ItemDeleteMutation(made.product()), new ItemDeleteMutation(made.cover())).ready()).isTrue();
    }

    // No role here sees Covers: the blocker can't be shown, so there's nothing to offer.
    @Test
    void deletingAProductACoverYouCantSeeNeeds_isAProblem_notARequirement() {
        CoverAndProduct made = tradeProductWithCover();
        NtrlocPrincipal deleter = person("Deleter");
        roles.editor(type(product).id()).categories(tradeProduct).deletes().grantToUser(deleter.id());

        MutationValidationResponse validation = validate(deleter, new ItemDeleteMutation(made.product()));

        assertThat(validation.ready()).isFalse();
        assertThat(validation.requirements()).isEmpty();
        assertThat(validation.problems()).singleElement()
                .satisfies(p -> assertThat(p.message()).contains("you can't see needs it").contains("'product'"));
    }

    private record CoverAndProduct(UUID cover, UUID product) {}

    private CoverAndProduct tradeProductWithCover() {
        var items = processor.process(request(coverItem(), productItem(Map.of("owner", "Trade")), coverToProduct()), admin).items();
        return new CoverAndProduct(idOf(items, "cover"), idOf(items, "product"));
    }

    private static UUID idOf(List<ItemMutationResult> items, String refId) {
        return items.stream().filter(r -> refId.equals(r.refId())).findFirst().orElseThrow().itemId();
    }

    private NtrlocPrincipal person(String name) {
        var user = userStore.createUser(name, "ga-p-" + UUID.randomUUID() + "@example.com", false);
        return TestPrincipals.of(user.id(), name, user.email(), Set.of(), false);
    }

    private UUID ownerId() {
        return type(product).properties().getFirst().id();
    }

    private static Requirement onlyWarning(MutationValidationResponse validation) {
        assertThat(validation.warnings()).hasSize(1);
        return validation.warnings().getFirst();
    }

    private Requirement warningOn(String item, MutationValidationResponse validation) {
        List<Requirement> warnings = warningsOn(item, validation);
        assertThat(warnings).hasSize(1);
        return warnings.getFirst();
    }

    private List<Requirement> warningsOn(String item, MutationValidationResponse validation) {
        return validation.warnings().stream().filter(w -> w.subject().item().equals(item)).toList();
    }

    @Test
    void withoutARoleToCreateProducts_onlyAnExistingOneIsOffered() {
        Role coverOnly = roleReader.getHeldRoles(author.id(), Set.of(), type(cover).id(), Role.Kind.CREATOR).getFirst();
        var other = userStore.createUser("Covers only", "ga-c-" + UUID.randomUUID() + "@example.com", false);
        NtrlocPrincipal coversOnly = TestPrincipals.of(other.id(), "Covers only", other.email(), Set.of(), false);
        roles.creator(type(cover).id()).link(coverOnly.links().getFirst()).grantToUser(coversOnly.id());

        assertThat(only(validate(coversOnly, coverItem())).ways()).extracting(Way::kind).containsExactly("EXISTING");
    }

    @Test
    void anAdmin_isLimitedOnlyByTheSchema() {
        Requirement needsProduct = only(validate(admin, coverItem()));

        assertThat(needsProduct.ways()).extracting(Way::kind).containsExactly("EXISTING", "NEW");
        assertThat(needsProduct.ways().getFirst().filter()).isNull();
        assertThat(needsProduct.ways().get(1).steps()).isEmpty();
    }

    // --- The request, part by part ---

    private ItemCreateMutation coverItem() {
        return new ItemCreateMutation("cover", cover, Map.of());
    }

    private ItemCreateMutation productItem(Map<String, Object> properties) {
        return new ItemCreateMutation("product", product, properties);
    }

    private static ItemLinkCreateMutation coverToProduct() {
        return new ItemLinkCreateMutation(new NewItemReference("cover"), "product", new NewItemReference("product"), Map.of());
    }

    private MutationValidationResponse validate(NtrlocPrincipal principal, Object... parts) {
        return processor.validate(request(parts), principal);
    }

    private static MutationRequest request(Object... parts) {
        List<ItemMutation> items = new ArrayList<>();
        List<ItemLinkMutation> links = new ArrayList<>();
        for (Object part : parts) {
            if (part instanceof ItemMutation item) items.add(item);
            else links.add((ItemLinkMutation) part);
        }
        return new MutationRequest(items, links);
    }

    private static Requirement only(MutationValidationResponse validation) {
        assertThat(validation.problems()).isEmpty();
        assertThat(validation.requirements()).hasSize(1);
        return validation.requirements().getFirst();
    }

    // --- Setup ---

    private AdminItemDefinitionView type(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }

    @Autowired
    private org.ntrloc.graph.configuration.access.category.CategoryStoreReader categories;

    private String schemaCategoryName(UUID id) {
        return categories.getCategoryNames(Set.of(id)).get(id);
    }

    // The Product pipeline: owner = Trade adds Trade Product; owner = Education adds Education Product.
    private void ownerDecides(UUID productTypeId, UUID owner, Map<String, UUID> categoryByOwner) {
        List<Condition> conditions = new ArrayList<>();
        List<AddCategories> adds = new ArrayList<>();
        categoryByOwner.forEach((value, category) -> {
            Condition condition = new Condition(UUID.randomUUID(), new StepToProperty(owner, false, new Self()),
                    new StringEqualsPredicate(null, value));
            conditions.add(condition);
            adds.add(new AddCategories(UUID.randomUUID(), Gate.of(condition.id()), List.of(category)));
        });
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        List<Route> routes = new ArrayList<>();
        UUID previous = start.id();
        for (AddCategories add : adds) {
            routes.add(new Route(previous, List.of(add.id())));
            previous = add.id();
        }
        routes.add(new Route(previous, List.of(end.id())));
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.copyOf(conditions), List.copyOf(adds), start, end, routes);
        var existing = pipelines.findByItemTypeId(productTypeId).orElseThrow();
        pipelines.updatePipeline(existing.id(), pipeline, new PipelineLayout(Map.of(), Map.of()));
    }
}
