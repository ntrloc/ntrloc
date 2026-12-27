/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema;

import java.util.UUID;

/**
 * Published by SchemaService whenever a schema definition mutation actually commits, so other partitions can react
 * without SchemaService needing to know who's listening (e.g. the register partition creates its own per-item-type and
 * per-link-type tables in response). Removal publishes nothing: a removed type's tables and data stay.
 */
public sealed interface SchemaChangeEvent {

    /**
     * An item type was created.
     *
     * @param itemTypeId the item type
     * @param name its name
     * @param abstractType whether it's abstract
     */
    record ItemTypeCreated(UUID itemTypeId, String name, boolean abstractType) implements SchemaChangeEvent {}

    /**
     * A link type was created.
     *
     * @param linkTypeId the link type
     */
    record LinkTypeCreated(UUID linkTypeId) implements SchemaChangeEvent {}

    /**
     * An item–binary link type was created.
     *
     * @param linkTypeId the link type
     */
    record BinaryLinkTypeCreated(UUID linkTypeId) implements SchemaChangeEvent {}

    /**
     * Traits have no register-side storage of their own -- their properties live in the JSONB blob of whichever item
     * type implements them -- but the event still fires so listeners that do care about traits (e.g. future ones) don't
     * need SchemaService to change again.
     *
     * @param traitId the trait
     */
    record TraitCreated(UUID traitId) implements SchemaChangeEvent {}
}
