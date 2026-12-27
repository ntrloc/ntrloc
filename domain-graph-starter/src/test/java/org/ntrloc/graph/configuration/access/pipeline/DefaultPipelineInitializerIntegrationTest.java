/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord;
import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.Route;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** A new concrete item type starts with a category of its own, which its pipeline adds to every item. */
class DefaultPipelineInitializerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private CategoryDecisionPipelineStoreReader pipelines;

    @Autowired
    private CategoryStoreReader categories;

    @Autowired
    private AccessService accessService;

    @Test
    void aConcreteTypeGetsADefaultCategoryThatItsPipelineAdds() {
        UUID coverId = createItemType("Cover", false);

        CategoryRecord category = onlyCategoryOf(coverId);
        assertThat(category.name()).isEqualTo("Default Cover");
        assertThat(category.scopeKind()).isEqualTo("ITEM_TYPE");

        Pipeline pipeline = pipelineOf(coverId);
        assertThat(pipeline.carrierBlocks()).hasSize(1);
        AddCategories add = (AddCategories) pipeline.carrierBlocks().getFirst();
        assertThat(add.categoryIds()).containsExactly(category.id());
        assertThat(pipeline.routes()).containsExactly(
                new Route(pipeline.start().id(), List.of(add.id())),
                new Route(add.id(), List.of(pipeline.end().id())));
    }

    @Test
    void theCategoryNameFollowsTheTypeNameAsWritten() {
        UUID id = createItemType("ISBN Record", false);

        assertThat(onlyCategoryOf(id).name()).isEqualTo("Default ISBN Record");
    }

    @Test
    void anAbstractTypeGetsNoCategoryAndAPipelineThatDecidesNothing() {
        UUID publicationId = createItemType("Publication", true);

        assertThat(categoriesOf(publicationId)).isEmpty();
        Pipeline pipeline = pipelineOf(publicationId);
        assertThat(pipeline.carrierBlocks()).isEmpty();
        assertThat(pipeline.routes()).containsExactly(new Route(pipeline.start().id(), List.of(pipeline.end().id())));
    }

    @Test
    void aTakenNameGetsANumber() {
        accessService.createCategory("Default Poster", null, "ITEM_TYPE", UUID.randomUUID());
        accessService.createCategory("Default Poster (2)", null, "ITEM_TYPE", UUID.randomUUID());

        UUID posterId = createItemType("Poster", false);

        assertThat(onlyCategoryOf(posterId).name()).isEqualTo("Default Poster (3)");
    }

    private UUID createItemType(String name, boolean abstractType) {
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, null, List.of(), null, abstractType, null)));
        return schemaService.getAdminSchema().items().stream()
                .filter(item -> item.name().equals(name)).map(AdminItemDefinitionView::id).findFirst().orElseThrow();
    }

    private List<CategoryRecord> categoriesOf(UUID itemTypeId) {
        return categories.getAllCategories().stream().filter(c -> itemTypeId.equals(c.scopeId())).toList();
    }

    private CategoryRecord onlyCategoryOf(UUID itemTypeId) {
        List<CategoryRecord> found = categoriesOf(itemTypeId);
        assertThat(found).hasSize(1);
        return found.getFirst();
    }

    private Pipeline pipelineOf(UUID itemTypeId) {
        return pipelines.findByItemTypeId(itemTypeId).orElseThrow().pipeline();
    }
}
