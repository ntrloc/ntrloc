/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.Map;
import java.util.UUID;

/**
 * Brings back a removed item type, trait, link type, property group or property, with everything its removal took
 * along. {@code names}: a new name for any element coming back whose own is taken now, by its id; may be null.
 *
 * @param id the removed element
 * @param names new names for elements coming back whose own are taken now, by id; may be null
 */
public record RestoreDefinitionMutation(UUID id, Map<UUID, String> names) implements DefinitionMutation {
    /** Treats unset names as none. */
    public RestoreDefinitionMutation {
        names = names == null ? Map.of() : Map.copyOf(names);
    }
}
