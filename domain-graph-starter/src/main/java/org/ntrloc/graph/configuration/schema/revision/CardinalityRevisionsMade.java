/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Published in the schema transaction when perspectives get a new cardinality revision: items behind it may now be
 * promoted (docs/ntrloc-schema-evolution-plan.md step 4.4). Each perspective, with the item types that have it.
 */
public record CardinalityRevisionsMade(Map<UUID, List<UUID>> itemTypesByPerspective) {}
