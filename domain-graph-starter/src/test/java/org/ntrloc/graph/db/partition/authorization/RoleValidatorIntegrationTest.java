package org.ntrloc.graph.db.partition.authorization;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.coordinator.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.db.partition.authorization.RoleValidator.Problem;
import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.Role.Kind;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleLink;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleProperty;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateControlledListMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.NewControlledListReference;
import org.ntrloc.graph.db.partition.schema.definition.mutation.SetPropertyControlledListMutation;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// What a role may contain (docs/ntrloc-roles-plan.md A.2): each test builds a role with one thing wrong and
// checks that exactly that is reported, where it is.
class RoleValidatorIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private RoleValidator validator;

    @Autowired
    private AccessService accessService;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    // A type of this test's own, with a property backed by a controlled list (PRINT, DIGITAL), and a set one
    // backed by another (WEB, STORE).
    private UUID typeId;
    private UUID mediumPropertyId;
    private UUID channelsPropertyId;
    private UUID category;

    @BeforeEach
    void createType() {
        String name = "RoleValidatorType" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d",
                List.of(new CreatePropertyDefinitionMutation("medium", "d", PropertyType.STRING, PropertyCardinality.SINGLE,
                                PropertyUsage.OPTIONAL, false),
                        new CreatePropertyDefinitionMutation("channels", "d", PropertyType.STRING, PropertyCardinality.SET,
                                PropertyUsage.OPTIONAL, false)), null, false, null)));
        AdminItemDefinitionView type = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(name)).findFirst().orElseThrow();
        typeId = type.id();
        mediumPropertyId = type.properties().stream().filter(p -> p.name().equals("medium")).findFirst().orElseThrow().id();
        channelsPropertyId = type.properties().stream().filter(p -> p.name().equals("channels")).findFirst().orElseThrow().id();
        schemaService.applyMutations(List.of(
                new CreateControlledListMutation("media", "Media " + name, PropertyType.STRING,
                        List.of(new CreateControlledListMutation.Entry("PRINT", null),
                                new CreateControlledListMutation.Entry("DIGITAL", null))),
                new SetPropertyControlledListMutation(mediumPropertyId, new NewControlledListReference("media")),
                new CreateControlledListMutation("channels", "Channels " + name, PropertyType.STRING,
                        List.of(new CreateControlledListMutation.Entry("WEB", null),
                                new CreateControlledListMutation.Entry("STORE", null))),
                new SetPropertyControlledListMutation(channelsPropertyId, new NewControlledListReference("channels"))));
        category = category(typeId);
    }

    private UUID category(UUID scopeTypeId) {
        return accessService.createCategory("rv-" + UUID.randomUUID(), "d", "ITEM_TYPE", scopeTypeId).id();
    }

    private static Role role(UUID typeId, Kind kind, Set<UUID> categories, List<RoleProperty> properties) {
        return new Role(null, typeId, "Role", null, kind, false, categories, properties, List.of(), Set.of(), Set.of());
    }

    private List<Problem> problems(Role role) {
        return validator.check(role);
    }

    @Test
    void aWellFormedRole_hasNoProblems() {
        Role creator = role(typeId, Kind.CREATOR, Set.of(),
                List.of(new RoleProperty(mediumPropertyId, null, Set.of("PRINT"), "\"PRINT\"")));

        assertThat(problems(creator)).isEmpty();
        assertThat(problems(role(typeId, Kind.EDITOR, Set.of(category),
                List.of(new RoleProperty(mediumPropertyId, null, Set.of("PRINT", "DIGITAL"), null))))).isEmpty();
    }

    @Test
    void viewersAndEditors_needACategory_andCreatorsHaveNone() {
        assertThat(problems(role(typeId, Kind.VIEWER, Set.of(), List.of()))).extracting(Problem::path).containsExactly("categories");
        assertThat(problems(role(typeId, Kind.CREATOR, Set.of(category), List.of()))).extracting(Problem::path).containsExactly("categories");
    }

    @Test
    void aCategory_mustBelongToTheRolesType() {
        Role role = role(typeId, Kind.VIEWER, Set.of(category(fixture.productTypeId())), List.of());

        assertThat(problems(role)).extracting(Problem::path).containsExactly("categories");
    }

    @Test
    void aProperty_mustBelongToTheRolesType() {
        Role role = role(typeId, Kind.VIEWER, Set.of(category), List.of(RoleProperty.property(fixture.namePropertyId())));

        assertThat(problems(role)).extracting(Problem::path).containsExactly("properties[0]");
    }

    @Test
    void allowedValues_mustBeInTheList_andOnlyOnControlledListProperties() {
        Role notInList = role(typeId, Kind.EDITOR, Set.of(category),
                List.of(new RoleProperty(mediumPropertyId, null, Set.of("AUDIO"), null)));
        Role notAList = role(fixture.productTypeId(), Kind.EDITOR, Set.of(category(fixture.productTypeId())),
                List.of(new RoleProperty(fixture.namePropertyId(), null, Set.of("X"), null)));

        assertThat(problems(notInList)).extracting(Problem::path).containsExactly("properties[0].allowedValues");
        assertThat(problems(notAList)).extracting(Problem::path).containsExactly("properties[0].allowedValues");
    }

    @Test
    void aPrefill_mustBeOneOfTheAllowedValues_andOnlyOnCreators() {
        Role outsideAllowed = role(typeId, Kind.CREATOR, Set.of(),
                List.of(new RoleProperty(mediumPropertyId, null, Set.of("PRINT"), "\"DIGITAL\"")));
        Role editorPrefill = role(typeId, Kind.EDITOR, Set.of(category),
                List.of(new RoleProperty(mediumPropertyId, null, Set.of(), "\"PRINT\"")));

        assertThat(problems(outsideAllowed)).extracting(Problem::path).containsExactly("properties[0].prefill");
        assertThat(problems(editorPrefill)).extracting(Problem::path).containsExactly("properties[0].prefill");
    }

    // A pre-fill is the property's own shape -- one value, or a list for a set -- each value in the list.
    @Test
    void aPrefill_isOneValue_orAListOfThemForASet_eachInTheList() {
        Role setFilled = role(typeId, Kind.CREATOR, Set.of(), List.of(new RoleProperty(channelsPropertyId, null, Set.of(), "[\"WEB\"]")));
        Role setNotInList = role(typeId, Kind.CREATOR, Set.of(), List.of(new RoleProperty(channelsPropertyId, null, Set.of(), "[\"MAIL\"]")));
        Role setAsOne = role(typeId, Kind.CREATOR, Set.of(), List.of(new RoleProperty(channelsPropertyId, null, Set.of(), "\"WEB\"")));
        Role oneAsList = role(typeId, Kind.CREATOR, Set.of(), List.of(new RoleProperty(mediumPropertyId, null, Set.of(), "[\"PRINT\"]")));

        assertThat(problems(setFilled)).isEmpty();
        assertThat(problems(setNotInList)).extracting(Problem::message).containsExactly("the pre-fill isn't in the property's list");
        assertThat(problems(setAsOne)).extracting(Problem::message).containsExactly("a pre-fill for several values is a list");
        assertThat(problems(oneAsList)).extracting(Problem::message).containsExactly("a pre-fill for one value isn't a list");
    }

    @Test
    void viewers_setNoValues() {
        Role role = role(typeId, Kind.VIEWER, Set.of(category),
                List.of(new RoleProperty(mediumPropertyId, null, Set.of("PRINT"), null)));

        assertThat(problems(role)).extracting(Problem::path).containsExactly("properties[0].allowedValues");
    }

    @Test
    void links_mustBeTheTypes_withFarCategoriesOfTheFarType_andOnlyEditorsAddOrRemove() {
        UUID productCategory = category(fixture.productTypeId());
        UUID contributorCategory = category(fixture.contributorTypeId());
        Role ok = new Role(null, fixture.productTypeId(), "Role", null, Kind.EDITOR, false, Set.of(productCategory), List.of(),
                List.of(new RoleLink(fixture.productPerspectiveId(), true, true, true, Set.of(contributorCategory),
                        List.of(RoleProperty.property(fixture.rolePropertyId())), List.of())), Set.of(), Set.of());
        Role wrongFarCategory = new Role(null, fixture.productTypeId(), "Role", null, Kind.EDITOR, false, Set.of(productCategory),
                List.of(), List.of(addsLinks(fixture.productPerspectiveId(), Set.of(productCategory))),
                Set.of(), Set.of());
        Role notItsLinkList = new Role(null, fixture.productTypeId(), "Role", null, Kind.EDITOR, false, Set.of(productCategory),
                List.of(), List.of(addsLinks(fixture.contributorPerspectiveId(), Set.of())),
                Set.of(), Set.of());
        Role creatorAdds = new Role(null, fixture.productTypeId(), "Role", null, Kind.CREATOR, false, Set.of(), List.of(),
                List.of(addsLinks(fixture.productPerspectiveId(), Set.of())), Set.of(), Set.of());

        assertThat(problems(ok)).isEmpty();
        assertThat(problems(wrongFarCategory)).extracting(Problem::path).containsExactly("links[0].farCategories");
        assertThat(problems(notItsLinkList)).extracting(Problem::path).containsExactly("links[0]");
        assertThat(problems(creatorAdds)).extracting(Problem::path).containsExactly("links[0]");
    }

    private static RoleLink addsLinks(UUID perspectiveId, Set<UUID> farCategories) {
        return new RoleLink(perspectiveId, true, false, false, farCategories, List.of(), List.of());
    }

    private Role editorWith(RoleLink link) {
        return new Role(null, fixture.productTypeId(), "Role", null, Kind.EDITOR, false, Set.of(category(fixture.productTypeId())),
                List.of(), List.of(link), Set.of(), Set.of());
    }

    // An editor's link properties go with the switch they're for: those it changes with Edit, those it sets
    // when adding with Add; and a link list it includes does something.
    @Test
    void anEditorsLinkProperties_goWithAddOrEdit() {
        UUID perspective = fixture.productPerspectiveId();
        List<RoleProperty> role = List.of(RoleProperty.property(fixture.rolePropertyId()));

        assertThat(problems(editorWith(new RoleLink(perspective, true, false, false, Set.of(), List.of(), role)))).isEmpty();
        assertThat(problems(editorWith(new RoleLink(perspective, false, true, false, Set.of(), role, List.of())))).isEmpty();
        assertThat(problems(editorWith(new RoleLink(perspective, false, false, false, Set.of(), List.of(), List.of()))))
                .extracting(Problem::message).containsExactly("an editor role's link list adds, edits or removes links");
        assertThat(problems(editorWith(new RoleLink(perspective, false, true, true, Set.of(), List.of(), List.of()))))
                .extracting(Problem::message).containsExactly("editing links needs at least one link property to change");
        assertThat(problems(editorWith(new RoleLink(perspective, true, false, false, Set.of(), role, List.of()))))
                .extracting(Problem::message).containsExactly("link properties to change need editing links on");
        assertThat(problems(editorWith(new RoleLink(perspective, false, false, true, Set.of(), List.of(), role))))
                .extracting(Problem::message).containsExactly("link properties to set when adding need adding links on");
    }

    @Test
    void onlyEditors_addEditOrRemoveLinks() {
        Role viewer = new Role(null, fixture.productTypeId(), "Role", null, Kind.VIEWER, false, Set.of(category(fixture.productTypeId())),
                List.of(), List.of(new RoleLink(fixture.productPerspectiveId(), false, true, false, Set.of(),
                        List.of(RoleProperty.property(fixture.rolePropertyId())), List.of())), Set.of(), Set.of());

        assertThat(problems(viewer)).extracting(Problem::message).containsExactly("only editor roles add, edit or remove links");
    }

    @Test
    void onlyEditors_delete_orExecuteTransitions() {
        Role viewer = new Role(null, typeId, "Role", null, Kind.VIEWER, true, Set.of(category), List.of(), List.of(),
                Set.of(UUID.randomUUID()), Set.of());

        assertThat(problems(viewer)).extracting(Problem::path).containsExactlyInAnyOrder("canDelete", "transitions", "transitions");
    }

    @Test
    void whatARoleNames_mustExist() {
        assertThat(problems(role(UUID.randomUUID(), Kind.VIEWER, Set.of(category), List.of())))
                .extracting(Problem::path).containsExactly("itemTypeId");
        assertThat(problems(role(typeId, Kind.VIEWER, Set.of(UUID.randomUUID()), List.of())))
                .extracting(Problem::message).singleElement().asString().startsWith("no such category");
        assertThat(problems(role(typeId, Kind.VIEWER, Set.of(category), List.of(RoleProperty.group(UUID.randomUUID())))))
                .extracting(Problem::message).containsExactly("no such property group here");
    }

    @Test
    void aPrefill_mustBeJson() {
        Role role = role(typeId, Kind.CREATOR, Set.of(), List.of(new RoleProperty(mediumPropertyId, null, Set.of(), "PRINT")));

        assertThat(problems(role)).extracting(Problem::message).containsExactly("not valid JSON");
    }

    @Test
    void creators_executeNoTransitions() {
        Role creator = new Role(null, typeId, "Role", null, Kind.CREATOR, false, Set.of(), List.of(), List.of(),
                Set.of(), Set.of(UUID.randomUUID()));

        assertThat(problems(creator)).extracting(Problem::message)
                .contains("only editor roles may execute transitions or start state machines");
    }

    // A viewer sees a link list's links as far as its holders can see what's at the other end: it sets no
    // properties for adding links, and names no far categories.
    @Test
    void aViewersLinkList_addsNothing_andNamesNoFarCategories() {
        UUID productCategory = category(fixture.productTypeId());
        Role addProperties = new Role(null, fixture.productTypeId(), "Role", null, Kind.VIEWER, false, Set.of(productCategory), List.of(),
                List.of(new RoleLink(fixture.productPerspectiveId(), false, false, false, Set.of(), List.of(),
                        List.of(RoleProperty.property(fixture.rolePropertyId())))), Set.of(), Set.of());
        Role farCategories = new Role(null, fixture.productTypeId(), "Role", null, Kind.VIEWER, false, Set.of(productCategory), List.of(),
                List.of(new RoleLink(fixture.productPerspectiveId(), false, false, false, Set.of(category(fixture.contributorTypeId())),
                        List.of(), List.of())), Set.of(), Set.of());

        assertThat(problems(addProperties)).extracting(Problem::message)
                .contains("only editor roles add links, with or without properties");
        assertThat(problems(farCategories)).extracting(Problem::message)
                .containsExactly("a viewer role sees links to whatever its holders can see");
    }

    @Test
    void everyProblem_isReportedAtOnce() {
        Role role = new Role(null, typeId, " ", null, Kind.EDITOR, false, Set.of(),
                List.of(RoleProperty.property(UUID.randomUUID()), RoleProperty.property(mediumPropertyId),
                        RoleProperty.property(mediumPropertyId)),
                List.of(), Set.of(), Set.of());

        assertThat(problems(role)).extracting(Problem::path)
                .containsExactlyInAnyOrder("name", "categories", "properties[0]", "properties[2]");
    }
}
