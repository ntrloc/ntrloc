/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary.projection;

import java.util.List;

/**
 * A page of projected binaries, and how many match in all.
 *
 * @param binaries the page
 * @param totalCount how many match in all
 */
public record BinaryProjectionResult(List<ProjectedBinary> binaries, long totalCount) {

    /** Copies the list. */
    public BinaryProjectionResult {
        binaries = List.copyOf(binaries);
    }
}
