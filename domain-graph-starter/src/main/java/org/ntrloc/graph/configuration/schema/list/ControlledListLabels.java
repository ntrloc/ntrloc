/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.list;

import org.ntrloc.graph.configuration.schema.PropertyType;

import java.util.Map;

/**
 * A controlled list's labels, looked up by a value in any of its forms (see ControlledListValues.key). Empty when the
 * list has no labels -- validateEntries keeps a list's labels all-or-none.
 *
 * @param valueType the list's value type
 * @param byKey the labels, by each value's canonical text
 */
public record ControlledListLabels(PropertyType valueType, Map<String, String> byKey) {

    /**
     * Whether the list has no labels.
     *
     * @return whether it has none
     */
    public boolean isEmpty() {
        return byKey.isEmpty();
    }

    /**
     * The label for a value, or null when it has none.
     *
     * @param value the value
     * @return its label, or null
     */
    public String labelFor(Object value) {
        return byKey.get(ControlledListValues.key(valueType, value));
    }
}
