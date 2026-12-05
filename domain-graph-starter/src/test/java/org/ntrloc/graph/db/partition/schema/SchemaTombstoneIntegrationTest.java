package org.ntrloc.graph.db.partition.schema;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.PropertyContainerKind;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.mutation.AddPropertyGroupDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateControlledListMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateStateMachineMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateStateMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateTraitDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateTransitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DeleteControlledListMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DeleteItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DeleteLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DeletePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DeleteTraitDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminStateMachineView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminStateView;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Tombstones (docs/ntrloc-schema-evolution-plan.md step 3.0, decision 17): every removed schema element leaves one,
// cascaded ones included, and its id is never given to another element of its kind.
class SchemaTombstoneIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void removingAProperty_leavesItsTombstone_withItsName() {
        AdminItemDefinitionView type = createType("Tomb " + UUID.randomUUID(), "region");
        UUID region = propertyId(type, "region");

        schemaService.applyMutations(List.of(new DeletePropertyDefinitionMutation(region)));

        assertThat(tombstoneName("property", region)).contains("region");
    }

    // An item type takes its properties, groups, state machines, states and transitions with it.
    @Test
    void removingAnItemType_leavesTombstones_forEverythingThatWentWithIt() {
        AdminItemDefinitionView type = createType("Tomb " + UUID.randomUUID(), "title");
        schemaService.applyMutations(List.of(new AddPropertyGroupDefinitionMutation(PropertyContainerKind.ITEM, type.id(), "details", "d",
                List.of(), List.of())));
        schemaService.applyMutations(List.of(new CreateStateMachineMutation(type.id(), "Approval", null)));
        AdminStateMachineView machine = type(type.name()).stateMachines().getFirst();
        schemaService.applyMutations(List.of(new CreateStateMutation(machine.id(), "Draft", null, null, null, null)));
        AdminStateView start = state(type.name(), "START");
        UUID draft = type(type.name()).stateMachines().getFirst().states().stream()
                .filter(s -> s.name().equals("Draft")).findFirst().orElseThrow().id();
        schemaService.applyMutations(List.of(new CreateTransitionMutation(start.id(), draft, "begin", null, null, null, null, null, null)));
        AdminItemDefinitionView full = type(type.name());
        UUID group = full.groups().getFirst().id();
        UUID transition = state(type.name(), "START").transitions().getFirst().id();

        schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(type.id())));

        assertThat(tombstoneName("item-type", type.id())).contains(type.name());
        assertThat(tombstoneName("property", propertyId(full, "title"))).contains("title");
        assertThat(tombstoneName("property-group", group)).contains("details");
        assertThat(tombstoneName("state-machine", machine.id())).contains("Approval");
        assertThat(tombstoneName("state", draft)).contains("Draft");
        assertThat(tombstoneName("transition", transition)).contains("begin");
    }

    // A link has no name of its own; its perspectives do.
    @Test
    void removingALink_leavesTombstones_forItAndItsPerspectives() {
        AdminItemDefinitionView book = createType("Tomb " + UUID.randomUUID(), "title");
        AdminItemDefinitionView author = createType("Tomb " + UUID.randomUUID(), "name");
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(book.id(), "authors", "d", 0, null),
                new CreatePerspectiveDefinitionMutation(author.id(), "books", "d", 0, null)), List.of())));
        var authors = type(book.name()).links().get("authors").getFirst();

        schemaService.applyMutations(List.of(new DeleteLinkDefinitionMutation(authors.linkId())));

        assertThat(tombstoned("link", authors.linkId())).isTrue();
        assertThat(tombstoneName("perspective", authors.id())).contains("authors");
    }

    @Test
    void removingATraitOrAControlledList_leavesTheirTombstones() {
        String traitName = "Tomb trait " + UUID.randomUUID();
        String listName = "Tomb list " + UUID.randomUUID();
        schemaService.applyMutations(List.of(
                new CreateTraitDefinitionMutation(traitName, "d", List.of(), List.of(), null),
                new CreateControlledListMutation(null, listName, PropertyType.STRING, List.of(new CreateControlledListMutation.Entry("red", "Red")))));
        UUID trait = schemaService.getAdminSchema().traits().stream().filter(t -> t.name().equals(traitName)).findFirst().orElseThrow().id();
        UUID list = schemaService.getAdminSchema().controlledLists().stream().filter(l -> l.name().equals(listName)).findFirst().orElseThrow().id();

        schemaService.applyMutations(List.of(new DeleteTraitDefinitionMutation(trait), new DeleteControlledListMutation(list)));

        assertThat(tombstoneName("trait", trait)).contains(traitName);
        assertThat(tombstoneName("controlled-list", list)).contains(listName);
    }

    // Nothing in the application gives an element an id of its choosing yet, so this asks the database directly.
    @Test
    void aRemovedElementsId_cantBeGivenToAnotherOfItsKind() {
        AdminItemDefinitionView type = createType("Tomb " + UUID.randomUUID(), "region");
        UUID region = propertyId(type, "region");
        schemaService.applyMutations(List.of(new DeletePropertyDefinitionMutation(region)));

        assertThatThrownBy(() -> jdbc.sql("""
                        INSERT INTO schema_property (id, name, description, type, cardinality, usage, facetable, parent_item_id)
                        VALUES (:id, 'region', 'd', 'STRING', 'SINGLE', 'OPTIONAL', FALSE, :type)""")
                .param("id", region).param("type", type.id()).update())
                .hasMessageContaining("A removed property had this id");
    }

    // --- Helpers ---

    private AdminItemDefinitionView createType(String name, String property) {
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(
                new CreatePropertyDefinitionMutation(property, "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        return type(name);
    }

    private AdminItemDefinitionView type(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }

    private AdminStateView state(String typeName, String kind) {
        return type(typeName).stateMachines().getFirst().states().stream().filter(s -> s.kind().equals(kind)).findFirst().orElseThrow();
    }

    private static UUID propertyId(AdminItemDefinitionView type, String name) {
        return type.properties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }

    private boolean tombstoned(String kind, UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM schema_tombstone WHERE kind = :kind AND id = :id)")
                .param("kind", kind).param("id", id).query(Boolean.class).single();
    }

    private Optional<String> tombstoneName(String kind, UUID id) {
        return jdbc.sql("SELECT name FROM schema_tombstone WHERE kind = :kind AND id = :id")
                .param("kind", kind).param("id", id).query(String.class).optional();
    }
}
