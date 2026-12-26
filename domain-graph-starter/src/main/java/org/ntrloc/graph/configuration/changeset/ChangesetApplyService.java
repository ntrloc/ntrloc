/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.configuration.access.category.ChangesetCategoryService;
import org.ntrloc.graph.configuration.access.group.ChangesetUserService;
import org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelineService;
import org.ntrloc.graph.configuration.access.role.ChangesetRoleService;
import org.ntrloc.graph.configuration.changeset.ChangesetRecord.Status;
import org.ntrloc.graph.configuration.changeset.ChangesetService.ChangesetConflictException;
import org.ntrloc.graph.configuration.changeset.ChangesetService.ChangesetNotFoundException;
import org.ntrloc.graph.configuration.changelog.ChangeEntries;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Applying a changeset to live, or discarding it: all or nothing. Applying writes what it holds to live through the
 * services that own it (groups, memberships); the changeset keeps its changes as the record.
 */
@Service
public class ChangesetApplyService {

    /**
     * What applying a changeset did, by family.
     *
     * @param changeset the changeset, now applied
     * @param groups the group changes
     * @param memberships the membership changes
     * @param roles the role changes
     * @param categories the category changes
     * @param pipelines the pipeline changes
     */
    public record AppliedChangeset(ChangesetRecord changeset, List<ChangesetUserService.AppliedGroupChange> groups,
                                   List<ChangesetUserService.AppliedMembership> memberships, List<ChangesetRoleService.Applied> roles,
                                   List<ChangesetCategoryService.Applied> categories, List<ChangesetPipelineService.Applied> pipelines) {}

    private final ChangesetService changesets;
    private final ChangesetUserService changesetUserService;
    private final ChangesetRoleService changesetRoleService;
    private final ChangesetCategoryService changesetCategoryService;
    private final ChangesetPipelineService changesetPipelineService;

    /**
     * Creates the service.
     *
     * @param changesets the registry
     * @param changesetUserService applies group and membership changes
     * @param changesetRoleService applies role changes
     * @param changesetCategoryService applies category changes
     * @param changesetPipelineService applies pipeline changes
     */
    public ChangesetApplyService(ChangesetService changesets, ChangesetUserService changesetUserService, ChangesetRoleService changesetRoleService,
                                 ChangesetCategoryService changesetCategoryService, ChangesetPipelineService changesetPipelineService) {
        this.changesetCategoryService = changesetCategoryService;
        this.changesetPipelineService = changesetPipelineService;
        this.changesets = changesets;
        this.changesetUserService = changesetUserService;
        this.changesetRoleService = changesetRoleService;
    }

    /**
     * Discards the changeset, from where it may be worked on: its sandbox while attached (which then shows live as it
     * is), live while detached.
     *
     * @param scope the changeset, from where it's addressed
     * @return the changeset, now discarded
     */
    @Transactional
    public ChangesetRecord discard(ChangesetScope scope) {
        NtrlocPrincipal admin = scope.user();
        UUID changesetId = scope.changesetId();
        ChangesetService.requireAdmin(admin);
        var changeset = changesets.lockOpen(changesetId).orElseThrow(ChangesetNotFoundException::new);
        changesets.requireWorkableFrom(changeset, scope.sandboxId());
        var closed = changesets.close(changesetId, Status.DISCARDED, admin);
        changesetUserService.changesetClosed(changesetId);
        return closed;
    }

    /**
     * Applies the changeset to live: from live, once it's detached.
     *
     * @param scope the changeset, from live
     * @return what applying it did
     */
    @Transactional
    public AppliedChangeset apply(ChangesetScope scope) {
        NtrlocPrincipal admin = scope.user();
        UUID changesetId = scope.changesetId();
        ChangesetService.requireAdmin(admin);
        var changeset = changesets.lockOpen(changesetId).orElseThrow(ChangesetNotFoundException::new);
        changesets.attachmentOf(changesetId).ifPresent(a -> {
            throw new ChangesetService.ChangesetAttachedException("\"" + changeset.name() + "\" is attached to sandbox \"" + a.sandboxName()
                    + "\": close the sandbox, then apply it from live");
        });
        // Checked here, inside apply's transaction, where it's current.
        int items = changesetUserService.unreconciled(changesetId, changeset.changelogPosition()) + changesetRoleService.unreconciled(changesetId)
                + changesetCategoryService.unreconciled(changesetId) + changesetPipelineService.unreconciled(changesetId);
        if (items > 0) throw new ChangesetConflictException(unreconciledMessage(items));
        List<ChangesetUserService.AppliedGroupChange> groups = new ArrayList<>();
        List<ChangesetUserService.AppliedMembership> memberships = new ArrayList<>();
        List<ChangesetRoleService.Applied> roles = new ArrayList<>();
        List<ChangesetCategoryService.Applied> categories = new ArrayList<>();
        List<ChangesetPipelineService.Applied> pipelines = new ArrayList<>();
        try {
            // Live's changelog entries for these writes say they came from the changeset. Groups first, so
            // memberships and role assignments find the groups the changeset makes; categories before the roles and
            // pipelines that name them, and deleted after they've let go; group deletions last.
            ChangeEntries.withSource("changeset '" + changeset.name() + "'", () -> {
                groups.addAll(changesetUserService.applyGroupChanges(changesetId));
                memberships.addAll(changesetUserService.applyMemberships(changesetId));
                categories.addAll(changesetCategoryService.apply(changesetId));
                roles.addAll(changesetRoleService.apply(changesetId));
                pipelines.addAll(changesetPipelineService.apply(changesetId, admin.id()));
                categories.addAll(changesetCategoryService.applyDeletes(changesetId));
                groups.addAll(changesetUserService.applyDeletes(changesetId));
            });
        } catch (DataIntegrityViolationException e) {
            throw new ChangesetConflictException("Live changed while the changeset was being applied: try again");
        }
        var closed = changesets.close(changesetId, Status.APPLIED, admin);
        changesetUserService.changesetClosed(changesetId);
        return new AppliedChangeset(closed, groups, memberships, roles, categories, pipelines);
    }

    /** E.g. "3 changes need reconciling with live before the changeset can be applied". */
    private static String unreconciledMessage(int groupItems) {
        return (groupItems == 1 ? "1 change needs" : groupItems + " changes need") + " reconciling with live before the changeset can be applied";
    }
}
