/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * How many transfers go at once, on this node: overall, so a domain sending to many peers keeps its threads,
 * connections and bandwidth for the rest of its work; per peer, not to swamp one; and of those, one kept from large
 * files, so a picture or a batch of changes never queues behind videos. A batch of changes is one transfer; so is a
 * file. Fairness between peers is the scheduler's: it offers free slots to peers in turn.
 */
public final class Transfers {

    private final int overall;
    private final int perPeer;
    private final long smallBelow;
    private int inUse;
    /** A peer was turned away for want of a slot since the last release: the next one should offer it again. */
    private boolean wanted;
    private final Map<UUID, Integer> byPeer = new HashMap<>();
    private final Map<UUID, Integer> largeByPeer = new HashMap<>();

    /**
     * Creates the limits.
     *
     * @param overall how many transfers may go at once; at least one
     * @param perPeer how many may go to one peer; at least one
     * @param smallBelow the size below which a binary counts as small
     */
    public Transfers(int overall, int perPeer, long smallBelow) {
        this.overall = Math.max(1, overall);
        this.perPeer = Math.max(1, perPeer);
        this.smallBelow = smallBelow;
    }

    long smallBelow() {
        return smallBelow;
    }

    /** Takes a slot for a transfer to a peer, if there's one free, overall and for it. */
    synchronized boolean take(UUID peer) {
        if (inUse >= overall || byPeer.getOrDefault(peer, 0) >= perPeer) {
            wanted = true;
            return false;
        }
        inUse++;
        byPeer.merge(peer, 1, Integer::sum);
        return true;
    }

    /** Whether a large file may go to a peer now: one of its slots is kept for small files and changes. */
    synchronized boolean mayTakeLarge(UUID peer) {
        return largeByPeer.getOrDefault(peer, 0) < Math.max(1, perPeer - 1);
    }

    /** The slot just taken is a large file's. */
    synchronized void large(UUID peer) {
        largeByPeer.merge(peer, 1, Integer::sum);
    }

    /** Frees a slot; true if a peer was turned away for want of one, so it should be offered again. */
    synchronized boolean release(UUID peer, boolean large) {
        inUse = Math.max(0, inUse - 1);
        byPeer.computeIfPresent(peer, (_, n) -> n <= 1 ? null : n - 1);
        if (large) largeByPeer.computeIfPresent(peer, (_, n) -> n <= 1 ? null : n - 1);
        boolean offerAgain = wanted;
        wanted = false;
        return offerAgain;
    }

    synchronized int inUse() {
        return inUse;
    }
}
