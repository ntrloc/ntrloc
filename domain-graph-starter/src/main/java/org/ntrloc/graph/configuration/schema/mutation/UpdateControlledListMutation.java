/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * name and values are independently optional: a null name means "don't rename", a null values means "don't touch the
 * values". The editor lazy-loads a list's values, so a rename issued before the values were ever loaded must not send
 * an empty list and wipe them.
 *
 * @param listId the controlled list
 * @param name its new name; null not to rename it
 * @param values its new values; null not to touch them
 */
public record UpdateControlledListMutation(UUID listId, @Nullable String name, @Nullable List<Entry> values)
        implements DefinitionMutation {
    /**
     * One value, with its label.
     *
     * @param value the value, as text
     * @param label its label
     */
    public record Entry(String value, String label) {}
}
