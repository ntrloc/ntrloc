/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.configuration.schema.list.ControlledListStore;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyGroupDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.runtime.startup.DomainInitializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

// Dedicated fixture for RegisterPartitionManagerProjectionIntegrationTest -- kept separate from
// CoordinatorTestDomainInitializer (used by the ledger/mutation tests) so this one can carry the
// property variety projection/faceting needs (a boolean, a controlled-list-backed string, a state
// machine) without touching a fixture other test classes already depend on.
@Component
@ConditionalOnProperty(prefix = "graph.test", name = "seed-data", havingValue = "true")
public class RegisterProjectionTestDomainInitializer implements DomainInitializer, ApplicationRunner {

    public static final String AVAILABILITY_MACHINE = "Availability";
    public static final String AVAILABLE = "Available";
    public static final String OUT_OF_STOCK = "OutOfStock";
    public static final String DISCONTINUED = "Discontinued";

    private final SchemaService schemaService;
    private final ControlledListStore controlledListStore;

    private UUID bookTypeId;
    private UUID authorTypeId;
    private UUID publisherTypeId;
    private UUID titlePropertyId;
    private UUID testCategoryPropertyId;
    private UUID pageCountPropertyId;
    private UUID inStockPropertyId;
    private UUID genrePropertyId;
    private UUID conditionPropertyId;
    private UUID formatPropertyId;
    private UUID dimensionsMaterialPropertyId;
    private UUID authorsPerspectiveId;

    public RegisterProjectionTestDomainInitializer(SchemaService schemaService, ControlledListStore controlledListStore) {
        this.schemaService = schemaService;
        this.controlledListStore = controlledListStore;
    }

    @Override
    public void run(ApplicationArguments args) {
        initSchema(schemaService);
    }

