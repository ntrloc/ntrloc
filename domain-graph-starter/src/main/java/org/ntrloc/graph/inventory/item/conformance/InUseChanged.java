/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import java.util.Set;
import java.util.UUID;

/** What's in use changed for these item types and link types (InUse; docs/ntrloc-schema-evolution-plan.md step 5.3). */
public record InUseChanged(Set<UUID> ownerIds) {}
