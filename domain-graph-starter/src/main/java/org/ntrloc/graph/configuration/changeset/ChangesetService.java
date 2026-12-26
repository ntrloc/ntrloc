/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.configuration.changeset.ChangesetRecord.Status;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The changeset registry: admins start, list and close changesets. Changesets are admins' only; a non-admin reaches a
 * changeset's effect only through a sandbox. For now one may be open at a time. The only writer of ChangesetStore; what
 * a changeset holds is written by the services for each kind of change, each holding the changeset for its change first
 * (holdForChange), and applied or discarded by ChangesetApplyService.
 */
@Service
public class ChangesetService {

    static final String CHANGESET_KEY_PREFIX = "changeset:";

    /** The request can't be carried out as things stand (e.g. a changeset is already open). */
    public static class ChangesetConflictException extends RuntimeException {
        /**
         * Creates the exception.
         *
         * @param message what conflicts
         */
        public ChangesetConflictException(String message) {
            super(message);
        }
    }

    /** No such changeset, or none this user may see. */
    public static class ChangesetNotFoundException extends RuntimeException {
        /** Creates the exception. */
        public ChangesetNotFoundException() {
            super("No such changeset");
        }
    }

    /** The element a change names has changed since the version it was made against. */
    public static class ElementChangedException extends ChangesetConflictException {
        ElementChangedException(String message) {
            super(message);
        }
    }

    /** A change to an attached changeset made from outside its sandbox, or anything only live may do. */
    public static class ChangesetAttachedException extends ChangesetConflictException {
        /**
         * Creates the exception.
         *
         * @param message why
         */
        public ChangesetAttachedException(String message) {
            super(message);
        }
    }

    /** Only admins manage changesets. */
    public static class ChangesetAccessDeniedException extends RuntimeException {
        ChangesetAccessDeniedException() {
            super("Only admins can manage changesets");
        }
    }

    /** Sent to browsers (admins) once a change to a changeset commits: which changeset, which element, by whom. */
    public static final String CHANGESET_CHANGED = "changesetChanged";

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(ChangesetService.class);
    private static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();

    private final ChangesetStoreWriter store;
    private final ChangeLog changeLog;
    private final ChangesetChangeLog changesetLog;
    private final org.ntrloc.graph.runtime.event.ClusterEventBroadcaster events;
    private final ChangesetAttachments attachments;
    private final LiveChangeAcknowledgementStore acknowledgements;

    /**
     * Creates the service.
     *
     * @param store the registry's storage
     * @param changeLog the live changelog
     * @param changesetLog changesets' logs
     * @param events tells admins when changesets change
     * @param attachments where changesets are attached
     * @param acknowledgements live changes acknowledged
     */
    public ChangesetService(ChangesetStoreWriter store, ChangeLog changeLog, ChangesetChangeLog changesetLog,
                            org.ntrloc.graph.runtime.event.ClusterEventBroadcaster events, ChangesetAttachments attachments,
                            LiveChangeAcknowledgementStore acknowledgements) {
        this.attachments = attachments;
        this.acknowledgements = acknowledgements;
        this.store = store;
        this.changeLog = changeLog;
        this.changesetLog = changesetLog;
        this.events = events;
    }

    /**
     * The open changesets: all of them, for an admin; none for anyone else.
     *
     * @param user the user
     * @return the changesets
     */
    public List<ChangesetRecord> openChangesets(NtrlocPrincipal user) {
        return user.isAdmin() ? store.listOpen() : List.of();
    }

    /**
     * An open changeset, for an admin.
     *
     * @param changesetId the changeset
     * @param user the user
     * @return the changeset
     */
    public ChangesetRecord openChangeset(UUID changesetId, NtrlocPrincipal user) {
        if (!user.isAdmin()) throw new ChangesetNotFoundException();
        return store.find(changesetId).filter(c -> c.status() == Status.OPEN).orElseThrow(ChangesetNotFoundException::new);
    }

    /**
     * The sandbox the changeset is attached to, if any.
     *
     * @param changesetId the changeset
     * @return the attachment, or empty
     */
    public Optional<ChangesetAttachments.Attachment> attachmentOf(UUID changesetId) {
        return attachments.attachmentOf(changesetId);
    }

