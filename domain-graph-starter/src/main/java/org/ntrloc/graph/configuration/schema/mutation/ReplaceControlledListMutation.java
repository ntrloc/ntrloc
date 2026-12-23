/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.List;
import java.util.UUID;

public record ReplaceControlledListMutation(UUID propertyId, List<Entry> values) implements DefinitionMutation {
    public record Entry(String value, String label) {}
}
