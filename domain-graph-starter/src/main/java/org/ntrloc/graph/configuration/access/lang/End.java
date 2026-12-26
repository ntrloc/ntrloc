/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.UUID;

/**
 * The pipeline's one end: the union of every carrier that reaches it is the decision. A diagram may draw it more than
 * once.
 *
 * @param id its carrier address
 */
public record End(UUID id) implements CarrierBlock {

    /** Requires an id. */
    public End {
        if (id == null) throw new IllegalArgumentException("End requires an id");
    }
}
