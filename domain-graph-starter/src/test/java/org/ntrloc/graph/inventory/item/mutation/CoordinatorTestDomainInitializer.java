/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStore;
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
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.runtime.startup.DomainInitializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

// Runs once, self-triggered like every other DomainInitializer (see that interface's class
// comment for why ApplicationRunner, not @PostConstruct), before any coordinator/mutation test
// reads its fixture ids. Everything goes through SchemaService.applyMutations() -- the same API
// the admin UI's schema editor uses -- rather than the lower-level SchemaStore, so
// RegisterStore's reaction to SchemaChangeEvent creates the per-item-type/per-link-type
// register tables exactly the way it would for a live admin edit. One consequence: an item type
// can never share a literal property with another item type (never legal in this schema model,
// just different properties that happen to share a name/label) -- Product and Contributor each get
// their own separate "name" property here, not one shared id.
@Component
@ConditionalOnProperty(prefix = "graph.test", name = "seed-data", havingValue = "true")
public class CoordinatorTestDomainInitializer implements DomainInitializer, ApplicationRunner {

    private final SchemaService schemaService;
    private final CategoryDecisionPipelineStore pipelineStore;

    private UUID productTypeId;
    private UUID contributorTypeId;
    private UUID linkTypeId;
    private UUID productPerspectiveId;
    private UUID contributorPerspectiveId;
    private UUID namePropertyId;
    private UUID contributorNamePropertyId;
    private UUID colorPropertyId;
    private UUID rolePropertyId;
    private UUID dimensionsWidthPropertyId;
    private UUID dimensionsHeightPropertyId;

    public CoordinatorTestDomainInitializer(SchemaService schemaService, CategoryDecisionPipelineStore pipelineStore) {
        this.schemaService = schemaService;
        this.pipelineStore = pipelineStore;
    }

    @Override
    public void run(ApplicationArguments args) {
        initSchema(schemaService);
    }

    @Override
    public void initSchema(SchemaService schemaService) {
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(
                "CoordinatorTestProduct", "Coordinator integration test fixture",
                List.of(
                        property("name", PropertyType.STRING, PropertyCardinality.SINGLE),
                        property("color", PropertyType.STRING, PropertyCardinality.SINGLE),
                        property("tags", PropertyType.STRING, PropertyCardinality.SET),
                        property("releaseDate", PropertyType.DATE, PropertyCardinality.SINGLE)),
                null, false, "name", List.of(),
                List.of(group("dimensions",
                        property("width", PropertyType.STRING, PropertyCardinality.SINGLE),
                        property("height", PropertyType.STRING, PropertyCardinality.SINGLE))))));

        AdminItemDefinitionView product = findItem(schemaService, "CoordinatorTestProduct");
        productTypeId = product.id();
        namePropertyId = findProperty(product.properties(), "name");
        colorPropertyId = findProperty(product.properties(), "color");
        var dimensions = product.groups().stream().filter(g -> g.name().equals("dimensions")).findFirst().orElseThrow();
        dimensionsWidthPropertyId = findProperty(dimensions.properties(), "width");
        dimensionsHeightPropertyId = findProperty(dimensions.properties(), "height");

        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(
                "CoordinatorTestContributor", "Coordinator integration test fixture",
                List.of(property("name", PropertyType.STRING, PropertyCardinality.SINGLE)), null, false, null)));

        AdminItemDefinitionView contributor = findItem(schemaService, "CoordinatorTestContributor");
        contributorTypeId = contributor.id();
        contributorNamePropertyId = findProperty(contributor.properties(), "name");

        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(
                List.of(property("role", PropertyType.STRING, PropertyCardinality.SINGLE)),
                List.of(
                        new CreatePerspectiveDefinitionMutation(productTypeId, "products", "desc", 0, null),
                        new CreatePerspectiveDefinitionMutation(contributorTypeId, "contributors", "desc", 0, null)))));

        AdminItemDefinitionView productAfterLink = findItem(schemaService, "CoordinatorTestProduct");
        AdminItemLinkPerspectiveView productPerspective = productAfterLink.links().get("products").get(0);
        productPerspectiveId = productPerspective.id();
        linkTypeId = productPerspective.linkId();

        AdminItemDefinitionView contributorAfterLink = findItem(schemaService, "CoordinatorTestContributor");
        contributorPerspectiveId = contributorAfterLink.links().get("contributors").get(0).id();

        rolePropertyId = schemaService.getAdminSchema().links().stream()
                .filter(link -> link.id().equals(linkTypeId))
                .findFirst()
                .map(link -> findProperty(link.properties(), "role"))
                .orElseThrow();
    }

    private CreatePropertyDefinitionMutation property(String name, PropertyType type, PropertyCardinality cardinality) {
        return new CreatePropertyDefinitionMutation(name, "Coordinator integration test fixture", type, cardinality, PropertyUsage.OPTIONAL, false);
    }

    private CreatePropertyGroupDefinitionMutation group(String name, CreatePropertyDefinitionMutation... properties) {
        return new CreatePropertyGroupDefinitionMutation(name, "Coordinator integration test fixture", List.of(properties), List.of());
    }

    private AdminItemDefinitionView findItem(SchemaService schemaService, String name) {
        return schemaService.getAdminSchema().items().stream()
                .filter(item -> item.name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private UUID findProperty(List<AdminPropertyDefinitionView> properties, String name) {
        return properties.stream()
                .filter(p -> p.name().equals(name))
                .findFirst()
                .map(AdminPropertyDefinitionView::id)
                .orElseThrow();
    }

    // DefaultPipelineInitializer (see its own class comment) auto-creates a no-op pipeline for every
    // item type the moment it exists, including productTypeId/contributorTypeId above -- call this
    // from a test's own @BeforeEach before it creates its own pipeline against either, restoring the
    // pristine, pipeline-less item type those tests were already written to assume. Idempotent (and
    // cheap) past the first call: once a test's own pipeline replaces the auto-created one, there's
    // nothing left for a later call to find.
    public void removeAutoCreatedPipelines() {
        pipelineStore.findByItemTypeId(productTypeId).ifPresent(p -> pipelineStore.deletePipeline(p.id()));
        pipelineStore.findByItemTypeId(contributorTypeId).ifPresent(p -> pipelineStore.deletePipeline(p.id()));
    }

    public UUID productTypeId() {
        return productTypeId;
    }

    public UUID contributorTypeId() {
        return contributorTypeId;
    }

    public UUID linkTypeId() {
        return linkTypeId;
    }

    public UUID productPerspectiveId() {
        return productPerspectiveId;
    }

    public UUID contributorPerspectiveId() {
        return contributorPerspectiveId;
    }

    public UUID namePropertyId() {
        return namePropertyId;
    }

    public UUID contributorNamePropertyId() {
        return contributorNamePropertyId;
    }

    public UUID colorPropertyId() {
        return colorPropertyId;
    }

    public UUID rolePropertyId() {
        return rolePropertyId;
    }

    public UUID dimensionsWidthPropertyId() {
        return dimensionsWidthPropertyId;
    }

    public UUID dimensionsHeightPropertyId() {
        return dimensionsHeightPropertyId;
    }
}
