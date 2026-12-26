/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.configuration.access.category.ChangesetCategoryService;
import org.ntrloc.graph.configuration.access.group.ChangesetUserService;
import org.ntrloc.graph.configuration.access.group.ChangesetGroupReconciler;
import org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelineService;
import org.ntrloc.graph.configuration.access.role.ChangesetRoleService;
import org.ntrloc.graph.configuration.access.grant.GrantsApi;
import org.ntrloc.graph.configuration.changelog.ChangeEntries;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Seeing and settling what a changeset changes against live, for admins: its changes by family, reconciling them,
 * acknowledging live changes, its impact and its log. Addressed as in ChangesetController.
 */
@RestController
public class ChangesetReconcileController {

    private static final String VERSION = "version";
    private static final String LIVE = "/api/changesets/{changesetId}";
    private static final String IN_SANDBOX = "/api/sandbox/{sandboxId}/changeset";

    /**
     * One item to settle, and how. A group change: groupId and field (name, parent, created, deleted; none for
     * the change as a whole). A membership: groupId and userId. Each reason lists its choices.
     *
     * @param groupId the group
     * @param field for a group change: name, parent, created or deleted; none for the change as a whole
     * @param userId for a membership: the user
     * @param resolution how to settle it
     * @param version the version it was read at
     */
    public record ReconcileRequest(UUID groupId, String field, UUID userId, ChangesetGroupReconciler.Resolution resolution, String version) {}

    /**
     * What the changeset changes against live, by family; and the live changes it has yet to acknowledge, less
     * those a group or membership change's reasons show instead. revision: the changeset's, as these were read.
     *
     * @param groups group changes
     * @param memberships membership changes
     * @param roles role changes
     * @param roleAssignments role assignment changes
     * @param categories category changes
     * @param pipelines pipeline changes
     * @param notices live changes it has yet to acknowledge
     * @param revision the changeset's revision, as these were read
     */
    public record ChangesetChangesView(List<ChangesetUserService.GroupChange> groups, List<ChangesetUserService.MembershipChange> memberships,
                                       List<ChangesetRoleService.RoleChange> roles, List<ChangesetRoleService.AssignmentChange> roleAssignments,
                                       List<ChangesetCategoryService.CategoryChange> categories, List<ChangesetPipelineService.PipelineChange> pipelines,
                                       List<LiveChange> notices, long revision) {}

    /**
     * Settling a role change (no principal) or an assignment change.
     *
     * @param roleId the role
     * @param principalType for an assignment: USER or GROUP
     * @param principalId for an assignment: the principal
     * @param resolution how to settle it
     * @param version the version it was read at
     */
    public record RoleReconcileRequest(UUID roleId, String principalType, UUID principalId, OverrideResolution resolution, String version) {}

    /**
     * Settling a category change (categoryId) or a pipeline change (itemTypeId).
     *
     * @param categoryId for a category change: the category
     * @param itemTypeId for a pipeline change: the item type
     * @param resolution how to settle it
     * @param version the version it was read at
     */
    public record OverrideReconcileRequest(UUID categoryId, UUID itemTypeId, OverrideResolution resolution, String version) {}

    /**
     * Acknowledging one element's live changes.
     *
     * @param elementKey the element
     * @param seq the latest entry seen
     */
    public record AcknowledgeRequest(String elementKey, Long seq) {}

    private final ChangesetService changesets;
    private final ChangesetChangeLog changesetLog;
    private final ChangesetUserService changesetUserService;
    private final ChangesetRoleService changesetRoleService;
    private final ChangesetImpactService impactService;
    private final ChangesetCategoryService changesetCategoryService;
    private final ChangesetPipelineService changesetPipelineService;

    /**
     * Creates the controller.
     *
     * @param changesets the registry
     * @param changesetLog the changeset's log
     * @param changesetUserService group and membership changes
     * @param changesetRoleService role changes
     * @param impactService what applying would do
     * @param changesetCategoryService category changes
     * @param changesetPipelineService pipeline changes
     */
    public ChangesetReconcileController(ChangesetService changesets, ChangesetChangeLog changesetLog,
                                        ChangesetUserService changesetUserService, ChangesetRoleService changesetRoleService,
                                        ChangesetImpactService impactService, ChangesetCategoryService changesetCategoryService,
                                        ChangesetPipelineService changesetPipelineService) {
        this.changesets = changesets;
        this.changesetLog = changesetLog;
        this.changesetUserService = changesetUserService;
        this.changesetRoleService = changesetRoleService;
        this.impactService = impactService;
        this.changesetCategoryService = changesetCategoryService;
        this.changesetPipelineService = changesetPipelineService;
    }

