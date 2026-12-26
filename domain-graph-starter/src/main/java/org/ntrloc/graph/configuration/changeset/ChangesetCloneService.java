/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.configuration.access.category.ChangesetCategoryService;
import org.ntrloc.graph.configuration.access.group.ChangesetUserService;
import org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelineService;
import org.ntrloc.graph.configuration.access.role.ChangesetRoleService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Cloning a changeset, from where it's worked on: live while it's detached, its sandbox while attached. The clone
 * starts detached in live, with the same overrides and the same bases, so it reconciles with live exactly as the
 * original would; groups, roles and categories the original creates get new ids, and everything naming them
 * (memberships, assignments, roles' categories, pipelines, element keys) follows. From then on the two are separate:
 * applying one reaches the other as a live change.
 */
@Service
public class ChangesetCloneService {

    private final ChangesetService changesets;
    private final ChangesetUserService users;
    private final ChangesetRoleService roles;
    private final ChangesetCategoryService categories;
    private final ChangesetPipelineService pipelines;

    /**
     * Creates the service.
     *
     * @param changesets the registry
     * @param users copies group and membership changes
     * @param roles copies role changes
     * @param categories copies category changes
     * @param pipelines copies pipeline changes
     */
    public ChangesetCloneService(ChangesetService changesets, ChangesetUserService users, ChangesetRoleService roles,
                                 ChangesetCategoryService categories, ChangesetPipelineService pipelines) {
        this.changesets = changesets;
        this.users = users;
        this.roles = roles;
        this.categories = categories;
        this.pipelines = pipelines;
    }

    /**
     * The clone, named {@code name}. The original is locked meanwhile, so it's copied as one moment of it.
     *
     * @param scope the original
     * @param name the clone's name
     * @return the clone
     */
    @Transactional
    public ChangesetRecord cloneChangeset(ChangesetScope scope, String name) {
        ChangesetService.requireAdmin(scope.user());
        UUID original = scope.changesetId();
        var changeset = changesets.lockOpen(original).orElseThrow(ChangesetService.ChangesetNotFoundException::new);
        changesets.requireWorkableFrom(changeset, scope.sandboxId());
        Map<UUID, UUID> created = new HashMap<>();
        users.createdGroupIds(original).forEach(id -> created.put(id, UUID.randomUUID()));
        roles.createdRoleIds(original).forEach(id -> created.put(id, UUID.randomUUID()));
        categories.createdCategoryIds(original).forEach(id -> created.put(id, UUID.randomUUID()));
        ChangesetIdMap ids = new ChangesetIdMap(created);

        var clone = changesets.startClone(changeset, name, scope.user(), ids);
        users.copyInto(original, clone.id(), ids);
        categories.copyInto(original, clone.id(), ids);
        roles.copyInto(original, clone.id(), ids);
        pipelines.copyInto(original, clone.id(), ids);
        changesets.copyLiveChangeAcknowledgements(original, clone.id());
        return clone;
    }
}
