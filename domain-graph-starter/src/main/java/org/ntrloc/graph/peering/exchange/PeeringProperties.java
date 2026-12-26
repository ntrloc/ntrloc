/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import java.util.List;

import org.springframework.lang.Nullable;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * ntrloc.peering.*: how peering runs here. This domain's name and URL aren't among them: an admin sets those on the
 * Peering screen (PeeringSelfService).
 *
 * <ul>
 * <li>lend-types: what a relationship asked for before lends were chosen per relationship lends.</li>
 * <li>unreachable-after: how long a peer can't be reached before that's a problem; 5 minutes unless set.</li>
 * <li>failing-after: how long a change can keep failing unexpectedly before that's a problem; 5 minutes unless set.</li>
 * <li>transfers, transfers-per-peer, small-binary: how many transfers go at once from this node, overall and to one
 * peer, of which one is kept from binaries of small-binary or more; 16, 4 and 10MB unless set.</li>
 * </ul>
 */
@ConfigurationProperties("ntrloc.peering")
public record PeeringProperties(List<String> lendTypes, @Nullable java.time.Duration unreachableAfter,
                                @Nullable java.time.Duration failingAfter, @Nullable Integer transfers, @Nullable Integer transfersPerPeer,
                                @Nullable org.springframework.util.unit.DataSize smallBinary) {
    public PeeringProperties {
        lendTypes = lendTypes == null ? List.of() : List.copyOf(lendTypes);
        unreachableAfter = unreachableAfter == null ? java.time.Duration.ofMinutes(5) : unreachableAfter;
        failingAfter = failingAfter == null ? java.time.Duration.ofMinutes(5) : failingAfter;
        transfers = transfers == null ? 16 : transfers;
        transfersPerPeer = transfersPerPeer == null ? 4 : transfersPerPeer;
        smallBinary = smallBinary == null ? org.springframework.util.unit.DataSize.ofMegabytes(10) : smallBinary;
    }
}