    /** Group and membership changes are shown in the Access view, which is for admins. */
    @GetMapping({LIVE + "/changes", IN_SANDBOX + "/changes"})
    ChangesetChangesView changes(ChangesetScope scope) {
        GrantsApi.requireAdmin(scope.user());
        var groups = changesetUserService.changes(scope);
        var roles = changesetRoleService.changes(scope.changesetId());
        return new ChangesetChangesView(groups.groups(), groups.memberships(), roles.roles(), roles.assignments(),
                changesetCategoryService.changes(scope.changesetId()), changesetPipelineService.changes(scope.changesetId()), groups.notices(),
                scope.changeset().revision());
    }

    /**
     * Reconciling a role or assignment change with live, admins only: a change to the role, against the version it was
     * read at; answers with the role's new version.
     */
    @PostMapping({LIVE + "/reconcile-role", IN_SANDBOX + "/reconcile-role"})
    Map<String, String> reconcileRole(ChangesetScope scope, @RequestBody RoleReconcileRequest body) {
        if (body.roleId() == null || body.resolution() == null || body.version() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "roleId, resolution and version are required");
        }
        return Map.of(VERSION, changesetRoleService.reconcile(scope, body.roleId(), body.principalType(), body.principalId(), body.resolution(),
                body.version()));
    }

    /**
     * Reconciling a category or pipeline change with live, admins only: against the version it was read at; answers
     * with its new version.
     */
    @PostMapping({LIVE + "/reconcile-override", IN_SANDBOX + "/reconcile-override"})
    Map<String, String> reconcileOverride(ChangesetScope scope, @RequestBody OverrideReconcileRequest body) {
        if (body.resolution() == null || body.version() == null || (body.categoryId() == null) == (body.itemTypeId() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "one of categoryId or itemTypeId, with resolution and version, is required");
        }
        String version = body.categoryId() != null
                ? changesetCategoryService.reconcile(scope, body.categoryId(), body.resolution(), body.version())
                : changesetPipelineService.reconcile(scope, body.itemTypeId(), body.resolution(), body.version());
        return Map.of(VERSION, version);
    }

    /** What applying the changeset would do, in access terms, admins only. */
    @GetMapping({LIVE + "/impact", IN_SANDBOX + "/impact"})
    ChangesetImpactService.Impact impact(ChangesetScope scope) {
        return impactService.impact(scope.changesetId());
    }

    /** Acknowledging a live change the changeset was told about, admins only. */
    @PostMapping({LIVE + "/acknowledge", IN_SANDBOX + "/acknowledge"})
    ResponseEntity<Void> acknowledge(ChangesetScope scope, @RequestBody AcknowledgeRequest body) {
        GrantsApi.requireAdmin(scope.user());
        if (body.elementKey() == null || body.seq() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "elementKey and seq are required");
        }
        changesets.acknowledgeLiveChanges(scope, body.elementKey(), body.seq());
        return ResponseEntity.noContent().build();
    }

    /** What has happened in the changeset, oldest first, admins only. */
    @GetMapping({LIVE + "/log", IN_SANDBOX + "/log"})
    List<ChangeEntries.Entry> log(ChangesetScope scope) {
        GrantsApi.requireAdmin(scope.user());
        return changesetLog.entries(scope.changesetId());
    }

    /**
     * Reconciling a group or membership change with live, admins only: against the group's version; answers with its
     * new version.
     */
    @PostMapping({LIVE + "/reconcile", IN_SANDBOX + "/reconcile"})
    Map<String, String> reconcile(ChangesetScope scope, @RequestBody ReconcileRequest body) {
        GrantsApi.requireAdmin(scope.user());
        if (body.resolution() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "resolution is required");
        if (body.groupId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "groupId is required");
        String version = body.userId() != null
                ? changesetUserService.reconcileMembership(scope, body.userId(), body.groupId(), body.resolution(), body.version())
                : changesetUserService.reconcileGroup(scope, body.groupId(), body.field(), body.resolution(), body.version());
        return Map.of(VERSION, version);
    }
}
