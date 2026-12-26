/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import org.ntrloc.graph.inventory.binary.projection.ProjectedBinary;

import java.util.Map;
import java.util.UUID;

/**
 * A binary an item holds through one of its binary links: the binary as Binary Read projects it, its fields at the top,
 * and beside them {@code link}, the link it's held through.
 *
 * @param binary the binary
 * @param link the link it's held through
 */
public record ProjectedItemBinaryLink(@JsonUnwrapped ProjectedBinary binary, Link link) {

    /**
     * The link's id and its properties the caller may read, by name.
     *
     * @param linkId the link
     * @param properties its properties the caller may read, by name
     */
    public record Link(UUID linkId, Map<String, Object> properties) {}
}
