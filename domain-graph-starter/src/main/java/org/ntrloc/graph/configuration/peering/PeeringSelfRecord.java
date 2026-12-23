package org.ntrloc.graph.configuration.peering;

import java.time.Instant;

import org.springframework.lang.Nullable;

/** What this domain calls itself to peers, and where they reach it; changedBy: who set them last, by name. */
public record PeeringSelfRecord(String name, String url, Instant changedAt, @Nullable String changedBy) {
}
