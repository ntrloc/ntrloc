/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.peering;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.ntrloc.graph.security.identity.user.UserService;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;

/**
 * Each inbound relationship's own service user, made on first use: who the receiver writes as, so the register rows,
 * journal entries and any ledgered link removals it causes say which relationship they came over. An admin for now,
 * since the tracer is admin-only.
 */
public class PeerPrincipals {

    private final UserStore userStore;
    private final UserService userService;
    private final InternalPrincipalResolver principals;
    private final Map<UUID, UUID> userIds = new ConcurrentHashMap<>();

    /**
     * Creates the principals.
     *
     * @param userStore finds peer users
     * @param userService makes them
     * @param principals resolves their principals
     */
    public PeerPrincipals(UserStore userStore, UserService userService, InternalPrincipalResolver principals) {
        this.userStore = userStore;
        this.userService = userService;
        this.principals = principals;
    }

    /**
     * The principal a peer's changes are made as: a user of its own, made the first time.
     *
     * @param relationship the relationship
     * @return the principal
     */
    public NtrlocPrincipal forRelationship(InboundRelationshipRecord relationship) {
        UUID userId = userIds.computeIfAbsent(relationship.id(), id -> {
            String email = "peer-" + id + "@peering.invalid";
            return userStore.findUserByEmail(email)
                    .orElseGet(() -> userService.createUser("Peer: " + relationship.requesterName(), email, true))
                    .id();
        });
        return principals.byId(userId).orElseThrow(() -> new IllegalStateException("Peer user for " + relationship.id() + " is gone"));
    }
}
