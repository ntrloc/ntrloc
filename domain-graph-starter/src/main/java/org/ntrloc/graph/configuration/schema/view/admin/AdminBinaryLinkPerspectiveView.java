/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import org.ntrloc.graph.configuration.schema.view.DefinedInView;
import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * The item end of an item–binary link type, as an item type or trait has it: how many binaries the item may hold through it
 * and the binary type or trait it accepts (by name; null for any binary). definedIn says where an inherited one comes from.
 *
 * @param id the perspective
 * @param linkId its link type
 * @param accepts the binary type or trait it accepts, by name
 * @param description its description
 * @param minCardinality how many binaries the item must hold through it
 * @param maxCardinality how many it may hold
 * @param definedIn where it's inherited from
 */
public record AdminBinaryLinkPerspectiveView(UUID id, UUID linkId, @Nullable String accepts, String description, Integer minCardinality,
                                             @Nullable Integer maxCardinality, @Nullable DefinedInView definedIn) {
}
