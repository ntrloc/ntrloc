/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering;

import java.util.Objects;
import java.util.UUID;

/**
 * Where a foreign item type or item came from: the source it arrived from, and the id the thing has there. Never a
 * local id: the local id a proxy has is mapped to this, not equal to it.
 *
 * <p>source is opaque to the framework: whatever stable identifier the peering implementation uses for where things
 * come from. PeeringAutoConfiguration's implementation uses the id of the relationship they arrived over, which this
 * domain minted itself, rather than a name the other domain chose.
 *
 * @param source where the thing came from, as the peering implementation names it
 * @param id the thing's id at its source
 */
public record ForeignOrigin(String source, UUID id) {
    /** Requires a non-blank source and an id. */
    public ForeignOrigin {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(id, "id");
        if (source.isBlank()) throw new IllegalArgumentException("source must not be blank");
    }
}
