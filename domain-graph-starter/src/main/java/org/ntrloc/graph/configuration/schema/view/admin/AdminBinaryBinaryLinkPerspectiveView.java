/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import java.util.List;
import java.util.UUID;

import org.ntrloc.graph.configuration.schema.view.DefinedInView;
import org.ntrloc.graph.configuration.schema.view.TargetEntityView;
import org.springframework.lang.Nullable;

/**
 * One perspective on a binary–binary link, as AdminItemLinkPerspectiveView is on an item link: what this side calls it,
 * and the binary type or trait (kind "binary" or "trait") where the other side is. Its properties are its link type's
 * (AdminSchemaView.binaryBinaryLinks, by linkId).
 *
 * @param id the perspective
 * @param linkId its link type
 * @param targets what's at the other side
 * @param description its description
 * @param minCardinality how many links a binary must have through it
 * @param maxCardinality how many it may have
 * @param definedIn where it's inherited from
 * @param symmetric whether both sides share it
 */
public record AdminBinaryBinaryLinkPerspectiveView(UUID id, UUID linkId, List<TargetEntityView> targets, @Nullable String description,
                                                   Integer minCardinality, @Nullable Integer maxCardinality, @Nullable DefinedInView definedIn,
                                                   boolean symmetric) {
}
