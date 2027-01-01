/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import java.util.Set;
import java.util.UUID;

/**
 * The properties in use changed for these item types and link types.
 *
 * @param ownerIds the item types and link types
 */
public record PropertiesInUseChanged(Set<UUID> ownerIds) {}
