package org.ntrloc.graph.changeset;

import org.springframework.web.bind.annotation.ResponseStatus;
import org.ntrloc.graph.db.partition.authorization.GrantsApi;
import org.ntrloc.graph.db.partition.changelog.ChangeEntries;
import org.ntrloc.graph.db.partition.authorization.GrantsApi.PrincipalRef;
import org.ntrloc.graph.db.partition.authorization.repository.Permission;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// The changeset registry's API (docs/ntrloc-changesets-plan.md step 0.2), for admins: start, list, apply and
// discard changesets, and see and settle what they change against live. A changeset is addressed from live while
// detached (/api/changesets/{changesetId}/...) and through its sandbox while attached (/api/sandbox/{sandboxId}/
// changeset/...); ChangesetScopeResolver refuses changes from the wrong one (Phase 5).
@RestController
public class ChangesetController {

    private static final String LIVE = "/api/changesets/{changesetId}";
    private static final String IN_SANDBOX = "/api/sandbox/{sandboxId}/changeset";

    /** The sandbox a changeset is attached to (Phase 5). */
    public record SandboxRef(UUID id, String name) {}

    public record UserRef(UUID id, String displayName) {}

    public record ChangesetView(UUID id, String name, String status, UserRef createdBy, OffsetDateTime createdAt, long revision, SandboxRef sandbox) {}

    public record CreateChangesetRequest(String name) {}

    public record AppliedChangesetView(ChangesetView changeset, List<ChangesetRoleService.Applied> roles, List<ChangesetUserService.AppliedGroupChange> groups,
                                   List<ChangesetUserService.AppliedMembership> memberships, List<ChangesetCategoryService.Applied> categories,
                                   List<ChangesetPipelineService.Applied> pipelines) {}

    /**
     * One item to settle, and how. A group change: groupId and field (name, parent, created, deleted; none for
     * the change as a whole). A membership: groupId and userId. Each reason lists its choices.
     */
    public record ReconcileRequest(UUID groupId, String field, UUID userId, GroupReconciler.Resolution resolution, String version) {}

    /**
     * What the changeset changes against live, by family; and the live changes it has yet to acknowledge, less
     * those a group or membership change's reasons show instead. revision: the changeset's, as these were read.
     */
    public record ChangesetChangesView(List<ChangesetUserService.GroupChange> groups, List<ChangesetUserService.MembershipChange> memberships,
                                       List<ChangesetRoleService.RoleChange> roles, List<ChangesetRoleService.AssignmentChange> roleAssignments,
                                       List<ChangesetCategoryService.CategoryChange> categories, List<ChangesetPipelineService.PipelineChange> pipelines,
                                       List<ChangesetNotice> notices, long revision) {}

    /** Settling a role change (no principal) or an assignment change. */
    public record RoleReconcileRequest(UUID roleId, String principalType, UUID principalId, OverrideResolution resolution, String version) {}

    /** Settling a category change (categoryId) or a pipeline change (itemTypeId). */
    public record OverrideReconcileRequest(UUID categoryId, UUID itemTypeId, OverrideResolution resolution, String version) {}

    public record AcknowledgeRequest(String elementKey, Long seq) {}

    private final ChangesetService changesetService;
    private final ChangesetAccessService changesetAccessService;
    private final ChangesetChangeLog changesetLog;
    private final UserStore userStore;
    private final ExternalPrincipalResolver principalResolver;
    private final ChangesetUserService changesetUserService;
    private final ChangesetApplyService applyService;
    private final ChangesetCloneService cloneService;
    private final ChangesetRoleService changesetRoleService;
    private final ChangesetImpactService impactService;
    private final ChangesetCategoryService changesetCategoryService;
    private final ChangesetPipelineService changesetPipelineService;

    public ChangesetController(ChangesetCategoryService changesetCategoryService, ChangesetPipelineService changesetPipelineService,
                               ChangesetService changesetService, ChangesetAccessService changesetAccessService, ChangesetChangeLog changesetLog,
                               UserStore userStore, ExternalPrincipalResolver principalResolver, ChangesetUserService changesetUserService,
                               ChangesetApplyService applyService, ChangesetCloneService cloneService, ChangesetRoleService changesetRoleService,
                               ChangesetImpactService impactService) {
        this.impactService = impactService;
        this.changesetCategoryService = changesetCategoryService;
        this.changesetPipelineService = changesetPipelineService;
        this.changesetRoleService = changesetRoleService;
        this.applyService = applyService;
        this.cloneService = cloneService;
        this.changesetUserService = changesetUserService;
        this.changesetLog = changesetLog;
        this.changesetService = changesetService;
        this.changesetAccessService = changesetAccessService;
        this.userStore = userStore;
        this.principalResolver = principalResolver;
    }

    @GetMapping("/api/changesets")
    List<ChangesetView> list(Authentication authentication) {
        return changesetService.openChangesets(principalResolver.resolve(authentication)).stream().map(this::view).toList();
    }

    @PostMapping("/api/changesets")
    ResponseEntity<ChangesetView> create(@RequestBody CreateChangesetRequest body, Authentication authentication) {
        var changeset = changesetService.start(body.name(), principalResolver.resolve(authentication));
        return ResponseEntity.status(HttpStatus.CREATED).body(view(changeset));
    }

    @GetMapping({LIVE, IN_SANDBOX})
    ChangesetView get(ChangesetScope scope) {
        return view(scope.changeset());
    }

    @PostMapping({LIVE + "/discard", IN_SANDBOX + "/discard"})
    ChangesetView discard(ChangesetScope scope) {
        return view(applyService.discard(scope));
    }

