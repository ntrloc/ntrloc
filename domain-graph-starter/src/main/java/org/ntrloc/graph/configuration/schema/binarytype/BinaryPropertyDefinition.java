/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * A property known in advance, declared by a binary type, a trait or a link (exactly one of the three parents is set).
 */
public record BinaryPropertyDefinition(UUID id, String name, @Nullable String description, PropertyType type,
                                       PropertyUsage usage, @Nullable UUID parentTypeId, @Nullable UUID parentTraitId,
                                       @Nullable UUID parentLinkId) {}
