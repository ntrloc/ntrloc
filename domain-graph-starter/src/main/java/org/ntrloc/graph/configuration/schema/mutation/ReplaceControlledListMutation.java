/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.List;
import java.util.UUID;

/**
 * Replaces a property's controlled list with a new one holding these values.
 *
 * @param propertyId the property
 * @param values its values, in order
 */
public record ReplaceControlledListMutation(UUID propertyId, List<Entry> values) implements DefinitionMutation {
    /**
     * One value, with its label.
     *
     * @param value the value, as text
     * @param label its label
     */
    public record Entry(String value, String label) {}
}
