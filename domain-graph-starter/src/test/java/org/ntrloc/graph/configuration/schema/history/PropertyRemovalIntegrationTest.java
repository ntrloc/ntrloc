/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.history;

import org.ntrloc.graph.configuration.schema.revision.StructuralDefinitions;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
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
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.pipeline.PipelineService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.AddPropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateStateMachineMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateStateMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateTransitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeletePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateView;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisionStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Removing a property (docs/ntrloc-schema-evolution-plan.md step 3.3, decisions 14-15) works like a foreign key: it's
// refused while a role, a category pipeline, a state machine guard or a display label refers to it, naming each. Once
// removed, it's as if it never existed: no revision of its type holds it any more.
class PropertyRemovalIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private StructuralRevisionStore revisionStore;

    @Autowired
    private TestRoles roles;

    @Autowired
    private AccessService accessService;

    @Autowired
    private PipelineService pipelineService;

    @Autowired
    private UserStore userStore;

    @Autowired
    private JdbcClient jdbc;

    private String typeName;
    private UUID typeId;
    private UUID region;

    @BeforeEach
    void aBookWithARegion() {
        typeName = "Book " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                new CreatePropertyDefinitionMutation("region", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false)),
                null, false, null)));
        typeId = type().id();
        region = type().properties().stream().filter(p -> p.name().equals("region")).findFirst().orElseThrow().id();
    }

    // Revision 1 required "region"; it judges no item in that copy or the latest, though the stored copy keeps it (decision 44).
    @Test
    void aRemovedProperty_leavesEveryRevisionOfItsType() {
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, typeId, "isbn", "d", PropertyType.STRING,
                PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false, null)));

        remove();

        assertThat(revisionStore.from(typeId, 1)).hasSize(2).allSatisfy(revision ->
                assertThat(revision.definitions().properties()).extracting(StructuralDefinitions.Property::name).doesNotContain("region"));
        assertThat(jdbc.sql("SELECT properties::text FROM schema_structural_revision WHERE item_type_id = :type AND revision = 1")
                .param("type", typeId).query(String.class).single()).contains(region.toString());
    }

    // Decision 30: a removed property can't be read by a pipeline saved afterwards.
    @Test
    void aRemovedProperty_cantBeReadByAPipeline() {
        UUID category = accessService.createCategory("Removal " + UUID.randomUUID(), null, "ITEM_TYPE", typeId).id();
        remove();

        assertThatThrownBy(() -> pipelineService.save(typeId, regionIs("EU", category), new PipelineLayout(Map.of(), Map.of()), admin()))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("The pipeline reads a property that doesn't exist");
    }

    @Test
    void aRoleIncludingIt_blocksTheRemoval() {
        roles.viewer(typeId).categories(roles.category(typeId)).properties(region).create();

        assertRefused("Roles still depend on what this change removes or alters; change them first:");
    }

    @Test
    void aPipelineReadingIt_blocksTheRemoval() {
        UUID category = accessService.createCategory("Removal " + UUID.randomUUID(), null, "ITEM_TYPE", typeId).id();
        pipelineService.save(typeId, regionIs("EU", category), new PipelineLayout(Map.of(), Map.of()), admin());

        assertRefused("Category pipelines still read what this change removes; change them first: " + typeName + "'s pipeline reads 'region'.");
    }

    @Test
    void aGuardReadingIt_blocksTheRemoval() {
        schemaService.applyMutations(List.of(new CreateStateMachineMutation(typeId, "Approval", null)));
        UUID machine = type().stateMachines().getFirst().id();
        schemaService.applyMutations(List.of(new CreateStateMutation(machine, "Approved", null, null, null, null)));
        AdminStateView start = type().stateMachines().getFirst().states().stream().filter(s -> s.kind().equals("START")).findFirst().orElseThrow();
        UUID approved = type().stateMachines().getFirst().states().stream().filter(s -> s.name().equals("Approved")).findFirst().orElseThrow().id();
        UUID end = type().stateMachines().getFirst().states().stream().filter(s -> s.kind().equals("END")).findFirst().orElseThrow().id();
        schemaService.applyMutations(List.of(
                new CreateTransitionMutation(start.id(), approved, "submit", null, null, null, null, null, null),
                new CreateTransitionMutation(approved, end, "publish", null, null,
                        JsonMapper.builder().build().readTree("{\"type\":\"PROPERTY_EXISTS\",\"propertyName\":\"region\"}"), null, null, null)));

        assertRefused("State machine guards still read what this change removes; change them first: transition 'publish' in "
                + typeName + "'s 'Approval' reads 'region'.");
    }

    @Test
    void aDisplayLabelNamingIt_blocksTheRemoval() {
        schemaService.applyMutations(List.of(new UpdateItemDefinitionMutation(typeId, typeName, "d", null, false, "title + ' (' + region + ')'")));

        assertRefused("Display labels still name what this change removes; change them first: " + typeName + "'s display label names 'region'.");
    }

    // Each reason is named, in one refusal.
    @Test
    void everythingInTheWay_isNamedAtOnce() {
        schemaService.applyMutations(List.of(new UpdateItemDefinitionMutation(typeId, typeName, "d", null, false, "region")));
        roles.viewer(typeId).categories(roles.category(typeId)).properties(region).create();

        assertThatThrownBy(this::remove).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Roles still depend").hasMessageContaining("Display labels still name");
    }

    // Once nothing refers to it, it goes.
    @Test
    void anUnreferencedProperty_isRemoved() {
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(region, "region", "d", PropertyCardinality.SINGLE,
                PropertyUsage.DEPRECATED, false)));

        remove();

        assertThat(type().properties()).extracting(p -> p.name()).containsExactly("title");
    }

    // --- Helpers ---

    private void remove() {
        schemaService.applyMutations(List.of(new DeletePropertyDefinitionMutation(region)));
    }

    private void assertRefused(String message) {
        assertThatThrownBy(this::remove).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(message);
        assertThat(type().properties()).extracting(p -> p.name()).contains("region");
    }

    // Start -> Add(category, when region is value) -> End.
    private Pipeline regionIs(String value, UUID category) {
        Condition gate = new Condition(UUID.randomUUID(), new StepToProperty(region, false, new Self()), new StringEqualsPredicate(null, value));
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(gate.id()), List.of(category));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(UUID.randomUUID(), List.of(gate), List.of(add), start, end, List.of(
                new Route(start.id(), List.of(add.id())), new Route(add.id(), List.of(end.id()))));
    }

    private UUID admin() {
        return userStore.findUserByEmail("root@example.com").orElseThrow().id();
    }

    private AdminItemDefinitionView type() {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(typeName)).findFirst().orElseThrow();
    }
}
