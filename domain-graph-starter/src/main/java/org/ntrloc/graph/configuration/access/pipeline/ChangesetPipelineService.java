/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import org.ntrloc.graph.configuration.changeset.ChangesetChangeLog;
import org.ntrloc.graph.configuration.changeset.ChangesetIdMap;
import org.ntrloc.graph.configuration.changeset.ChangesetScope;
import org.ntrloc.graph.configuration.changeset.ChangesetService;
import org.ntrloc.graph.configuration.changeset.OverrideReason;
import org.ntrloc.graph.configuration.changeset.OverrideResolution;
import org.ntrloc.graph.configuration.access.category.ChangesetCategories;
import org.ntrloc.graph.configuration.access.category.ChangesetCategoryStoreReader;
import org.ntrloc.graph.configuration.changeset.ChangesetService.ChangesetNotFoundException;

import org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelineStoreReader.PipelineOverride;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Category decision pipelines in a changeset: one per item type, each saved whole -- graph and layout -- as an override
 * with its live base, against its version; what the changeset changes and what needs reconciling with live; and
 * applying it, through PipelineService. Every item type has a pipeline, so a changeset changes one, never makes or
 * deletes one. The only writer of ChangesetPipelineStore.
 */
@Service
public class ChangesetPipelineService {

    /** How a pipeline the changeset changes stands against live. */
    public enum ReasonKind {
        /** Live changed the pipeline since the changeset's change was made: keep the changeset's, or take live's. */
        CONFLICT,
        /** The item type is gone, and its pipeline with it. */
        TYPE_GONE,
        /** It names a category the changeset doesn't have (deleted since). */
        INVALID
    }

    /**
     * A pipeline as the changeset has it, with its version (an opaque token).
     *
     * @param pipeline the pipeline
     * @param version its version
     */
    public record VersionedPipeline(ChangesetPipelines.Entry pipeline, String version) {}

    /**
     * A pipeline the changeset changes, with anything to settle.
     *
     * @param itemTypeId the item type
     * @param reconcile what to settle
     * @param version its version
     */
    public record PipelineChange(UUID itemTypeId, List<OverrideReason> reconcile, String version) {}

    /**
     * One applied change: APPLIED, or DROPPED (the item type was gone).
     *
     * @param itemTypeId the item type
     * @param outcome APPLIED, or DROPPED when the item type was gone
     */
    public record Applied(UUID itemTypeId, String outcome) {}

    private static final String PIPELINE_EDIT = "pipeline.updated";

    private final ChangesetPipelineStoreWriter store;
    private final CategoryDecisionPipelineStoreReader livePipelines;
    private final CategoryStoreReader liveCategories;
    private final ChangesetCategoryStoreReader categoryOverrides;
    private final PipelineService pipelineService;
    private final ChangeLog changeLog;
    private final ChangesetChangeLog changesetLog;
    private final ChangesetService changesets;

    /**
     * Creates the service.
     *
     * @param store stores the changeset's overrides
     * @param livePipelines live's pipelines
     * @param liveCategories live's categories
     * @param categoryOverrides the changeset's category overrides
     * @param pipelineService writes pipelines to live
     * @param changeLog the live changelog
     * @param changesetLog the changeset's log
     * @param changesets the changeset registry
     */
    public ChangesetPipelineService(ChangesetPipelineStoreWriter store, CategoryDecisionPipelineStoreReader livePipelines,
                                    CategoryStoreReader liveCategories, ChangesetCategoryStoreReader categoryOverrides,
                                    PipelineService pipelineService, ChangeLog changeLog, ChangesetChangeLog changesetLog,
                                    ChangesetService changesets) {
        this.store = store;
        this.livePipelines = livePipelines;
        this.liveCategories = liveCategories;
        this.categoryOverrides = categoryOverrides;
        this.pipelineService = pipelineService;
        this.changeLog = changeLog;
        this.changesetLog = changesetLog;
        this.changesets = changesets;
    }

    // --- Reading ---

    /**
     * The pipelines as the changeset has them.
     *
     * @param changesetId the changeset
     * @return the pipelines
     */
    public ChangesetPipelines pipelines(UUID changesetId) {
        return ChangesetPipelines.of(livePipelines.getAllPipelines(), store.pipelineOverrides(changesetId));
    }

    /**
     * An item type's pipeline as the changeset has it, with its version.
     *
     * @param changesetId the changeset
     * @param itemTypeId the item type
     * @return the pipeline, or empty
     */
    public Optional<VersionedPipeline> pipeline(UUID changesetId, UUID itemTypeId) {
        return pipelines(changesetId).find(itemTypeId).map(p -> new VersionedPipeline(p, changesets.versionOf(changesetId, PipelineService.key(itemTypeId))));
    }

    // --- Changing ---

    /**
     * Saves an item type's pipeline whole against the version it was read at. Refused (IllegalArgumentException) with an
     * output leading nowhere or a category the changeset doesn't have. Empty when the type has no pipeline.
     *
     * @param scope the changeset
     * @param itemTypeId the item type
     * @param pipeline the pipeline
     * @param layout how it is drawn
     * @param version the version it was read at
     * @return the pipeline, or empty
     */
    @Transactional
    public Optional<VersionedPipeline> save(ChangesetScope scope, UUID itemTypeId, Pipeline pipeline, PipelineLayout layout,
                                            String version) {
        if (pipelines(scope.changesetId()).find(itemTypeId).isEmpty()) return Optional.empty();
        PipelineService.requireOutputsLead(pipeline);
        PipelineService.requireKnownCategories(pipeline, categories(scope.changesetId()).ids());
        pipelineService.requireKnownProperties(pipeline);
        String newVersion = changesets.holdForChange(scope, PipelineService.key(itemTypeId), version);
        long base = override(scope.changesetId(), itemTypeId).map(PipelineOverride::basePosition).orElseGet(changeLog::latestPosition);
        store.putPipeline(scope.changesetId(), new PipelineOverride(itemTypeId, pipeline, layout, base));
        changesetLog.append(scope.changesetId(), PIPELINE_EDIT, PipelineService.key(itemTypeId), List.of(itemTypeId), null, Map.of());
        return pipeline(scope.changesetId(), itemTypeId).map(p -> new VersionedPipeline(p.pipeline(), newVersion));
    }

