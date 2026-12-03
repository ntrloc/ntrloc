package org.ntrloc.graph.sandbox;

import org.ntrloc.graph.changeset.ChangesetRecord;
import org.ntrloc.graph.changeset.ChangesetStoreReader;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

// The sandbox registry (docs/ntrloc-changesets-plan.md): admins start sandboxes and invite non-admins into them.
// Admins reach every sandbox and are never invited; a non-admin reaches only the sandboxes they're invited to.
// A sandbox with a changeset lasts as long as the changeset is open: once it's applied or discarded, so is the
// sandbox's reason to be (for now). The only writer of SandboxStore.
@Service
public class SandboxService {

    /** No such sandbox, or none this user may see. */
    public static class SandboxNotFoundException extends RuntimeException {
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

    public SandboxService(SandboxStoreWriter store, ChangesetStoreReader changesets, UserStore userStore) {
        this.store = store;
        this.changesets = changesets;
        this.userStore = userStore;
    }

    /** The open sandboxes this user can work in. */
    public List<SandboxRecord> openSandboxes(NtrlocPrincipal user) {
        var sandboxes = user.isAdmin() ? store.listOpen() : store.listOpenFor(user.id());
        return sandboxes.stream().filter(this::changesetOpen).toList();
    }

    /** An open sandbox this user can work in. */
    public SandboxRecord openSandbox(UUID sandboxId, NtrlocPrincipal user) {
        var sandbox = store.find(sandboxId).filter(s -> s.status() == SandboxRecord.Status.OPEN && changesetOpen(s))
                .orElseThrow(SandboxNotFoundException::new);
        if (!user.isAdmin() && !store.isParticipant(sandboxId, user.id())) throw new SandboxNotFoundException();
        return sandbox;
    }

    /** A sandbox showing live with the changeset applied (none: live as it is). */
    @Transactional
    public SandboxRecord start(String name, @Nullable UUID changesetId, NtrlocPrincipal admin) {
        requireAdmin(admin);
        if (name == null || name.isBlank()) throw new IllegalArgumentException("A sandbox needs a name");
        if (changesetId != null && changesets.find(changesetId).filter(c -> c.status() == ChangesetRecord.Status.OPEN).isEmpty()) {
            throw new IllegalArgumentException("No such open changeset");
        }
        return store.create(name.trim(), changesetId, admin.id());
    }

    public List<SandboxParticipantRecord> participants(UUID sandboxId, NtrlocPrincipal admin) {
        requireAdmin(admin);
        openSandbox(sandboxId, admin);
        return store.participants(sandboxId);
    }

    @Transactional
    public void invite(UUID sandboxId, UUID userId, NtrlocPrincipal admin) {
        requireAdmin(admin);
        openSandbox(sandboxId, admin);
        var user = userStore.findUserById(userId).orElseThrow(() -> new IllegalArgumentException("No such user"));
        if (user.isAdmin()) throw new IllegalArgumentException("Admins reach every sandbox; there's no need to invite them");
        store.addParticipant(sandboxId, userId);
    }

    @Transactional
    public void uninvite(UUID sandboxId, UUID userId, NtrlocPrincipal admin) {
        requireAdmin(admin);
        openSandbox(sandboxId, admin);
        store.removeParticipant(sandboxId, userId);
    }

    /** Closes a sandbox: its participants leave it, and what it showed is gone (a changeset it showed stays open). */
    @Transactional
    public SandboxRecord close(UUID sandboxId, NtrlocPrincipal admin) {
        requireAdmin(admin);
        openSandbox(sandboxId, admin);
        return store.close(sandboxId, admin.id()).orElseThrow(SandboxNotFoundException::new);
    }

    private boolean changesetOpen(SandboxRecord sandbox) {
        return sandbox.changesetId() == null
                || changesets.find(sandbox.changesetId()).map(c -> c.status() == ChangesetRecord.Status.OPEN).orElse(false);
    }

    private static void requireAdmin(NtrlocPrincipal user) {
        if (!user.isAdmin()) throw new SandboxAccessDeniedException();
    }
}