    /**
     * The changeset attached to an open sandbox, if any.
     *
     * @param sandboxId the sandbox
     * @return the changeset's id, or empty
     */
    public Optional<UUID> changesetIn(UUID sandboxId) {
        return attachments.changesetIn(sandboxId);
    }

    /**
     * Refuses to work on the changeset from where it isn't: an attached changeset only through its sandbox
     * (sandboxId), a detached one only from live (null).
     *
     * @param changeset the changeset
     * @param sandboxId where it's addressed from; null for live
     */
    public void requireWorkableFrom(ChangesetRecord changeset, @org.springframework.lang.Nullable UUID sandboxId) {
        var attachment = attachments.attachmentOf(changeset.id());
        if (attachment.isPresent() && !attachment.get().sandboxId().equals(sandboxId)) {
            throw new ChangesetAttachedException("\"" + changeset.name() + "\" is attached to sandbox \"" + attachment.get().sandboxName()
                    + "\": change it there");
        }
        if (attachment.isEmpty() && sandboxId != null) throw new ChangesetNotFoundException();
    }

    /**
     * Locks an open, detached changeset for attaching to a sandbox, until the caller's transaction ends; changes to it
     * wait meanwhile, so none lands from live once it's attached. Refused when it's attached already.
     *
     * @param changesetId the changeset
     * @param admin the admin attaching it
     * @return the changeset
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public ChangesetRecord lockForAttaching(UUID changesetId, NtrlocPrincipal admin) {
        requireAdmin(admin);
        var changeset = store.lockOpen(changesetId).orElseThrow(ChangesetNotFoundException::new);
        attachments.attachmentOf(changesetId).ifPresent(a -> {
            throw new ChangesetAttachedException("\"" + changeset.name() + "\" is attached to sandbox \"" + a.sandboxName() + "\" already");
        });
        return changeset;
    }

    /**
     * Starts a changeset.
     *
     * @param name its name
     * @param admin the admin starting it
     * @return the changeset
     */
    @Transactional
    public ChangesetRecord start(String name, NtrlocPrincipal admin) {
        requireAdmin(admin);
        if (name == null || name.isBlank()) throw new IllegalArgumentException("A changeset needs a name");
        var changeset = store.create(name.trim(), admin.id(), changeLog.latestPosition());
        changesetLog.append(changeset.id(), "changeset.started", CHANGESET_KEY_PREFIX + changeset.id(), List.of(changeset.id()), null,
                Map.of("name", changeset.name()));
        return changeset;
    }

    /**
     * Starts a clone of an open changeset, detached in live: based where the original is, with its element versions
     * (keys naming created elements under their new ids). The caller copies what the original holds, in the same
     * transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    ChangesetRecord startClone(ChangesetRecord original, String name, NtrlocPrincipal admin, ChangesetIdMap ids) {
        requireAdmin(admin);
        if (name == null || name.isBlank()) throw new IllegalArgumentException("A changeset needs a name");
        var clone = store.create(name.trim(), admin.id(), original.changelogPosition());
        store.elementVersions(original.id()).forEach((key, version) -> store.putElementVersion(clone.id(), ids.text(key), version));
        changesetLog.append(clone.id(), "changeset.cloned", CHANGESET_KEY_PREFIX + clone.id(), List.of(clone.id(), original.id()), null,
                Map.of("name", clone.name(), "from", original.name()));
        return clone;
    }

    /**
     * An element's version as the changeset has it, an opaque token: the changeset's own once it has changed the
     * element ("c" and a count), otherwise live's (its latest changelog entry).
     *
     * @param changesetId the changeset
     * @param elementKey the element
     * @return the version
     */
    public String versionOf(UUID changesetId, String elementKey) {
        var own = store.elementVersion(changesetId, elementKey);
        return own.isPresent() ? "c" + own.getAsLong() : "l" + changeLog.latestPositionFor(elementKey);
    }

