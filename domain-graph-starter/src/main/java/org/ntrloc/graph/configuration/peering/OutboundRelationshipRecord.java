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

/**
 * A relationship this domain sends over. privateKeySecretId: its private key (PKCS#8 DER, base64), kept as a secret
 * (privateKey reads it) -- never leaves this domain; null once finished. toldName, toldUrl: this domain as the target
 * last heard it (Delivery.Identity); null until it has.
 */
public record OutboundRelationshipRecord(UUID relationshipId, String targetUrl, String targetName, @Nullable UUID privateKeySecretId, String fingerprint,
                PeeringRelationshipStore.OutboundStatus status, Instant requestedAt, @Nullable String requestedByName, Instant statusChangedAt,
                boolean lookupsOffered, @Nullable String targetPublicKey, @Nullable String targetFingerprint,
                @Nullable List<Delivery.Lend> lends, @Nullable PeeringRelationshipStore.Proposal proposal, @Nullable Boolean targetHoldsCopies,
                @Nullable String toldName, @Nullable String toldUrl) {

    /** Whether the target may look up what's sent: offered, the target took it up, and the relationship stands. */
    public boolean answersLookups() {
        return lookupsOffered && targetPublicKey != null && status == PeeringRelationshipStore.OutboundStatus.ACCEPTED;
    }
}
