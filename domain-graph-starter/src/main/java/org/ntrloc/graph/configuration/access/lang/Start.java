/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.UUID;

/**
 * Exactly one per pipeline -- a pure carrier source (no carrier-in, only out), feeding the first action block(s) with
 * the empty category set.
 */
public record Start(UUID id) implements CarrierBlock {

    public Start {
        if (id == null) throw new IllegalArgumentException("Start requires an id");
    }
}
