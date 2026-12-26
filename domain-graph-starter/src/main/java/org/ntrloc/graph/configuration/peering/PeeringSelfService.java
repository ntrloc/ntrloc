/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.peering;

import java.util.Optional;
import java.util.UUID;

import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.InboundStatus;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.OutboundStatus;
import org.ntrloc.graph.peering.exchange.OutboundHandshake;
import org.ntrloc.graph.peering.exchange.PeeringException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;

/**
 * What this domain calls itself to peers, and where they reach it, set by an admin. Peers can be set up only once both
 * are set. While any relationship is open (asked for, or accepted, either way) they can be changed but not removed;
 * a change is told to every peer (Changed), in the status checks that go between them.
 */
public class PeeringSelfService {

    private static final Logger LOG = LoggerFactory.getLogger(PeeringSelfService.class);
    /** The longest a domain's name may be. */
    public static final int MAX_NAME_LENGTH = 200;

    /**
     * This domain's name or URL changed: open relationships' peers are to be told.
     *
     * @param self the name and URL now
     */
    public record Changed(PeeringSelfRecord self) {
    }

    private final PeeringSelfStore store;
    private final PeeringRelationshipService relationships;
    private final ApplicationEventPublisher events;

    /**
     * Creates the service.
     *
     * @param store stores them
     * @param relationships checks for open relationships
     * @param events publishes Changed
     */
    public PeeringSelfService(PeeringSelfStore store, PeeringRelationshipService relationships, ApplicationEventPublisher events) {
        this.store = store;
        this.relationships = relationships;
        this.events = events;
    }

    /**
     * This domain's name and URL, if set.
     *
     * @return them, or empty
     */
    public Optional<PeeringSelfRecord> current() {
        return store.current();
    }

    /**
     * This domain's name and URL, which setting up a peer needs.
     *
     * @return them
     */
    public PeeringSelfRecord require() {
        return store.current().orElseThrow(() -> new PeeringException(409, "Set this domain's name and URL on the Peering screen first"));
    }

    /**
     * Sets this domain's name and URL.
     *
     * @param name its name
     * @param url where peers reach it
     * @param by the admin setting them
     * @return them, as stored
     */
    public PeeringSelfRecord set(String name, String url, UUID by) {
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty() || trimmed.length() > MAX_NAME_LENGTH) {
            throw new PeeringException(400, "The name needs 1 to " + MAX_NAME_LENGTH + " characters");
        }
        String normalized = OutboundHandshake.normalize(url);
        Optional<PeeringSelfRecord> before = store.current();
        store.save(trimmed, normalized, by);
        PeeringSelfRecord after = store.current().orElseThrow();
        if (before.isPresent() && before.get().name().equals(after.name()) && before.get().url().equals(after.url())) return after;
        LOG.info("This domain is known to peers as '{}', at {}", after.name(), after.url());
        events.publishEvent(new Changed(after));
        return after;
    }

    /** Removes this domain's name and URL; refused while a relationship is open. */
    public void remove() {
        if (anyOpen()) {
            throw new PeeringException(409, "This domain's name and URL can be changed but not removed while it has peers");
        }
        store.remove();
        LOG.info("This domain's peering name and URL were removed");
    }

    /**
     * Whether any relationship is asked for or accepted, either way: a peer that knows this domain by its name and URL.
     *
     * @return whether any is
     */
    public boolean anyOpen() {
        return !relationships.outbound(OutboundStatus.REQUESTED).isEmpty() || !relationships.outbound(OutboundStatus.ACCEPTED).isEmpty()
                || !relationships.inbound(InboundStatus.PENDING).isEmpty() || !relationships.inbound(InboundStatus.ACCEPTED).isEmpty();
    }
}
