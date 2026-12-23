/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.peering;

import org.ntrloc.graph.peering.exchange.Delivery;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.lang.Nullable;

/** A relationship this domain receives over. toldName, toldUrl: this domain as the source last heard it; null until it has. */
public record InboundRelationshipRecord(UUID id, String requesterName, String publicKey, String fingerprint, PeeringRelationshipStore.InboundStatus status, Instant requestedAt,
               @Nullable Instant decidedAt, @Nullable UUID decidedBy, @Nullable String decidedByName,
               @Nullable String sourceUrl, boolean lookupsOffered,
               @Nullable UUID targetPrivateKeySecretId, @Nullable String targetFingerprint, @Nullable List<Delivery.Lend> lends,
               @Nullable PeeringRelationshipStore.Proposal proposal, @Nullable String toldName, @Nullable String toldUrl) {

    /** Whether this domain may look up what's received: offered, and the relationship stands. */
    public boolean mayLookUp() {
        return lookupsOffered && targetPrivateKeySecretId != null && sourceUrl != null && status == PeeringRelationshipStore.InboundStatus.ACCEPTED;
    }
}
