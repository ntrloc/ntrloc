/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import org.ntrloc.graph.configuration.changeset.ChangesetScope;
import org.ntrloc.graph.runtime.error.ErrorResponses;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Category decision pipelines as a changeset has them: the shapes of /api/admin/category-decision-pipelines, at
 * /api/changesets/{changesetId}/pipelines, admins only (ChangesetScope). One per item type, read with its version and
 * saved whole sending that version back in the data.
 */
@RestController
@RequestMapping({"/api/changesets/{changesetId}/pipelines", "/api/sandbox/{sandboxId}/changeset/pipelines"})
public class ChangesetPipelineAdminController {

    /**
     * id: live's pipeline.
     *
     * @param id live's pipeline
     * @param itemTypeId the item type
     * @param pipeline the pipeline
     * @param layout how it is drawn
     * @param version its version
     */
    public record PipelineView(UUID id, UUID itemTypeId, Pipeline pipeline, PipelineLayout layout, String version) {}

    /**
     * A pipeline to save whole.
     *
     * @param pipeline the pipeline
     * @param layout how it is drawn
     * @param version the version it was read at
     */
    public record SaveBody(Pipeline pipeline, PipelineLayout layout, String version) {}

    private final ChangesetPipelineService pipelines;
    private final ObjectMapper objectMapper;

    /**
     * Creates the controller.
     *
     * @param pipelines the changeset's pipelines
     * @param objectMapper reads the pipelines
     */
    public ChangesetPipelineAdminController(ChangesetPipelineService pipelines, ObjectMapper objectMapper) {
        this.pipelines = pipelines;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    List<PipelineView> list(ChangesetScope scope) {
        return pipelines.pipelines(scope.changesetId()).byItemType().keySet().stream()
                .map(t -> view(pipelines.pipeline(scope.changesetId(), t).orElseThrow())).toList();
    }

    @GetMapping("/by-item-type/{itemTypeId}")
    PipelineView get(ChangesetScope scope, @PathVariable UUID itemTypeId) {
        return pipelines.pipeline(scope.changesetId(), itemTypeId).map(ChangesetPipelineAdminController::view).orElseThrow(this::notFound);
    }

    /** Read raw, as blocks and conditions the editor has added come with refIds rather than ids (PipelineRefIds). */
    @PutMapping("/by-item-type/{itemTypeId}")
    PipelineView save(ChangesetScope scope, @PathVariable UUID itemTypeId, @RequestBody JsonNode json) {
        SaveBody body = read(json);
        if (body.pipeline() == null) throw new IllegalArgumentException("pipeline is required");
        if (body.version() == null || body.version().isBlank()) throw new IllegalArgumentException("version is required: the pipeline's, as it was read");
        PipelineLayout layout = body.layout() != null ? body.layout() : new PipelineLayout(Map.of(), Map.of());
        return pipelines.save(scope, itemTypeId, body.pipeline(), layout, body.version())
                .map(ChangesetPipelineAdminController::view).orElseThrow(this::notFound);
    }

    private SaveBody read(JsonNode json) {
        try {
            return objectMapper.treeToValue(PipelineRefIds.resolve(json), SaveBody.class);
        } catch (JacksonException e) {
            // Our own validation (e.g. a pipeline's constructor) says what's wrong; Jackson's own words name classes.
            Throwable cause = e;
            while (cause.getCause() != null) cause = cause.getCause();
            String reason = ErrorResponses.thrownByThisApp(cause) ? cause.getMessage() : "The pipeline in the request isn't valid.";
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, reason, e);
        }
    }

    private static PipelineView view(ChangesetPipelineService.VersionedPipeline v) {
        var p = v.pipeline();
        return new PipelineView(p.pipelineId(), p.itemTypeId(), p.pipeline(), p.layout(), v.version());
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "no pipeline for this item type");
    }
}
