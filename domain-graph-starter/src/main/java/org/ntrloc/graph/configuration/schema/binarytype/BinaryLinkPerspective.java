/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * One side of a binary link: what binaries of the type or trait {@code entityId} (and its subtypes) call the link, and
 * how many such links each may have.
 *
 * @param id the perspective
 * @param linkId its link type
 * @param entityId the binary type or trait
 * @param name what its binaries call the link
 * @param description its description
 * @param minCardinality how many such links each must have
 * @param maxCardinality how many each may have; null for any number
 */
public record BinaryLinkPerspective(UUID id, UUID linkId, UUID entityId, String name, @Nullable String description,
                                    int minCardinality, @Nullable Integer maxCardinality) {}
