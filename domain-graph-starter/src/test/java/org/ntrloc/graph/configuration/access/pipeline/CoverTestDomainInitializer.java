/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.runtime.startup.DomainInitializer;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Products and their Covers (docs/ntrloc-pipeline-links-plan.md): a Cover has exactly one Product, a Product at most one
 * Cover; the link between them says whether it's `approved`.
 */
@Component
@ConditionalOnProperty(prefix = "graph.test", name = "seed-data", havingValue = "true")
public class CoverTestDomainInitializer implements DomainInitializer, ApplicationRunner {

    public static final String PRODUCT = "CoverTestProduct";
    public static final String COVER = "CoverTestCover";

    private final SchemaService schemaService;
    private final CategoryDecisionPipelineStore pipelineStore;

    private UUID productTypeId;
    private UUID coverTypeId;
    private UUID embargoedPropertyId;
    private UUID productPerspectiveId;
    private UUID approvedLinkPropertyId;

    public CoverTestDomainInitializer(SchemaService schemaService, CategoryDecisionPipelineStore pipelineStore) {
        this.schemaService = schemaService;
        this.pipelineStore = pipelineStore;
    }

    @Override
    public void run(ApplicationArguments args) {
        initSchema(schemaService);
    }

    @Override
    public void initSchema(SchemaService schemaService) {
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(PRODUCT, "Cover test fixture",
                List.of(property("title", PropertyType.STRING), property("embargoed", PropertyType.BOOLEAN)), null, false, null)));
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(COVER, "Cover test fixture",
                List.of(property("title", PropertyType.STRING)), null, false, null)));
        productTypeId = findItem(PRODUCT).id();
        coverTypeId = findItem(COVER).id();
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(property("approved", PropertyType.BOOLEAN)), List.of(
                new CreatePerspectiveDefinitionMutation(coverTypeId, "product", "desc", 1, 1),
                new CreatePerspectiveDefinitionMutation(productTypeId, "cover", "desc", 0, 1)))));
        embargoedPropertyId = findItem(PRODUCT).properties().stream().filter(p -> p.name().equals("embargoed")).findFirst().orElseThrow().id();
        productPerspectiveId = findItem(COVER).links().get("product").getFirst().id();
        UUID linkId = findItem(COVER).links().get("product").getFirst().linkId();
        approvedLinkPropertyId = schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(linkId)).findFirst().orElseThrow()
                .properties().getFirst().id();
    }

    private static CreatePropertyDefinitionMutation property(String name, PropertyType type) {
        return new CreatePropertyDefinitionMutation(name, "Cover test fixture", type, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false);
    }

    private AdminItemDefinitionView findItem(String name) {
        return schemaService.getAdminSchema().items().stream().filter(item -> item.name().equals(name)).findFirst().orElseThrow();
    }

    /** DefaultPipelineInitializer gives every new type a pipeline; a test replaces the Cover's with its own. */
    public void removeCoverPipeline() {
        pipelineStore.findByItemTypeId(coverTypeId).ifPresent(p -> pipelineStore.deletePipeline(p.id()));
    }

    public UUID productTypeId() {
        return productTypeId;
    }

    public UUID propertyId(String itemType, String property) {
        return findItem(itemType).properties().stream().filter(p -> p.name().equals(property)).findFirst().orElseThrow().id();
    }

    public UUID coverTypeId() {
        return coverTypeId;
    }

    public UUID embargoedPropertyId() {
        return embargoedPropertyId;
    }

    public UUID productPerspectiveId() {
        return productPerspectiveId;
    }

    public UUID approvedLinkPropertyId() {
        return approvedLinkPropertyId;
    }
}
