/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * The sandbox registry's API. Anyone signed in may list the sandboxes they can work in; starting one and managing who's
 * invited are for admins.
 */
@RestController
@RequestMapping("/api/sandbox")
public class SandboxController {

    /**
     * A user, by name.
     *
     * @param id the user
     * @param displayName their name
     */
    public record UserRef(UUID id, String displayName) {}

    /**
     * A sandbox, as the UIs show it.
     *
     * @param id the sandbox
     * @param name its name
     * @param changesetId the changeset applied in it; null for none
     * @param status open or closed
     * @param createdBy who started it
     * @param createdAt when
     */
    public record SandboxView(UUID id, String name, UUID changesetId, String status, UserRef createdBy, OffsetDateTime createdAt) {}

    /**
     * A sandbox to start.
     *
     * @param name its name
     * @param changesetId the changeset to apply in it; null for none
     */
    public record CreateSandboxRequest(String name, UUID changesetId) {}

    /**
     * A participant, as admins see them.
     *
     * @param id the user
     * @param displayName their name
     * @param email their email
     * @param addedAt when they were invited
     */
    public record ParticipantView(UUID id, String displayName, String email, OffsetDateTime addedAt) {}

    /**
     * A user to invite.
     *
     * @param userId the user
     */
    public record AddParticipantRequest(UUID userId) {}

    /**
     * A changeset to attach.
     *
     * @param changesetId the changeset
     */
    public record AttachRequest(UUID changesetId) {}

    private final SandboxService sandboxService;
    private final UserStore userStore;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param sandboxService runs the registry
     * @param userStore names users
     * @param principalResolver who is asking
     */
    public SandboxController(SandboxService sandboxService, UserStore userStore, ExternalPrincipalResolver principalResolver) {
        this.sandboxService = sandboxService;
        this.userStore = userStore;
        this.principalResolver = principalResolver;
    }

    @GetMapping
    List<SandboxView> list(Authentication authentication) {
        return sandboxService.openSandboxes(principalResolver.resolve(authentication)).stream().map(this::view).toList();
    }

    @PostMapping
    ResponseEntity<SandboxView> create(@RequestBody CreateSandboxRequest body, Authentication authentication) {
        var sandbox = sandboxService.start(body.name(), body.changesetId(), principalResolver.resolve(authentication));
        return ResponseEntity.status(HttpStatus.CREATED).body(view(sandbox));
    }

    @GetMapping("/{sandboxId}")
    SandboxView get(SandboxScope scope) {
        return view(scope.sandbox());
    }

    /** Attaches a changeset to a sandbox with none. */
    @PutMapping("/{sandboxId}/changeset")
    SandboxView attach(@PathVariable UUID sandboxId, @RequestBody AttachRequest body, Authentication authentication) {
        if (body.changesetId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "changesetId is required");
        return view(sandboxService.attach(sandboxId, body.changesetId(), principalResolver.resolve(authentication)));
    }

    @PostMapping("/{sandboxId}/close")
    SandboxView close(@PathVariable UUID sandboxId, Authentication authentication) {
        return view(sandboxService.close(sandboxId, principalResolver.resolve(authentication)));
    }

    @GetMapping("/{sandboxId}/participants")
    List<ParticipantView> participants(@PathVariable UUID sandboxId, Authentication authentication) {
        return sandboxService.participants(sandboxId, principalResolver.resolve(authentication)).stream()
                .map(p -> new ParticipantView(p.userId(), p.displayName(), p.email(), p.addedAt()))
                .toList();
    }

    @PostMapping("/{sandboxId}/participants")
    ResponseEntity<Void> invite(@PathVariable UUID sandboxId, @RequestBody AddParticipantRequest body, Authentication authentication) {
        if (body.userId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId is required");
        sandboxService.invite(sandboxId, body.userId(), principalResolver.resolve(authentication));
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{sandboxId}/participants/{userId}")
    ResponseEntity<Void> uninvite(@PathVariable UUID sandboxId, @PathVariable UUID userId, Authentication authentication) {
        sandboxService.uninvite(sandboxId, userId, principalResolver.resolve(authentication));
        return ResponseEntity.noContent().build();
    }

    private SandboxView view(SandboxRecord sandbox) {
        UserRef createdBy = sandbox.createdBy() == null ? null : userStore.findUserById(sandbox.createdBy())
                .map(u -> new UserRef(u.id(), u.displayName())).orElse(null);
        return new SandboxView(sandbox.id(), sandbox.name(), sandbox.changesetId(), sandbox.status().name(), createdBy, sandbox.createdAt());
    }
}
