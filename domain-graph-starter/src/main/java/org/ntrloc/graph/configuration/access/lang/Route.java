/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.List;
import java.util.UUID;

/**
 * One carrier source and the blocks it feeds, by id. Fan-out and fan-in come free; gates aren't routed, they name
 * condition pins directly.
 *
 * @param outputPinId the carrier source
 * @param inputPinIds the blocks it feeds
 */
public record Route(UUID outputPinId, List<UUID> inputPinIds) {

    /** Requires a source and at least one block it feeds. */
    public Route {
        if (outputPinId == null) throw new IllegalArgumentException("Route requires an outputPinId");
        if (inputPinIds == null || inputPinIds.isEmpty()) {
            throw new IllegalArgumentException("Route requires at least 1 inputPinId");
        }
        inputPinIds = List.copyOf(inputPinIds);
    }
}
