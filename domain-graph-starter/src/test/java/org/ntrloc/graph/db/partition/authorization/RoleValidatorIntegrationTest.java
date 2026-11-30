package org.ntrloc.graph.db.partition.authorization;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.coordinator.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.db.partition.authorization.RoleValidator.Problem;
import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.Role.Kind;
import org.ntrloc.graph.db.partition.authorization.repository.Role.LinkCover;
import org.ntrloc.graph.db.partition.authorization.repository.Role.PropertyCover;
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

    // A type of this test's own, with a property backed by a controlled list (PRINT, DIGITAL).
    private UUID typeId;
    private UUID mediumPropertyId;
    private UUID category;

    @BeforeEach
    void createType() {
        String name = "RoleValidatorType" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d",
                List.of(new CreatePropertyDefinitionMutation("medium", "d", PropertyType.STRING, PropertyCardinality.SINGLE,
                        PropertyUsage.OPTIONAL, false)), null, false, null)));
        AdminItemDefinitionView type = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(name)).findFirst().orElseThrow();
        typeId = type.id();
        mediumPropertyId = type.properties().getFirst().id();
        schemaService.applyMutations(List.of(
                new CreateControlledListMutation("media", "Media " + name, PropertyType.STRING,
                        List.of(new CreateControlledListMutation.Entry("PRINT", null),
                                new CreateControlledListMutation.Entry("DIGITAL", null))),
                new SetPropertyControlledListMutation(mediumPropertyId, new NewControlledListReference("media"))));
        category = category(typeId);
    }

    private UUID category(UUID scopeTypeId) {
        return accessService.createCategory("rv-" + UUID.randomUUID(), "d", "ITEM_TYPE", scopeTypeId).id();
    }

    private static Role role(UUID typeId, Kind kind, Set<UUID> categories, List<PropertyCover> properties) {
        return new Role(null, typeId, "Role", null, kind, false, categories, properties, List.of(), Set.of(), Set.of());
    }

    private List<Problem> problems(Role role) {
        return validator.check(role);
    }

    @Test
    void aWellFormedRole_hasNoProblems() {
        Role creator = role(typeId, Kind.CREATOR, Set.of(),
                List.of(new PropertyCover(mediumPropertyId, null, Set.of("PRINT"), "\"PRINT\"")));

        assertThat(problems(creator)).isEmpty();
        assertThat(problems(role(typeId, Kind.EDITOR, Set.of(category),
                List.of(new PropertyCover(mediumPropertyId, null, Set.of("PRINT", "DIGITAL"), null))))).isEmpty();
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
        Role role = role(typeId, Kind.VIEWER, Set.of(category), List.of(PropertyCover.property(fixture.namePropertyId())));

        assertThat(problems(role)).extracting(Problem::path).containsExactly("properties[0]");
    }

    @Test
    void allowedValues_mustBeInTheList_andOnlyOnControlledListProperties() {
        Role notInList = role(typeId, Kind.EDITOR, Set.of(category),
                List.of(new PropertyCover(mediumPropertyId, null, Set.of("AUDIO"), null)));
        Role notAList = role(fixture.productTypeId(), Kind.EDITOR, Set.of(category(fixture.productTypeId())),
                List.of(new PropertyCover(fixture.namePropertyId(), null, Set.of("X"), null)));

        assertThat(problems(notInList)).extracting(Problem::path).containsExactly("properties[0].allowedValues");
        assertThat(problems(notAList)).extracting(Problem::path).containsExactly("properties[0].allowedValues");
    }

    @Test
    void aPrefill_mustBeOneOfTheAllowedValues_andOnlyOnCreators() {
        Role outsideAllowed = role(typeId, Kind.CREATOR, Set.of(),
                List.of(new PropertyCover(mediumPropertyId, null, Set.of("PRINT"), "\"DIGITAL\"")));
        Role editorPrefill = role(typeId, Kind.EDITOR, Set.of(category),
                List.of(new PropertyCover(mediumPropertyId, null, Set.of(), "\"PRINT\"")));

        assertThat(problems(outsideAllowed)).extracting(Problem::path).containsExactly("properties[0].prefill");
        assertThat(problems(editorPrefill)).extracting(Problem::path).containsExactly("properties[0].prefill");
    }

    @Test
    void viewers_setNoValues() {
        Role role = role(typeId, Kind.VIEWER, Set.of(category),
                List.of(new PropertyCover(mediumPropertyId, null, Set.of("PRINT"), null)));

        assertThat(problems(role)).extracting(Problem::path).containsExactly("properties[0].allowedValues");
    }

    @Test
    void links_mustBeTheTypes_withFarCategoriesOfTheFarType_andOnlyEditorsAddOrRemove() {
        UUID productCategory = category(fixture.productTypeId());
        UUID contributorCategory = category(fixture.contributorTypeId());
        Role ok = new Role(null, fixture.productTypeId(), "Role", null, Kind.EDITOR, false, Set.of(productCategory), List.of(),
                List.of(new LinkCover(fixture.productPerspectiveId(), true, true, Set.of(contributorCategory),
                        List.of(PropertyCover.property(fixture.rolePropertyId())))), Set.of(), Set.of());
        Role wrongFarCategory = new Role(null, fixture.productTypeId(), "Role", null, Kind.EDITOR, false, Set.of(productCategory),
                List.of(), List.of(new LinkCover(fixture.productPerspectiveId(), true, false, Set.of(productCategory), List.of())),
                Set.of(), Set.of());
        Role notItsLinkList = new Role(null, fixture.productTypeId(), "Role", null, Kind.EDITOR, false, Set.of(productCategory),
                List.of(), List.of(new LinkCover(fixture.contributorPerspectiveId(), true, false, Set.of(), List.of())),
                Set.of(), Set.of());
        Role creatorAdds = new Role(null, fixture.productTypeId(), "Role", null, Kind.CREATOR, false, Set.of(), List.of(),
                List.of(new LinkCover(fixture.productPerspectiveId(), true, false, Set.of(), List.of())), Set.of(), Set.of());

        assertThat(problems(ok)).isEmpty();
        assertThat(problems(wrongFarCategory)).extracting(Problem::path).containsExactly("links[0].farCategories");
        assertThat(problems(notItsLinkList)).extracting(Problem::path).containsExactly("links[0]");
        assertThat(problems(creatorAdds)).extracting(Problem::path).containsExactly("links[0]");
    }

    @Test
    void onlyEditors_delete_orExecuteTransitions() {
        Role viewer = new Role(null, typeId, "Role", null, Kind.VIEWER, true, Set.of(category), List.of(), List.of(),
                Set.of(UUID.randomUUID()), Set.of());

        assertThat(problems(viewer)).extracting(Problem::path).containsExactlyInAnyOrder("canDelete", "transitions", "transitions");
    }

    @Test
    void everyProblem_isReportedAtOnce() {
        Role role = new Role(null, typeId, " ", null, Kind.EDITOR, false, Set.of(),
                List.of(PropertyCover.property(UUID.randomUUID()), PropertyCover.property(mediumPropertyId),
                        PropertyCover.property(mediumPropertyId)),
                List.of(), Set.of(), Set.of());

        assertThat(problems(role)).extracting(Problem::path)
                .containsExactlyInAnyOrder("name", "categories", "properties[0]", "properties[2]");
    }
}
