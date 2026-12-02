package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.access.Pipeline;
import org.ntrloc.graph.access.PipelineLayout;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryDecisionPipelineStore;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryDecisionPipelineStore.PipelineRow;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

// Category decision pipeline CRUD -- the pipeline-model admin surface, successor to the retired
// CategoryAdminController rule endpoints (/api/admin/categories/rules). Raw JSON for now: a caller
// submits/receives the full org.ntrloc.graph.access.Pipeline graph as-is, relying on its own
// sealed-interface Jackson annotations to (de)serialize through WebFlux's codecs -- there's no
// visual editor yet (see CategoryDecisionPipelineStore's own comment), so this is script/API
// authoring only until one exists.
//
// No name anywhere here -- a pipeline is identified by the item type it belongs to (one-to-one, see
// the store's own comment), not by an admin-chosen label.
@RestController
@RequestMapping("/api/admin/category-decision-pipelines")
public class CategoryDecisionPipelineAdminController {

    public record PipelineView(UUID id, UUID itemTypeId, boolean enabled, Pipeline pipeline, PipelineLayout layout) {}

    // layout is nullable -- a caller authoring raw JSON (no editor yet) shouldn't have to spell out
    // an empty one; absent means "no layout yet" and is normalized to empty positions below.
    public record CreatePipelineRequest(UUID itemTypeId, Pipeline pipeline, PipelineLayout layout) {}

    public record UpdatePipelineRequest(Pipeline pipeline, boolean enabled, PipelineLayout layout) {}

    private final CategoryDecisionPipelineStore store;
    private final ExternalPrincipalResolver principalResolver;
    private final ObjectMapper objectMapper;

    public CategoryDecisionPipelineAdminController(CategoryDecisionPipelineStore store, ExternalPrincipalResolver principalResolver,
                                                 ObjectMapper objectMapper) {
        this.store = store;
        this.principalResolver = principalResolver;
        this.objectMapper = objectMapper;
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

    // The admin UI's primary lookup -- an item type has at most one pipeline, so this is the
    // surface it actually uses, rather than fetching the full list and filtering client-side.
    @GetMapping("/by-item-type/{itemTypeId}")
    PipelineView getPipelineForItemType(@PathVariable UUID itemTypeId, Authentication authentication) {
        requireAdmin(authentication);
        return store.findByItemTypeId(itemTypeId).map(this::toView)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No pipeline for this item type"));
    }

    @PostMapping
    PipelineView createPipeline(@RequestBody CreatePipelineRequest body, Authentication authentication) {
        requireAdmin(authentication);
        if (body.itemTypeId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "itemTypeId is required");
        }
        if (body.pipeline() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "pipeline is required");
        }
        requireOutputsLead(body.pipeline());
        try {
            return toView(store.createPipeline(body.itemTypeId(), body.pipeline(), orEmpty(body.layout())));
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This item type already has a pipeline", e);
        }
    }

    // Read raw, as blocks and conditions the editor has added come with refIds rather than ids -- see
    // PipelineRefIds.
    @PutMapping("/{id}")
    PipelineView updatePipeline(@PathVariable UUID id, @RequestBody JsonNode json, Authentication authentication) {
        requireAdmin(authentication);
        UpdatePipelineRequest body = readUpdate(json);
        if (body.pipeline() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "pipeline is required");
        }
        requireOutputsLead(body.pipeline());
        return toView(store.updatePipeline(id, body.pipeline(), body.enabled(), orEmpty(body.layout()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This pipeline was deleted by someone else.")));
    }

    private UpdatePipelineRequest readUpdate(JsonNode json) {
        try {
            return objectMapper.treeToValue(PipelineRefIds.resolve(json), UpdatePipelineRequest.class);
        } catch (JacksonException e) {
            Throwable cause = e;
            while (cause.getCause() != null) cause = cause.getCause();
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, cause.getMessage(), e);
        }
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deletePipeline(@PathVariable UUID id, Authentication authentication) {
        requireAdmin(authentication);
        store.deletePipeline(id);
    }

    private static void requireOutputsLead(Pipeline pipeline) {
        List<String> loose = pipeline.outputsLeadingNowhere();
        if (!loose.isEmpty()) {
            throw new IllegalArgumentException("Every output must lead somewhere; these don't: " + String.join(", ", loose));
        }
    }

    private PipelineView toView(PipelineRow row) {
        return new PipelineView(row.id(), row.itemTypeId(), row.enabled(), row.pipeline(), row.layout());
    }

    private PipelineLayout orEmpty(PipelineLayout layout) {
        return layout != null ? layout : new PipelineLayout(Map.of(), Map.of());
    }

    private void requireAdmin(Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        if (!principal.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can manage category decision pipelines");
        }
    }
}
