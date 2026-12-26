/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.springframework.lang.Nullable;

/**
 * One of a lent type's own item–binary link perspectives, as its source defines it: its name, description, how many
 * binaries an item may hold through it, and the binary type or trait it accepts, by name (null for any).
 *
 * @param name its name
 * @param description its description
 * @param minCardinality how many binaries an item must hold through it
 * @param maxCardinality how many it may hold
 * @param accepts the binary type or trait it accepts, by name; null for any
 */
public record LentBinaryLink(String name, String description, Integer minCardinality, @Nullable Integer maxCardinality,
                             @Nullable String accepts) {
}
