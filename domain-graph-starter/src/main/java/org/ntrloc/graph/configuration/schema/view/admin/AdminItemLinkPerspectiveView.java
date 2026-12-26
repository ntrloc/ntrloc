/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import org.ntrloc.graph.configuration.schema.view.DefinedInView;
import org.ntrloc.graph.configuration.schema.view.TargetEntityView;

import java.util.List;
import java.util.UUID;

/**
 * One perspective on a link: what this side calls it. A symmetric link has a single perspective, shared by the items at
 * both ends, whose target is its own type; any other link has two, one per side, each one's target where the other one
 * is.
 *
 * @param id the perspective
 * @param linkId its link type
 * @param targets where the other side is
 * @param description its description
 * @param minCardinality how many links an item must have through it
 * @param maxCardinality how many it may have
 * @param definedIn where it's inherited from
 * @param symmetric whether both sides share it
 * @param minimumOnCreate whether the minimum applies only going forward, to new items
 * @param maximumGoingForward whether the maximum applies only going forward
 */
public record AdminItemLinkPerspectiveView(UUID id, UUID linkId, List<TargetEntityView> targets, String description, Integer minCardinality,
                                           Integer maxCardinality, DefinedInView definedIn, boolean symmetric,
                                           boolean minimumOnCreate, boolean maximumGoingForward) {
}
