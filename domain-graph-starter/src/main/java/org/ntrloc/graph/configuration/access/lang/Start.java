/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.UUID;

/**
 * Exactly one per pipeline -- a pure carrier source (no carrier-in, only out), feeding the first action block(s) with
 * the empty category set.
 *
 * @param id its carrier address
 */
public record Start(UUID id) implements CarrierBlock {

    /** Requires an id. */
    public Start {
        if (id == null) throw new IllegalArgumentException("Start requires an id");
    }
}
