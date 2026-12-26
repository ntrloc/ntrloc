/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.List;

/**
 * A new property group and its whole contents, within a larger create, made parent first.
 *
 * @param name its name
 * @param description its description
 * @param properties its properties
 * @param groups its groups
 */
public record CreatePropertyGroupDefinitionMutation(String name, String description,
                                                     List<CreatePropertyDefinitionMutation> properties,
                                                     List<CreatePropertyGroupDefinitionMutation> groups) {
    /** Treats unset lists as empty. */
    public CreatePropertyGroupDefinitionMutation {
        if (properties == null) properties = List.of();
        if (groups == null) groups = List.of();
    }
}
