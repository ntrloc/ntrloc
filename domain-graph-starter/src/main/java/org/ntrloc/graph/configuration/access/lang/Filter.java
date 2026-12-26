/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.UUID;

/**
 * Passes its carrier on unchanged while its signal holds, an empty carrier otherwise; changes no categories. The signal
 * is required: without one it would be a plain wire.
 *
 * @param id its carrier address
 * @param signal when it passes its carrier on
 */
public record Filter(UUID id, Gate signal) implements CarrierBlock {

    /** Requires an id and a signal. */
    public Filter {
        if (id == null) throw new IllegalArgumentException("Filter requires an id");
        if (signal == null || signal.isUnconditional()) {
            throw new IllegalArgumentException("Filter requires a signal");
        }
    }
}
