/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.springframework.lang.Nullable;

/**
 * One of a lent type's own item–binary link perspectives, as its source defines it (materialized-proxies-design §9.10):
 * its name, description, how many binaries an item may hold through it, and the binary type or trait it accepts, by
 * name (null for any).
 */
public record LentBinaryLink(String name, String description, Integer minCardinality, @Nullable Integer maxCardinality,
                             @Nullable String accepts) {
}
