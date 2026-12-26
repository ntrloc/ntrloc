/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

/**
 * Has an item type implement a trait.
 *
 * @param itemId the item type
 * @param traitId the trait
 */
public record ImplementTraitMutation(UUID itemId, UUID traitId) implements DefinitionMutation {}
