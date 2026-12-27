/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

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
import org.ntrloc.graph.configuration.access.role.RoleWarnings.Warning;
import org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStore;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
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
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Warnings for the admins setting up roles, on the Cover example: a Cover needs one Product; a Product's owner (Trade
 * or Education) puts it in Trade Product or Education Product. Each test gives people roles and asks what a role lets
 * them reach that they won't see.
 */
class RoleWarningsIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private RoleWarnings roleWarnings;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private TestRoles roles;

    @Autowired
    private CategoryDecisionPipelineStore pipelines;

    @Autowired
    private CategoryStoreReader categories;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    private UUID coverType;
    private UUID productType;
    private UUID productList;
    private UUID owner;
    private UUID tradeProduct;
    private UUID educationProduct;

    @BeforeEach
    void coversAndProducts() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String cover = "Cover" + suffix;
        String product = "Product" + suffix;
        schemaService.applyMutations(List.of(
                new CreateItemDefinitionMutation(cover, "d", List.of(), null, false, null),
                new CreateItemDefinitionMutation(product, "d", List.of(new CreatePropertyDefinitionMutation("owner", "d", PropertyType.STRING,
                        PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false)), null, false, null)));
        coverType = type(cover).id();
        productType = type(product).id();
        owner = type(product).properties().getFirst().id();
        schemaService.applyMutations(List.of(
                new CreateControlledListMutation("units", "Units " + suffix, PropertyType.STRING,
                        List.of(new CreateControlledListMutation.Entry("Trade", null), new CreateControlledListMutation.Entry("Education", null))),
                new SetPropertyControlledListMutation(owner, new NewControlledListReference("units")),
                new CreateLinkDefinitionMutation(List.of(), List.of(
                        new CreatePerspectiveDefinitionMutation(coverType, "product", "d", 1, 1),
                        new CreatePerspectiveDefinitionMutation(productType, "cover", "d", 0, 1)), List.of())));
        productList = type(cover).links().get("product").getFirst().id();
        // Trade and Education Product, decided by the owner below, replace Product's default category.
        categories.getAllCategories().stream().filter(c -> c.scopeId().equals(productType))
                .forEach(c -> categoryStore.deleteCategory(c.id()));
        tradeProduct = roles.category(productType);
        educationProduct = roles.category(productType);
        ownerDecides(Map.of("Trade", tradeProduct, "Education", educationProduct));
    }

    // --- Links to items the holder can't see ---

    @Test
    void aCoverCreator_whoCantSeeEducationProducts_isWarnedAboutLinkingToThem() {
        UUID person = person("Pat");
        Role coverCreator = roles.creator(coverType).link(productList, false, false, Set.of(tradeProduct, educationProduct)).grantToUser(person);
        roles.viewer(productType).categories(tradeProduct).grantToUser(person);

        Warning warning = onlyLinkWarning(coverCreator);

        assertThat(warning.principalName()).isEqualTo("Pat");
        assertThat(warning.message()).contains("through 'product'").contains(name(educationProduct)).doesNotContain(name(tradeProduct));
        assertThat(warning.affected()).containsExactly("Pat");
        assertThat(warning.holders()).isEqualTo(1);
    }

    @Test
    void aCoverCreator_whoSeesBothCategories_isntWarnedAboutTheLink() {
        UUID person = person("Pat");
        Role coverCreator = roles.creator(coverType).link(productList, false, false, Set.of(tradeProduct, educationProduct)).grantToUser(person);
        roles.viewer(productType).categories(tradeProduct, educationProduct).grantToUser(person);

        assertThat(linkWarnings(coverCreator)).isEmpty();
    }

    // The link list names no far categories: any Product will do, so it's whether they see Products at all.
    @Test
    void aCoverCreator_whoSeesNoProductsAtAll_isWarnedAboutTheRequiredLink() {
        UUID person = person("Pat");
        Role coverCreator = roles.creator(coverType).grantToUser(person);

        assertThat(linkWarnings(coverCreator)).singleElement()
                .satisfies(w -> assertThat(w.message()).contains("through 'product'").contains("but none of their roles see any"));
    }

    // A group's members are judged one by one, with every role each holds.
    @Test
    void forAGroup_onlyTheMembersWhoCantSee_areNamed() {
        var group = userGroupStore.createUserGroup("Cover makers " + UUID.randomUUID());
        UUID sees = person("Sam");
        UUID doesnt = person("Pat");
        userGroupStore.addUserToUserGroup(sees, group.id());
        userGroupStore.addUserToUserGroup(doesnt, group.id());
        Role coverCreator = roles.creator(coverType).link(productList, false, false, Set.of(educationProduct)).grantToGroup(group.id());
        roles.viewer(productType).categories(educationProduct).grantToUser(sees);

        Warning warning = onlyLinkWarning(coverCreator);

        assertThat(warning.principalType()).isEqualTo("USER_GROUP");
        assertThat(warning.affected()).containsExactly("Pat");
        assertThat(warning.holders()).isEqualTo(2);
    }

    // --- What a creator makes and won't see ---

    @Test
    void aProductCreator_whoSeesOnlyTradeProducts_isWarnedWhichOwnerTakesItOutOfSight() {
        UUID person = person("Pat");
        Role productCreator = roles.creator(productType).grantToUser(person);
        roles.viewer(productType).categories(tradeProduct).grantToUser(person);

        assertThat(roleWarnings.forRole(productCreator)).singleElement().satisfies(w -> assertThat(w.message())
                .startsWith("won't see a Product").contains(name(educationProduct) + "' (owner is Education)"));
    }

    @Test
    void aProductCreator_whoSeesNoProducts_isWarnedTheyllNeverSeeOne() {
        UUID person = person("Pat");
        Role productCreator = roles.creator(productType).grantToUser(person);

        assertThat(roleWarnings.forRole(productCreator)).singleElement().satisfies(w -> assertThat(w.message())
                .startsWith("won't see any Product").contains(name(tradeProduct)).contains(name(educationProduct)));
    }

    @Test
    void aProductCreator_whoSeesBoth_isntWarned_andNorIsAnAdmin() {
        UUID person = person("Pat");
        Role productCreator = roles.creator(productType).grantToUser(person);
        roles.viewer(productType).categories(tradeProduct, educationProduct).grantToUser(person);
        roles.creator(productType).grantToUser(userStore.createUser("Root", "rw-root-" + UUID.randomUUID() + "@example.com", true).id());

        assertThat(roleWarnings.forRole(productCreator)).isEmpty();
    }

    // --- What of a type no one sees ---

    @Test
    void withNoRoleThatSeesProducts_everyPartOfAProductIsUnseen() {
        assertThat(roleWarnings.unseen(productType)).extracting(RoleWarnings.Unseen::kind, RoleWarnings.Unseen::name)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("CATEGORY", name(tradeProduct)),
                        org.assertj.core.groups.Tuple.tuple("CATEGORY", name(educationProduct)),
                        org.assertj.core.groups.Tuple.tuple("PROPERTY", "owner"),
                        org.assertj.core.groups.Tuple.tuple("LINK_LIST", "cover"));
    }

    @Test
    void aViewerOfTradeProducts_leavesOnlyEducationProductsUnseen() {
        roles.viewer(productType).categories(tradeProduct).properties(owner).link(productCover(), false, false).grantToUser(person("Pat"));

        assertThat(roleWarnings.unseen(productType)).singleElement().satisfies(u -> {
            assertThat(u.kind()).isEqualTo("CATEGORY");
            assertThat(u.name()).isEqualTo(name(educationProduct));
            assertThat(u.unheld()).isFalse();
        });
    }

    // A role nobody holds shows nothing; it's said so, as the fix is an assignment, not a new role.
    @Test
    void aViewerRoleNobodyHolds_leavesItUnseen_butSaysSo() {
        roles.viewer(productType).categories(tradeProduct, educationProduct).properties(owner).link(productCover(), false, false).create();

        assertThat(roleWarnings.unseen(productType)).isNotEmpty().allSatisfy(u -> assertThat(u.unheld()).isTrue());
    }

    private UUID productCover() {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.id().equals(productType)).findFirst().orElseThrow()
                .links().get("cover").getFirst().id();
    }

    // --- Setup ---    // --- Setup ---

    private List<Warning> linkWarnings(Role role) {
        return roleWarnings.forRole(role).stream().filter(w -> w.message().startsWith("can link")).toList();
    }

    private Warning onlyLinkWarning(Role role) {
        List<Warning> warnings = linkWarnings(role);
        assertThat(warnings).hasSize(1);
        return warnings.getFirst();
    }

    private UUID person(String name) {
        return userStore.createUser(name, "rw-" + UUID.randomUUID() + "@example.com", false).id();
    }

    private String name(UUID category) {
        return categories.getCategoryNames(Set.of(category)).get(category);
    }

    private AdminItemDefinitionView type(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }

    /** The Product pipeline: owner = Trade adds Trade Product; owner = Education adds Education Product. */
    private void ownerDecides(Map<String, UUID> categoryByOwner) {
        List<Condition> conditions = new java.util.ArrayList<>();
        List<AddCategories> adds = new java.util.ArrayList<>();
        categoryByOwner.forEach((value, category) -> {
            Condition condition = new Condition(UUID.randomUUID(), new StepToProperty(owner, false, new Self()),
                    new StringEqualsPredicate(null, value));
            conditions.add(condition);
            adds.add(new AddCategories(UUID.randomUUID(), Gate.of(condition.id()), List.of(category)));
        });
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        List<Route> routes = new java.util.ArrayList<>();
        UUID previous = start.id();
        for (AddCategories add : adds) {
            routes.add(new Route(previous, List.of(add.id())));
            previous = add.id();
        }
        routes.add(new Route(previous, List.of(end.id())));
        Pipeline pipeline = new Pipeline(List.copyOf(conditions), List.copyOf(adds), start, end, routes);
        var existing = pipelines.findByItemTypeId(productType).orElseThrow();
        pipelines.updatePipeline(existing.id(), pipeline, new PipelineLayout(Map.of(), Map.of()));
    }
}
