/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.ntrloc.graph.configuration.schema.PropertyType;
import org.springframework.lang.Nullable;

import java.util.List;

/**
 * Creates a controlled list, values and labels as strings. refId lets a later mutation in the request name it before it
 * has an id.
 *
 * @param refId a tag later mutations in the batch can name it by; optional
 * @param name its name
 * @param valueType its values' type
 * @param values its values, in order
 */
public record CreateControlledListMutation(@Nullable String refId, String name, PropertyType valueType, List<Entry> values)
        implements DefinitionMutation {
    /**
     * One value, with its label.
     *
     * @param value the value, as text
     * @param label its label
     */
    public record Entry(String value, String label) {}
}
