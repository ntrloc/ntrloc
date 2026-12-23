/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import org.ntrloc.graph.configuration.schema.view.DefinedInView;
import org.ntrloc.graph.configuration.schema.view.TargetEntityView;

import java.util.List;
import java.util.UUID;

// One perspective on a link: what this side calls it. A symmetric link has a single perspective, shared
// by the items at both ends (both call it the same, e.g. Product's relatedProducts) -- its target is its
// own type. Any other link has two, one per side, and each one's target is where the other one is.
// minimumOnCreate, maximumGoingForward: the limits apply going forward (docs/ntrloc-schema-evolution-plan.md decision 20).
public record AdminItemLinkPerspectiveView(UUID id, UUID linkId, List<TargetEntityView> targets, String description, Integer minCardinality,
                                           Integer maxCardinality, DefinedInView definedIn, boolean symmetric,
                                           boolean minimumOnCreate, boolean maximumGoingForward) {
}