    @Override
    public void initSchema(SchemaService schemaService) {
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(
                "RegisterProjectionTestBook", "RegisterStore projection/facet test fixture",
                List.of(
                        property("title", PropertyType.STRING, PropertyCardinality.SINGLE),
                        property("pageCount", PropertyType.INTEGER, PropertyCardinality.SINGLE),
                        property("inStock", PropertyType.BOOLEAN, PropertyCardinality.SINGLE, true),
                        property("genre", PropertyType.STRING, PropertyCardinality.SINGLE, true),
                        // condition's list has labels unlike its values; format's has none: the two cases label
                        // resolution has to handle.
                        property("condition", PropertyType.STRING, PropertyCardinality.SINGLE, true),
                        property("format", PropertyType.STRING, PropertyCardinality.SINGLE, true),
                        // Not a domain property: lets each test scope queries to its own rows. Not facetable.
                        property("testCategory", PropertyType.STRING, PropertyCardinality.SINGLE)),
                // Display label pattern: lets the projection tests check labels, including when
                // "title" itself isn't among the requested properties.
                null, false, "title", List.of(),
                // Two groups sharing a leaf name (widthCm), for group-scoped lookups; dimensions.material is facetable,
                // for nested facets.
                List.of(
                        group("dimensions",
                                property("widthCm", PropertyType.INTEGER, PropertyCardinality.SINGLE),
                                property("material", PropertyType.STRING, PropertyCardinality.SINGLE, true)),
                        group("packaging",
                                property("widthCm", PropertyType.INTEGER, PropertyCardinality.SINGLE))))));

        AdminItemDefinitionView book = findItem("RegisterProjectionTestBook");
        bookTypeId = book.id();
        titlePropertyId = findProperty(book.properties(), "title");
        testCategoryPropertyId = findProperty(book.properties(), "testCategory");
        pageCountPropertyId = findProperty(book.properties(), "pageCount");
        inStockPropertyId = findProperty(book.properties(), "inStock");
        genrePropertyId = findProperty(book.properties(), "genre");
        conditionPropertyId = findProperty(book.properties(), "condition");
        formatPropertyId = findProperty(book.properties(), "format");
        var dimensions = book.groups().stream().filter(g -> g.name().equals("dimensions")).findFirst().orElseThrow();
        dimensionsMaterialPropertyId = findProperty(dimensions.properties(), "material");

        // genre (a list, facetable) and inStock (a boolean, facetable) cover both ways a property can be a facet.
        var genreList = controlledListStore.createList("RegisterProjectionTestGenre", PropertyType.STRING);
        controlledListStore.setPropertyControlledList(genrePropertyId, genreList.id());
        controlledListStore.addValue(genreList.id(), "Fiction", "Fiction", 0);
        controlledListStore.addValue(genreList.id(), "Reference", "Reference", 1);

        var materialList = controlledListStore.createList("RegisterProjectionTestMaterial", PropertyType.STRING);
        controlledListStore.setPropertyControlledList(dimensionsMaterialPropertyId, materialList.id());
        controlledListStore.addValue(materialList.id(), "Hardcover", "Hardcover", 0);
        controlledListStore.addValue(materialList.id(), "Paperback", "Paperback", 1);

        // Real, distinct labels -- the one fixture property where projection/facet label resolution
        // (rule 4) has something actually observable to assert on.
        var conditionList = controlledListStore.createList("RegisterProjectionTestCondition", PropertyType.STRING);
        controlledListStore.setPropertyControlledList(conditionPropertyId, conditionList.id());
        controlledListStore.addValue(conditionList.id(), "NEW", "Brand New", 0);
        controlledListStore.addValue(conditionList.id(), "USED", "Pre-Owned", 1);

        // No labels at all -- confirms a controlled-list-backed property whose list carries none
        // still projects/facets as a bare scalar (rule 4's other half).
        var formatList = controlledListStore.createList("RegisterProjectionTestFormat", PropertyType.STRING);
        controlledListStore.setPropertyControlledList(formatPropertyId, formatList.id());
        controlledListStore.addValue(formatList.id(), "Hardback", null, 0);
        controlledListStore.addValue(formatList.id(), "Ebook", null, 1);

        initStateMachine(schemaService, bookTypeId, AVAILABILITY_MACHINE,
                List.of(
                        new StateDefinition(AVAILABLE),
                        new StateDefinition(OUT_OF_STOCK),
                        new StateDefinition(DISCONTINUED)),
                List.of(
                        new TransitionDefinition(START_STATE, AVAILABLE, "start"),
                        new TransitionDefinition(AVAILABLE, OUT_OF_STOCK, "MarkOutOfStock"),
                        new TransitionDefinition(OUT_OF_STOCK, AVAILABLE, "Restock"),
                        new TransitionDefinition(OUT_OF_STOCK, DISCONTINUED, "Discontinue")));

        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(
                "RegisterProjectionTestAuthor", "RegisterStore projection/facet test fixture",
                List.of(property("name", PropertyType.STRING, PropertyCardinality.SINGLE)), null, false, null)));
        authorTypeId = findItem("RegisterProjectionTestAuthor").id();

        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(
                List.of(),
                List.of(
                        new CreatePerspectiveDefinitionMutation(bookTypeId, "authors", "desc", 0, null),
                        new CreatePerspectiveDefinitionMutation(authorTypeId, "books", "desc", 0, null)))));

        authorsPerspectiveId = findItem("RegisterProjectionTestBook").links().get("authors").get(0).id();

        // Publisher, linked one hop past Author (Book -> authors -> Author -> publisher ->
        // Publisher) -- exists purely so multi-hop requested-link tests have a real third item type
        // to recurse into; no other test in this class needs it.
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(
                "RegisterProjectionTestPublisher", "RegisterStore projection/facet test fixture",
                List.of(property("name", PropertyType.STRING, PropertyCardinality.SINGLE)), null, false, null)));
        publisherTypeId = findItem("RegisterProjectionTestPublisher").id();

        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(
                List.of(),
                List.of(
                        new CreatePerspectiveDefinitionMutation(authorTypeId, "publisher", "desc", 0, null),
                        new CreatePerspectiveDefinitionMutation(publisherTypeId, "publishedAuthors", "desc", 0, null)))));
    }

    private CreatePropertyDefinitionMutation property(String name, PropertyType type, PropertyCardinality cardinality) {
        return property(name, type, cardinality, false);
    }

    private CreatePropertyDefinitionMutation property(String name, PropertyType type, PropertyCardinality cardinality, boolean facetable) {
        return new CreatePropertyDefinitionMutation(name, "Register projection test fixture", type, cardinality, PropertyUsage.OPTIONAL, facetable);
    }

    private CreatePropertyGroupDefinitionMutation group(String name, CreatePropertyDefinitionMutation... properties) {
        return new CreatePropertyGroupDefinitionMutation(name, "Register projection test fixture", List.of(properties), List.of());
    }

    private AdminItemDefinitionView findItem(String name) {
        return schemaService.getAdminSchema().items().stream()
                .filter(item -> item.name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private UUID findProperty(List<AdminPropertyDefinitionView> properties, String name) {
        return findPropertyView(properties, name).id();
    }

    private AdminPropertyDefinitionView findPropertyView(List<AdminPropertyDefinitionView> properties, String name) {
        return properties.stream()
                .filter(p -> p.name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    public UUID bookTypeId() {
        return bookTypeId;
    }

    public UUID authorTypeId() {
        return authorTypeId;
    }

    public UUID publisherTypeId() {
        return publisherTypeId;
    }

    public UUID titlePropertyId() {
        return titlePropertyId;
    }

    public UUID testCategoryPropertyId() {
        return testCategoryPropertyId;
    }

    public UUID pageCountPropertyId() {
        return pageCountPropertyId;
    }

    public UUID inStockPropertyId() {
        return inStockPropertyId;
    }

    public UUID genrePropertyId() {
        return genrePropertyId;
    }



    public UUID dimensionsMaterialPropertyId() {
        return dimensionsMaterialPropertyId;
    }

    public UUID authorsPerspectiveId() {
        return authorsPerspectiveId;
    }
}
