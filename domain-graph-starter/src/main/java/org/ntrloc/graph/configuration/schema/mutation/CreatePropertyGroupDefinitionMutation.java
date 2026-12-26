/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.List;

/** A new property group and its whole contents, within a larger create, made parent first. */
public record CreatePropertyGroupDefinitionMutation(String name, String description,
                                                     List<CreatePropertyDefinitionMutation> properties,
                                                     List<CreatePropertyGroupDefinitionMutation> groups) {
    public CreatePropertyGroupDefinitionMutation {
        if (properties == null) properties = List.of();
        if (groups == null) groups = List.of();
    }
}
