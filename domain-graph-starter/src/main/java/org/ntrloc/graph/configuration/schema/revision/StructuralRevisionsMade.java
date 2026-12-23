/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import java.util.List;
import java.util.UUID;

/**
 * Published in the schema transaction when item types get a new structural revision: their items behind it may now
 * be promoted (docs/ntrloc-schema-evolution-plan.md step 2.4).
 */
public record StructuralRevisionsMade(List<UUID> itemTypeIds) {}
