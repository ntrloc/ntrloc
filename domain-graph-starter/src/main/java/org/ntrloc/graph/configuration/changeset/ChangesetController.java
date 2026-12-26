/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.configuration.access.category.ChangesetCategoryService;
import org.ntrloc.graph.configuration.access.group.ChangesetUserService;
import org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelineService;
import org.ntrloc.graph.configuration.access.role.ChangesetRoleService;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * The changeset registry's API, for admins: start, list, clone, apply and discard changesets; seeing and settling what
 * one changes is ChangesetReconcileController's. A detached changeset is addressed from live, an attached one through
 * its sandbox; ChangesetScopeResolver refuses changes from the wrong one.
 */
@RestController
public class ChangesetController {

    private static final String LIVE = "/api/changesets/{changesetId}";
    private static final String IN_SANDBOX = "/api/sandbox/{sandboxId}/changeset";

    /**
     * The sandbox a changeset is attached to.
     *
     * @param id the sandbox
     * @param name its name
     */
    public record SandboxRef(UUID id, String name) {}

    /**
     * A user, by name.
     *
     * @param id the user
     * @param displayName their name
     */
    public record UserRef(UUID id, String displayName) {}

    /**
     * A changeset, as admins see it.
     *
     * @param id the changeset
     * @param name its name
     * @param status open, applied or discarded
     * @param createdBy who started it
     * @param createdAt when
     * @param revision its revision
     * @param sandbox the sandbox it's attached to; null while detached
     */
    public record ChangesetView(UUID id, String name, String status, UserRef createdBy, OffsetDateTime createdAt, long revision, SandboxRef sandbox) {}

    /**
     * A changeset to start.
     *
     * @param name its name
     */
    public record CreateChangesetRequest(String name) {}

    /**
     * What applying a changeset did.
     *
     * @param changeset the changeset
     * @param roles the role changes
     * @param groups the group changes
     * @param memberships the membership changes
     * @param categories the category changes
     * @param pipelines the pipeline changes
     */
    public record AppliedChangesetView(ChangesetView changeset, List<ChangesetRoleService.Applied> roles, List<ChangesetUserService.AppliedGroupChange> groups,
                                   List<ChangesetUserService.AppliedMembership> memberships, List<ChangesetCategoryService.Applied> categories,
                                   List<ChangesetPipelineService.Applied> pipelines) {}

    private final ChangesetService changesetService;
    private final UserStore userStore;
    private final ExternalPrincipalResolver principalResolver;
    private final ChangesetApplyService applyService;
    private final ChangesetCloneService cloneService;

    /**
     * Creates the controller.
     *
     * @param changesetService the registry
     * @param userStore names users
     * @param principalResolver who is asking
     * @param applyService applies and discards changesets
     * @param cloneService clones them
     */
    public ChangesetController(ChangesetService changesetService, UserStore userStore, ExternalPrincipalResolver principalResolver,
                               ChangesetApplyService applyService, ChangesetCloneService cloneService) {
        this.changesetService = changesetService;
        this.userStore = userStore;
        this.principalResolver = principalResolver;
        this.applyService = applyService;
        this.cloneService = cloneService;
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

    /** A copy of the changeset, detached in live. */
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

    private ChangesetView view(ChangesetRecord changeset) {
        UserRef createdBy = changeset.createdBy() == null ? null : userStore.findUserById(changeset.createdBy())
                .map(u -> new UserRef(u.id(), u.displayName())).orElse(null);
        SandboxRef sandbox = changesetService.attachmentOf(changeset.id()).map(a -> new SandboxRef(a.sandboxId(), a.sandboxName())).orElse(null);
        return new ChangesetView(changeset.id(), changeset.name(), changeset.status().name(), createdBy, changeset.createdAt(), changeset.revision(),
                sandbox);
    }
}