    /**
     * Holds an open changeset for a change to one of its elements, until the caller's transaction ends: its row is
     * locked, so changes to it are made one at a time on whichever node they arrive, and applying or discarding it
     * waits meanwhile. Under that lock, the version the change was made against (null: none to check, e.g. a new
     * element) is compared with the element's: a change against one it has moved on from is refused. The element's
     * version and the changeset's revision move on; once the change commits, browsers working in the changeset are
     * told. Returns the element's new version. Not found when the changeset isn't open.
     *
     * @param scope the changeset
     * @param elementKey the element
     * @param expectedVersion the version the change was made against; null for none to check
     * @return the element's new version
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String holdForChange(ChangesetScope scope, String elementKey, @org.springframework.lang.Nullable String expectedVersion) {
        if (store.bumpRevision(scope.changesetId()).isEmpty()) throw new ChangesetNotFoundException();
        // Under the changeset's lock, which attaching takes too: so where it may be changed from is current.
        requireWorkableFrom(scope.changeset(), scope.sandboxId());
        if (expectedVersion != null && !expectedVersion.equals(versionOf(scope.changesetId(), elementKey))) {
            throw new ElementChangedException("It has changed in the changeset since you read it: read it again and retry");
        }
        String version = "c" + store.bumpElementVersion(scope.changesetId(), elementKey);
        announceAfterCommit(scope, elementKey);
        return version;
    }

    /**
     * As holdForChange, for a change that names no version to check.
     *
     * @param scope the changeset
     * @param elementKey the element
     * @return the element's new version
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String holdForChange(ChangesetScope scope, String elementKey) {
        return holdForChange(scope, elementKey, null);
    }

    private void announceAfterCommit(ChangesetScope scope, String elementKey) {
        String payload = JSON.writeValueAsString(Map.of("changesetId", scope.changesetId().toString(), "element", elementKey,
                "by", scope.user().displayName()));
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        try {
                            events.publish(CHANGESET_CHANGED, payload);
                        } catch (RuntimeException e) {
                            LOG.warn("Couldn't tell browsers that changeset {} changed", scope.changesetId(), e);
                        }
                    }
                });
    }

    /** Locks an open changeset for applying or discarding, until the caller's transaction ends. */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<ChangesetRecord> lockOpen(UUID changesetId) {
        return store.lockOpen(changesetId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    ChangesetRecord close(UUID changesetId, Status status, NtrlocPrincipal admin) {
        var closed = store.close(changesetId, status, admin.id()).orElseThrow(ChangesetNotFoundException::new);
        String kind = status == Status.APPLIED ? "changeset.applied" : "changeset.discarded";
        changesetLog.append(changesetId, kind, CHANGESET_KEY_PREFIX + changesetId, List.of(changesetId), null, Map.of("name", closed.name()));
        return closed;
    }

    /**
     * Live changes, made since the changeset started, that it hasn't acknowledged: informational, so never in apply's
     * way. One per element: its latest change, and how many there were.
     *
     * @param scope the changeset
     * @return the live changes
     */
    public List<LiveChange> unacknowledgedLiveChanges(ChangesetScope scope) {
        return acknowledgements.open(scope.changesetId(), scope.changeset().changelogPosition());
    }

    /**
     * Acknowledges one element's live changes, up to the entry seen; recorded in the changeset's log.
     *
     * @param scope the changeset
     * @param elementKey the element
     * @param seq the latest entry seen
     */
    @Transactional
    public void acknowledgeLiveChanges(ChangesetScope scope, String elementKey, long seq) {
        holdForChange(scope, "notices");
        acknowledgements.acknowledge(scope.changesetId(), elementKey, seq, scope.user().id());
        changesetLog.append(scope.changesetId(), "notice.acknowledged", elementKey, List.of(), null, Map.of("seq", seq));
    }

    /**  Copies the live changes the changeset has acknowledged into its clone. */
    @Transactional(propagation = Propagation.MANDATORY)
    void copyLiveChangeAcknowledgements(UUID original, UUID clone) {
        acknowledgements.copy(original, clone);
    }

    static void requireAdmin(NtrlocPrincipal user) {
        if (!user.isAdmin()) throw new ChangesetAccessDeniedException();
    }
}