    // A copy of the changeset, detached in live (docs/ntrloc-changesets-plan.md step 5.8).
    @PostMapping({LIVE + "/clone", IN_SANDBOX + "/clone"})
    @ResponseStatus(HttpStatus.CREATED)
    ChangesetView cloneChangeset(ChangesetScope scope, @RequestBody CreateChangesetRequest request) {
        return view(cloneService.cloneChangeset(scope, request.name()));
    }

    @PostMapping({LIVE + "/apply", IN_SANDBOX + "/apply"})
    AppliedChangesetView apply(ChangesetScope scope) {
        var applied = applyService.apply(scope);
        return new AppliedChangesetView(view(applied.changeset()), applied.roles(), applied.groups(), applied.memberships(), applied.categories(),
                applied.pipelines());
    }

    // Group and membership changes are shown in the Access view, which is for admins.
    @GetMapping({LIVE + "/changes", IN_SANDBOX + "/changes"})
    ChangesetChangesView changes(ChangesetScope scope) {
        GrantsApi.requireAdmin(scope.user());
        var groups = changesetUserService.changes(scope);
        var roles = changesetRoleService.changes(scope.changesetId());
        return new ChangesetChangesView(groups.groups(), groups.memberships(), roles.roles(), roles.assignments(),
                changesetCategoryService.changes(scope.changesetId()), changesetPipelineService.changes(scope.changesetId()), groups.notices(),
                scope.changeset().revision());
    }

    // Reconciling a role or assignment change with live, admins only: a change to the role, against the version it was
    // read at (§51); answers with the role's new version.
    @PostMapping({LIVE + "/reconcile-role", IN_SANDBOX + "/reconcile-role"})
    Map<String, String> reconcileRole(ChangesetScope scope, @RequestBody RoleReconcileRequest body) {
        if (body.roleId() == null || body.resolution() == null || body.version() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "roleId, resolution and version are required");
        }
        return Map.of("version", changesetRoleService.reconcile(scope, body.roleId(), body.principalType(), body.principalId(), body.resolution(),
                body.version()));
    }

    // Reconciling a category or pipeline change with live, admins only: against the version it was read at (§51);
    // answers with its new version.
    @PostMapping({LIVE + "/reconcile-override", IN_SANDBOX + "/reconcile-override"})
    Map<String, String> reconcileOverride(ChangesetScope scope, @RequestBody OverrideReconcileRequest body) {
        if (body.resolution() == null || body.version() == null || (body.categoryId() == null) == (body.itemTypeId() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "one of categoryId or itemTypeId, with resolution and version, is required");
        }
        String version = body.categoryId() != null
                ? changesetCategoryService.reconcile(scope, body.categoryId(), body.resolution(), body.version())
                : changesetPipelineService.reconcile(scope, body.itemTypeId(), body.resolution(), body.version());
        return Map.of("version", version);
    }

    // What applying the changeset would do, in access terms (docs/ntrloc-changesets-plan.md Phase 2), admins only.
    @GetMapping({LIVE + "/impact", IN_SANDBOX + "/impact"})
    ChangesetImpactService.Impact impact(ChangesetScope scope) {
        return impactService.impact(scope.changesetId());
    }

    // Acknowledging a live change the changeset was told about (docs/ntrloc-system-model-notes.md §13.6), admins only.
    @PostMapping({LIVE + "/acknowledge", IN_SANDBOX + "/acknowledge"})
    ResponseEntity<Void> acknowledge(ChangesetScope scope, @RequestBody AcknowledgeRequest body) {
        GrantsApi.requireAdmin(scope.user());
        if (body.elementKey() == null || body.seq() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "elementKey and seq are required");
        }
        changesetAccessService.acknowledge(scope, body.elementKey(), body.seq());
        return ResponseEntity.noContent().build();
    }

    // What has happened in the changeset, oldest first (docs/ntrloc-system-model-notes.md §13.6), admins only.
    @GetMapping({LIVE + "/log", IN_SANDBOX + "/log"})
    List<ChangeEntries.Entry> log(ChangesetScope scope) {
        GrantsApi.requireAdmin(scope.user());
        return changesetLog.entries(scope.changesetId());
    }

    // Reconciling a group or membership change with live (docs/ntrloc-system-model-notes.md §13.4), admins only: against
    // the group's version (§51); answers with its new version.
    @PostMapping({LIVE + "/reconcile", IN_SANDBOX + "/reconcile"})
    Map<String, String> reconcile(ChangesetScope scope, @RequestBody ReconcileRequest body) {
        GrantsApi.requireAdmin(scope.user());
        if (body.resolution() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "resolution is required");
        if (body.groupId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "groupId is required");
        String version = body.userId() != null
                ? changesetUserService.reconcileMembership(scope, body.userId(), body.groupId(), body.resolution(), body.version())
                : changesetUserService.reconcileGroup(scope, body.groupId(), body.field(), body.resolution(), body.version());
        return Map.of("version", version);
    }


    private ChangesetView view(ChangesetRecord changeset) {
        UserRef createdBy = changeset.createdBy() == null ? null : userStore.findUserById(changeset.createdBy())
                .map(u -> new UserRef(u.id(), u.displayName())).orElse(null);
        SandboxRef sandbox = changesetService.attachmentOf(changeset.id()).map(a -> new SandboxRef(a.sandboxId(), a.sandboxName())).orElse(null);
        return new ChangesetView(changeset.id(), changeset.name(), changeset.status().name(), createdBy, changeset.createdAt(), changeset.revision(),
                sandbox);
    }
}