    // --- Against live ---

    /**
     * The pipelines the changeset changes, with anything to settle.
     *
     * @param changesetId the changeset
     * @return the changes
     */
    public List<PipelineChange> changes(UUID changesetId) {
        List<UUID> known = categories(changesetId).ids();
        List<PipelineChange> changes = new ArrayList<>();
        for (PipelineOverride o : store.pipelineOverrides(changesetId)) {
            changes.add(new PipelineChange(o.itemTypeId(), reasons(o, known), changesets.versionOf(changesetId, PipelineService.key(o.itemTypeId()))));
        }
        return changes;
    }

    /**
     * How many of its pipeline changes have something to settle.
     *
     * @param changesetId the changeset
     * @return how many
     */
    public int unreconciled(UUID changesetId) {
        return changes(changesetId).stream().mapToInt(c -> c.reconcile().size()).sum();
    }

    /**
     * KEEP: the changeset's pipeline stands, based on live as it is now. USE_LIVE or ABANDON: the change goes.
     *
     * @param scope the changeset
     * @param itemTypeId the item type
     * @param resolution how to settle it
     * @param version the version it was read at
     * @return the new version
     */
    @Transactional
    public String reconcile(ChangesetScope scope, UUID itemTypeId, OverrideResolution resolution, String version) {
        String newVersion = changesets.holdForChange(scope, PipelineService.key(itemTypeId), version);
        PipelineOverride o = override(scope.changesetId(), itemTypeId).orElseThrow(ChangesetNotFoundException::new);
        if (resolution == OverrideResolution.KEEP) {
            if (livePipelines.findByItemTypeId(itemTypeId).isEmpty()) throw new IllegalArgumentException("the item type is gone: abandon the change");
            store.putPipeline(scope.changesetId(), new PipelineOverride(itemTypeId, o.pipeline(), o.layout(), changeLog.latestPosition()));
        } else {
            store.removePipeline(scope.changesetId(), itemTypeId);
        }
        changesetLog.append(scope.changesetId(), "pipeline.reconciled", PipelineService.key(itemTypeId), List.of(itemTypeId), null,
                Map.of("resolution", resolution.name()));
        return newVersion;
    }

    // --- Applying ---

    /**
     * Writes the changeset's pipelines to live through PipelineService, by {@code admin} (part of ChangesetApplyService.apply's transaction).
     *
     * @param changesetId the changeset
     * @param admin the admin applying it
     * @return what was applied
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Applied> apply(UUID changesetId, UUID admin) {
        List<Applied> applied = new ArrayList<>();
        for (PipelineOverride o : store.pipelineOverrides(changesetId)) {
            boolean saved = pipelineService.save(o.itemTypeId(), o.pipeline(), o.layout(), admin).isPresent();
            applied.add(new Applied(o.itemTypeId(), saved ? "APPLIED" : "DROPPED"));
        }
        return applied;
    }

    // --- Helpers ---

    private List<OverrideReason> reasons(PipelineOverride o, List<UUID> knownCategories) {
        List<OverrideReason> reasons = new ArrayList<>();
        if (livePipelines.findByItemTypeId(o.itemTypeId()).isEmpty()) {
            reasons.add(OverrideReason.of(ReasonKind.TYPE_GONE, "Live has deleted this item type.", OverrideResolution.ABANDON));
            return reasons;
        }
        boolean changedInLive = changeLog.entriesFor(PipelineService.key(o.itemTypeId()), o.basePosition()).stream()
                .anyMatch(e -> PIPELINE_EDIT.equals(e.kind()));
        if (changedInLive) {
            reasons.add(OverrideReason.of(ReasonKind.CONFLICT, "Live has changed this pipeline since the changeset's change was made.",
                    OverrideResolution.KEEP, OverrideResolution.USE_LIVE));
        }
        if (!knownCategories.containsAll(o.pipeline().categoryIds())) {
            reasons.add(OverrideReason.of(ReasonKind.INVALID, "It names a category that no longer exists.", OverrideResolution.ABANDON));
        }
        return reasons;
    }

    private ChangesetCategories categories(UUID changesetId) {
        return ChangesetCategories.of(liveCategories.getAllCategories(), categoryOverrides.categoryOverrides(changesetId));
    }

    private Optional<PipelineOverride> override(UUID changesetId, UUID itemTypeId) {
        return store.pipelineOverrides(changesetId).stream().filter(o -> o.itemTypeId().equals(itemTypeId)).findFirst();
    }

    // --- Cloning ---

    /**
     * Copies the changeset's pipeline overrides into its clone, naming created categories by their new ids.
     *
     * @param original the original
     * @param clone the clone
     * @param ids the clone's new ids
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void copyInto(UUID original, UUID clone, ChangesetIdMap ids) {
        for (PipelineOverride o : store.pipelineOverrides(original)) {
            store.putPipeline(clone, new PipelineOverride(o.itemTypeId(), ids.value(o.pipeline(), Pipeline.class), o.layout(), o.basePosition()));
        }
    }
}
