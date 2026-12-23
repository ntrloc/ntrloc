/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import java.util.List;
import java.util.UUID;

/**
 * Published in the schema transaction when link types get a new revision: their links behind it may now be promoted
 * (docs/ntrloc-schema-evolution-plan.md step 4.2).
 */
public record LinkRevisionsMade(List<UUID> linkTypeIds) {}
