package org.ntrloc.graph.changeset;

import org.ntrloc.graph.db.partition.authorization.GrantsApi;
import org.ntrloc.graph.db.partition.changelog.ChangeEntries;
import org.ntrloc.graph.db.partition.authorization.GrantsApi.PrincipalRef;
import org.ntrloc.graph.db.partition.authorization.repository.Permission;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// The changeset registry's API (docs/ntrloc-changesets-plan.md step 0.2), for admins: start, list, apply and
// discard changesets, and see and settle what they change against live.
@RestController
@RequestMapping("/api/changesets")
public class ChangesetController {

    public record UserRef(UUID id, String displayName) {}

    public record ChangesetView(UUID id, String name, String status, UserRef createdBy, OffsetDateTime createdAt, long revision) {}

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
    private final ChangesetRoleService changesetRoleService;
    private final ChangesetImpactService impactService;
    private final ChangesetCategoryService changesetCategoryService;
    private final ChangesetPipelineService changesetPipelineService;

    public ChangesetController(ChangesetCategoryService changesetCategoryService, ChangesetPipelineService changesetPipelineService,
                               ChangesetService changesetService, ChangesetAccessService changesetAccessService, ChangesetChangeLog changesetLog,
                               UserStore userStore, ExternalPrincipalResolver principalResolver, ChangesetUserService changesetUserService,
                               ChangesetApplyService applyService, ChangesetRoleService changesetRoleService,
                               ChangesetImpactService impactService) {
        this.impactService = impactService;
        this.changesetCategoryService = changesetCategoryService;
        this.changesetPipelineService = changesetPipelineService;
        this.changesetRoleService = changesetRoleService;
        this.applyService = applyService;
        this.changesetUserService = changesetUserService;
        this.changesetLog = changesetLog;
        this.changesetService = changesetService;
        this.changesetAccessService = changesetAccessService;
        this.userStore = userStore;
        this.principalResolver = principalResolver;
    }

    @GetMapping
    List<ChangesetView> list(Authentication authentication) {
        return changesetService.openChangesets(principalResolver.resolve(authentication)).stream().map(this::view).toList();
    }

    @PostMapping
    ResponseEntity<ChangesetView> create(@RequestBody CreateChangesetRequest body, Authentication authentication) {
        var changeset = changesetService.start(body.name(), principalResolver.resolve(authentication));
        return ResponseEntity.status(HttpStatus.CREATED).body(view(changeset));
    }

    @GetMapping("/{changesetId}")
    ChangesetView get(ChangesetScope scope) {
        return view(scope.changeset());
    }

    @PostMapping("/{changesetId}/discard")
    ChangesetView discard(@PathVariable UUID changesetId, Authentication authentication) {
        return view(applyService.discard(changesetId, principalResolver.resolve(authentication)));
    }

    @PostMapping("/{changesetId}/apply")
    AppliedChangesetView apply(@PathVariable UUID changesetId, Authentication authentication) {
        var applied = applyService.apply(changesetId, principalResolver.resolve(authentication));
        return new AppliedChangesetView(view(applied.changeset()), applied.roles(), applied.groups(), applied.memberships(), applied.categories(),
                applied.pipelines());
    }

    // Group and membership changes are shown in the Access view, which is for admins.
    @GetMapping("/{changesetId}/changes")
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
    @PostMapping("/{changesetId}/reconcile-role")
    Map<String, String> reconcileRole(ChangesetScope scope, @RequestBody RoleReconcileRequest body) {
        if (body.roleId() == null || body.resolution() == null || body.version() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "roleId, resolution and version are required");
        }
        return Map.of("version", changesetRoleService.reconcile(scope, body.roleId(), body.principalType(), body.principalId(), body.resolution(),
                body.version()));
    }

    // Reconciling a category or pipeline change with live, admins only: against the version it was read at (§51);
    // answers with its new version.
    @PostMapping("/{changesetId}/reconcile-override")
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
    @GetMapping("/{changesetId}/impact")
    ChangesetImpactService.Impact impact(ChangesetScope scope) {
        return impactService.impact(scope.changesetId());
    }

    // Acknowledging a live change the changeset was told about (docs/ntrloc-system-model-notes.md §13.6), admins only.
    @PostMapping("/{changesetId}/acknowledge")
    ResponseEntity<Void> acknowledge(ChangesetScope scope, @RequestBody AcknowledgeRequest body) {
        GrantsApi.requireAdmin(scope.user());
        if (body.elementKey() == null || body.seq() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "elementKey and seq are required");
        }
        changesetAccessService.acknowledge(scope, body.elementKey(), body.seq());
        return ResponseEntity.noContent().build();
    }

    // What has happened in the changeset, oldest first (docs/ntrloc-system-model-notes.md §13.6), admins only.
    @GetMapping("/{changesetId}/log")
    List<ChangeEntries.Entry> log(ChangesetScope scope) {
        GrantsApi.requireAdmin(scope.user());
        return changesetLog.entries(scope.changesetId());
    }

    // Reconciling a group or membership change with live (docs/ntrloc-system-model-notes.md §13.4), admins only: against
    // the group's version (§51); answers with its new version.
    @PostMapping("/{changesetId}/reconcile")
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
        return new ChangesetView(changeset.id(), changeset.name(), changeset.status().name(), createdBy, changeset.createdAt(), changeset.revision());
    }
}
