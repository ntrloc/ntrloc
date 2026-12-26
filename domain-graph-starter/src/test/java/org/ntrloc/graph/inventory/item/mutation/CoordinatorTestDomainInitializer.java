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

/**
 * The coordinator and mutation tests' fixture, made through SchemaService as an admin's edits would be. Product and
 * Contributor each have their own "name" property: types never share one.
 */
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

    /** Removes the do-nothing pipelines every type gets, for tests that make their own; harmless to call again. */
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
