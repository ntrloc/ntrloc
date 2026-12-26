/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import org.ntrloc.graph.configuration.changeset.ChangesetRecord;
import org.ntrloc.graph.configuration.changeset.ChangesetService;
import org.ntrloc.graph.configuration.changeset.ChangesetStoreReader;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Sandboxes: admins start them and invite non-admins; a non-admin reaches only those they're invited to. A sandbox owns
 * its changeset, one each; closing it leaves the changeset open in live. The only writer of SandboxStore.
 */
@Service
public class SandboxService {

    /** No such sandbox, or none this user may see. */
    public static class SandboxNotFoundException extends RuntimeException {
        /** Creates the exception. */
        public SandboxNotFoundException() {
            super("No such sandbox");
        }
    }

    /** Only admins manage sandboxes. */
    public static class SandboxAccessDeniedException extends RuntimeException {
        SandboxAccessDeniedException() {
            super("Only admins can manage sandboxes");
        }
    }

    private final SandboxStoreWriter store;
    private final ChangesetStoreReader changesets;
    private final UserStore userStore;
    private final ChangesetService changesetService;

    /**
     * Creates the service.
     *
     * @param store the registry's storage
     * @param changesets reads changesets
     * @param userStore checks invited users
     * @param changesetService locks a changeset while it's attached
     */
    public SandboxService(SandboxStoreWriter store, ChangesetStoreReader changesets, UserStore userStore, ChangesetService changesetService) {
        this.changesetService = changesetService;
        this.store = store;
        this.changesets = changesets;
        this.userStore = userStore;
    }

    /**
     * The open sandboxes this user can work in.
     *
     * @param user the user
     * @return the sandboxes
     */
    public List<SandboxRecord> openSandboxes(NtrlocPrincipal user) {
        var sandboxes = user.isAdmin() ? store.listOpen() : store.listOpenFor(user.id());
        return sandboxes.stream().map(this::withOpenChangeset).toList();
    }

    /**
     * An open sandbox this user can work in.
     *
     * @param sandboxId the sandbox
     * @param user the user
     * @return the sandbox
     */
    public SandboxRecord openSandbox(UUID sandboxId, NtrlocPrincipal user) {
        var sandbox = store.find(sandboxId).filter(s -> s.status() == SandboxRecord.Status.OPEN).orElseThrow(SandboxNotFoundException::new);
        if (!user.isAdmin() && !store.isParticipant(sandboxId, user.id())) throw new SandboxNotFoundException();
        return withOpenChangeset(sandbox);
    }

    /**
     * A sandbox showing live with the changeset attached (none: live as it is). The changeset must be open and not
     * attached to another sandbox.
     *
     * @param name its name
     * @param changesetId the changeset; null for none
     * @param admin the admin starting it
     * @return the sandbox
     */
    @Transactional
    public SandboxRecord start(String name, @Nullable UUID changesetId, NtrlocPrincipal admin) {
        requireAdmin(admin);
        if (name == null || name.isBlank()) throw new IllegalArgumentException("A sandbox needs a name");
        if (changesetId != null) changesetService.lockForAttaching(changesetId, admin);
        return store.create(name.trim(), changesetId, admin.id());
    }

    /**
     * Attaches a changeset to a sandbox showing none (e.g. the changeset its first change starts): open, and not
     * attached elsewhere. A sandbox keeps the changeset it's attached to, until it's discarded.
     *
     * @param sandboxId the sandbox
     * @param changesetId the changeset
     * @param admin the admin attaching it
     * @return the sandbox
     */
    @Transactional
    public SandboxRecord attach(UUID sandboxId, UUID changesetId, NtrlocPrincipal admin) {
        requireAdmin(admin);
        var sandbox = openSandbox(sandboxId, admin);
        changesetService.lockForAttaching(changesetId, admin);
        if (sandbox.changesetId() != null) {
            throw new ChangesetService.ChangesetAttachedException("\"" + sandbox.name() + "\" has a changeset already");
        }
        return store.attach(sandboxId, changesetId).map(this::withOpenChangeset).orElseThrow(SandboxNotFoundException::new);
    }

    /**
     * A sandbox's participants.
     *
     * @param sandboxId the sandbox
     * @param admin the admin asking
     * @return the participants
     */
    public List<SandboxParticipantRecord> participants(UUID sandboxId, NtrlocPrincipal admin) {
        requireAdmin(admin);
        openSandbox(sandboxId, admin);
        return store.participants(sandboxId);
    }

    /**
     * Invites a user into a sandbox.
     *
     * @param sandboxId the sandbox
     * @param userId the user
     * @param admin the admin inviting them
     */
    @Transactional
    public void invite(UUID sandboxId, UUID userId, NtrlocPrincipal admin) {
        requireAdmin(admin);
        openSandbox(sandboxId, admin);
        var user = userStore.findUserById(userId).orElseThrow(() -> new IllegalArgumentException("No such user"));
        if (user.isAdmin()) throw new IllegalArgumentException("Admins reach every sandbox; there's no need to invite them");
        store.addParticipant(sandboxId, userId);
    }

    /**
     * Takes a user out of a sandbox.
     *
     * @param sandboxId the sandbox
     * @param userId the user
     * @param admin the admin doing it
     */
    @Transactional
    public void uninvite(UUID sandboxId, UUID userId, NtrlocPrincipal admin) {
        requireAdmin(admin);
        openSandbox(sandboxId, admin);
        store.removeParticipant(sandboxId, userId);
    }

    /**
     * Closes a sandbox: its participants leave it, and its changeset is detached, open in live.
     *
     * @param sandboxId the sandbox
     * @param admin the admin closing it
     * @return the sandbox
     */
    @Transactional
    public SandboxRecord close(UUID sandboxId, NtrlocPrincipal admin) {
        requireAdmin(admin);
        openSandbox(sandboxId, admin);
        return store.close(sandboxId, admin.id()).map(this::withOpenChangeset).orElseThrow(SandboxNotFoundException::new);
    }

    /** A sandbox whose changeset was discarded shows live as it is. */
    private SandboxRecord withOpenChangeset(SandboxRecord sandbox) {
        boolean open = sandbox.changesetId() != null
                && changesets.find(sandbox.changesetId()).map(c -> c.status() == ChangesetRecord.Status.OPEN).orElse(false);
        return open || sandbox.changesetId() == null ? sandbox
                : new SandboxRecord(sandbox.id(), sandbox.name(), null, sandbox.status(), sandbox.createdBy(), sandbox.createdAt(), sandbox.closedBy(),
                        sandbox.closedAt());
    }

    private static void requireAdmin(NtrlocPrincipal user) {
        if (!user.isAdmin()) throw new SandboxAccessDeniedException();
    }
}
