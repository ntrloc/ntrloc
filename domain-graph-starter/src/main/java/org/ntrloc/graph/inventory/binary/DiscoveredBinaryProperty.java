/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.ntrloc.graph.configuration.schema.PropertyType;

/**
 * A dot-path some binary of a binary type holds in its fields document, with the type first observed for it.
 *
 * @param path its dot-path
 * @param type the type first observed for it
 */
public record DiscoveredBinaryProperty(String path, PropertyType type) {
}
