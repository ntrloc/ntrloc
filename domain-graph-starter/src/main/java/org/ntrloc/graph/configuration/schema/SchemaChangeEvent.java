/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema;

import java.util.UUID;

// Published by SchemaService whenever a schema definition mutation actually commits, so other
// partitions can react without SchemaService needing to know who's listening (e.g. the register
// partition creates its own per-item-type and per-link-type tables in response). Removal publishes
// nothing: a removed type's tables and data stay (docs/ntrloc-schema-evolution-plan.md decision 44).
public sealed interface SchemaChangeEvent {

    record ItemTypeCreated(UUID itemTypeId) implements SchemaChangeEvent {}

    record LinkTypeCreated(UUID linkTypeId) implements SchemaChangeEvent {}

    record BinaryLinkTypeCreated(UUID linkTypeId) implements SchemaChangeEvent {}

    // Traits have no register-side storage of their own -- their properties live in the JSONB
    // blob of whichever item type implements them -- but the event still fires so listeners
    // that do care about traits (e.g. future ones) don't need SchemaService to change again.
    record TraitCreated(UUID traitId) implements SchemaChangeEvent {}
}
