package org.ntrloc.graph.peering.exchange;

import java.util.List;

import org.springframework.lang.Nullable;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * ntrloc.peering.*: this domain's name, offered to peers when it asks for a relationship (for display only: a
 * relationship is identified by the id its target mints, never by a name), and -- for now -- which types it lends over
 * every relationship it has accepted. url: where peers reach this domain, given to a target this domain lets look up
 * what it sends (§11.9); without it, lookups can't be offered. lend-types is interim: choosing what to lend, per relationship, with the target's
 * agreement, is the next step (§5, §11.7).
 */
@ConfigurationProperties("ntrloc.peering")
// unreachable-after: how long a peer can't be reached before that's a problem (docs/ntrloc-operational-problems-design.md
// §3.3, core repo), so a blip or a restart of the other side raises nothing; five minutes unless set.
// failing-after: how long a change can keep failing unexpectedly (after a few tries) before that's a problem; five minutes unless set.
// transfers, transfers-per-peer, small-binary: how many transfers (a batch of changes, or a binary) go at once from this
// node, overall and to one peer, of which one is kept from binaries of small-binary or more (docs/ntrloc-operational-problems-design.md
// §3.7); 16, 4 and 10MB unless set.
public record PeeringProperties(String domain, @Nullable String url, List<String> lendTypes, @Nullable java.time.Duration unreachableAfter,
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
