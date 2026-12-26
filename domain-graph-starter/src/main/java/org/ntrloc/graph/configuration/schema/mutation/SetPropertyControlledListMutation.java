/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * Attaches a controlled list to a property (one made earlier in the request, or an existing one), or detaches it with
 * null. The list's value type must match the property's.
 *
 * @param propertyId the property
 * @param list the list; null to detach
 */
public record SetPropertyControlledListMutation(UUID propertyId, @Nullable ControlledListReference list)
        implements DefinitionMutation {
}
