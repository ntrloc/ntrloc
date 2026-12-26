/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyUsage;

import java.util.UUID;

/**
 * A property's type is fixed once created; its cardinality can change.
 *
 * @param id the property
 * @param name its name
 * @param description its description
 * @param cardinality its cardinality
 * @param usage its usage
 * @param facetable whether it is facetable
 */
public record UpdatePropertyDefinitionMutation(UUID id, String name, String description, PropertyCardinality cardinality, PropertyUsage usage, boolean facetable) implements DefinitionMutation {
}
