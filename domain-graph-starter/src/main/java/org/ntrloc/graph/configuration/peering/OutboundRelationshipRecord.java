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
 *
 * @param relationshipId the relationship
 * @param targetUrl where the target is reached
 * @param targetName what the target calls itself
 * @param privateKeySecretId the secret holding this domain's private key; null once finished
 * @param fingerprint this domain's key's fingerprint
 * @param status its status
 * @param requestedAt when it was asked for
 * @param requestedByName who asked
 * @param statusChangedAt when its status last changed
 * @param lookupsOffered whether lookups are offered
 * @param targetPublicKey the target's public key
 * @param targetFingerprint its fingerprint
 * @param lends what it lends
 * @param proposal a change to what it lends, if any
 * @param targetHoldsCopies whether the target can hold copies; null if it did not say
 * @param toldName this domain as the target last heard it
 * @param toldUrl this domain's URL as the target last heard it
 */
public record OutboundRelationshipRecord(UUID relationshipId, String targetUrl, String targetName, @Nullable UUID privateKeySecretId, String fingerprint,
                PeeringRelationshipStore.OutboundStatus status, Instant requestedAt, @Nullable String requestedByName, Instant statusChangedAt,
                boolean lookupsOffered, @Nullable String targetPublicKey, @Nullable String targetFingerprint,
                @Nullable List<Delivery.Lend> lends, @Nullable PeeringRelationshipStore.Proposal proposal, @Nullable Boolean targetHoldsCopies,
                @Nullable String toldName, @Nullable String toldUrl) {

    /**
     * Whether the target may look up what's sent: offered, the target took it up, and the relationship stands.
     *
     * @return whether it may
     */
    public boolean answersLookups() {
        return lookupsOffered && targetPublicKey != null && status == PeeringRelationshipStore.OutboundStatus.ACCEPTED;
    }
}
