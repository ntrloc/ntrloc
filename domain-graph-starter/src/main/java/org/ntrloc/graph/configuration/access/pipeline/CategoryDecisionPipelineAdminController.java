/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStoreReader.PipelineRecord;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * Category decision pipelines in live, one per item type, read-only: they change only through a changeset. The graph
 * travels as the org.ntrloc.graph.configuration.access.lang.Pipeline JSON its sealed-interface Jackson annotations
 * give.
 */
@RestController
@RequestMapping("/api/admin/category-decision-pipelines")
public class CategoryDecisionPipelineAdminController {

    /**
     * A pipeline.
     *
     * @param id the pipeline
     * @param itemTypeId the item type
     * @param pipeline the pipeline
     * @param layout how it is drawn
     */
    public record PipelineView(UUID id, UUID itemTypeId, Pipeline pipeline, PipelineLayout layout) {}

    private final CategoryDecisionPipelineStoreReader store;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param store reads the pipelines
     * @param principalResolver who is asking
     */
    public CategoryDecisionPipelineAdminController(CategoryDecisionPipelineStoreReader store, ExternalPrincipalResolver principalResolver) {
        this.store = store;
        this.principalResolver = principalResolver;
    }

    @GetMapping
    List<PipelineView> listPipelines(Authentication authentication) {
        requireAdmin(authentication);
        return store.getAllPipelines().stream().map(this::toView).toList();
    }

    @GetMapping("/{id}")
    PipelineView getPipeline(@PathVariable UUID id, Authentication authentication) {
        requireAdmin(authentication);
        return store.findById(id).map(this::toView)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such pipeline"));
    }

    /**
     * The admin UI's primary lookup -- an item type has at most one pipeline, so this is the surface it actually uses,
     * rather than fetching the full list and filtering client-side.
     */
    @GetMapping("/by-item-type/{itemTypeId}")
    PipelineView getPipelineForItemType(@PathVariable UUID itemTypeId, Authentication authentication) {
        requireAdmin(authentication);
        return store.findByItemTypeId(itemTypeId).map(this::toView)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No pipeline for this item type"));
    }

    private PipelineView toView(PipelineRecord row) {
        return new PipelineView(row.id(), row.itemTypeId(), row.pipeline(), row.layout());
    }

    private void requireAdmin(Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        if (!principal.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can manage category decision pipelines");
        }
    }
}
