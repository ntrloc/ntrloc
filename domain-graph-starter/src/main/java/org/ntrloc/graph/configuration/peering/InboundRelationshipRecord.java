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
 * A relationship this domain receives over. toldName, toldUrl: this domain as the source last heard it; null until it has.
 *
 * @param id the relationship
 * @param requesterName what the source calls itself
 * @param publicKey the source's public key
 * @param fingerprint its fingerprint
 * @param status its status
 * @param requestedAt when it was asked for
 * @param decidedAt when an admin here decided
 * @param decidedBy who decided
 * @param decidedByName their name
 * @param sourceUrl where the source answers lookups, if it offers them
 * @param lookupsOffered whether the source offers lookups
 * @param targetPrivateKeySecretId the secret holding this domain's private key for it
 * @param targetFingerprint this domain's key's fingerprint
 * @param lends what it lends
 * @param proposal a change to what it lends, if any
 * @param toldName this domain as the source last heard it
 * @param toldUrl this domain's URL as the source last heard it
 */
public record InboundRelationshipRecord(UUID id, String requesterName, String publicKey, String fingerprint, PeeringRelationshipStore.InboundStatus status, Instant requestedAt,
               @Nullable Instant decidedAt, @Nullable UUID decidedBy, @Nullable String decidedByName,
               @Nullable String sourceUrl, boolean lookupsOffered,
               @Nullable UUID targetPrivateKeySecretId, @Nullable String targetFingerprint, @Nullable List<Delivery.Lend> lends,
               @Nullable PeeringRelationshipStore.Proposal proposal, @Nullable String toldName, @Nullable String toldUrl) {

    /**
     * Whether this domain may look up what's received: offered, and the relationship stands.
     *
     * @return whether it may
     */
    public boolean mayLookUp() {
        return lookupsOffered && targetPrivateKeySecretId != null && sourceUrl != null && status == PeeringRelationshipStore.InboundStatus.ACCEPTED;
    }
}
