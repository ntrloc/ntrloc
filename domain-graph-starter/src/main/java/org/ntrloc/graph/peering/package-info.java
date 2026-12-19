/**
 * The domain peering framework: what a peering implementation plugs into, and what the rest of a domain
 * uses to tell foreign things from local ones. The implementation is org.ntrloc.peering, on only
 * when ntrloc.peering.domain is set; with it off nothing is ever foreign. See docs/domain-peering-design-summary.md (ntrloc-experimental),
 * section 11.
 *
 * <p>A proxy for a foreign item is an ordinary local item of an ordinary local item type, so links,
 * cardinality and projections treat it like any other item. What marks either as foreign is its
 * {@link org.ntrloc.graph.peering.ForeignOrigin}, read through {@link org.ntrloc.graph.peering.PeeringOrigins}.
 *
 * <p>The rest of the starter stores none of it: origins and the journal are the implementation's, behind
 * PeeringOrigins, PeeringOriginWriter and the journal's reader and writer. Without one, NoPeeringAutoConfiguration's
 * defaults say nothing is foreign.
 */
package org.ntrloc.graph.peering;
