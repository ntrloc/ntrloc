package org.ntrloc.peering;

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
public record PeeringProperties(String domain, @Nullable String url, List<String> lendTypes) {
    public PeeringProperties {
        lendTypes = lendTypes == null ? List.of() : List.copyOf(lendTypes);
    }
}
