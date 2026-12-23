/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/**
 * Domain peering: lending to and receiving from other domains, and what the rest of a domain uses to tell foreign
 * things from local ones. Always on; peers can be set up once an admin has given this domain a name and URL
 * (PeeringSelfService). See docs/domain-peering-design-summary.md (ntrloc-experimental), section 11.
 *
 * <p>A proxy for a foreign item is an ordinary local item of an ordinary local item type, so links,
 * cardinality and projections treat it like any other item. What marks either as foreign is its
 * {@link org.ntrloc.graph.peering.ForeignOrigin}, read through {@link org.ntrloc.graph.peering.PeeringOrigins}.
 *
 * <p>The rest of the starter reaches origins and the journal only through PeeringOrigins, PeeringOriginWriter and
 * the journal's reader and writer; most of this package is package-private.
 */
package org.ntrloc.graph.peering;
