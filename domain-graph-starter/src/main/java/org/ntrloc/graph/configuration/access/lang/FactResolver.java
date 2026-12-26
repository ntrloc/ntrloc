/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * How conditions read register data beyond the item at hand: items across links, their properties and states, and
 * links' own properties. RegisterStore in production, an in-memory fake in tests; this package never touches a
 * database.
 */
public interface FactResolver {

    /**
     * Every item on the other end of linkPerspectiveId, as seen from itemId's own side -- 0, 1, or many results
     * regardless of the step's own `each` flag; it's ContextResolver, not this method, that decides whether more than
     * one result is allowed for a given step.
     */
    List<UUID> linkedItemIds(UUID itemId, UUID linkPerspectiveId);

    /**
     * An item's own current properties, keyed by property id -- the same shape a pipeline's root item's properties
     * already arrive in, for any OTHER item reached by traversal.
     */
    Map<UUID, Object> propertiesOfItem(UUID itemId);

    /**
     * An item's current state in the given state machine, or null if that machine has never been started on this item.
     */
    UUID currentStateId(UUID itemId, UUID stateMachineId);

    /** A link of an item on one of its perspectives, and the item at its far end. */
    record LinkRef(UUID linkId, UUID farItemId) {}

    /** Every link itemId has on linkPerspectiveId -- what a StepToLink stands on, one per link. */
    List<LinkRef> linksOf(UUID itemId, UUID linkPerspectiveId);

    /** A link's own current properties, keyed by property id. */
    Map<UUID, Object> propertiesOfLink(UUID linkId);

    // What every legacy (pre-multi-instance-traversal) call site effectively had: no way to answer
    // any of the above. Used by SignalEvaluator/PipelineEvaluator's own legacy overloads so a caller
    // that never supplies a real FactResolver keeps throwing UnsupportedOperationException for
    // exactly the contexts that always threw, rather than silently returning nothing.
    static FactResolver unsupported() {
        return new FactResolver() {
            public List<UUID> linkedItemIds(UUID itemId, UUID linkPerspectiveId) {
                throw new UnsupportedOperationException("No FactResolver supplied for link traversal");
            }

            public Map<UUID, Object> propertiesOfItem(UUID itemId) {
                throw new UnsupportedOperationException("No FactResolver supplied for cross-item property lookup");
            }

            public UUID currentStateId(UUID itemId, UUID stateMachineId) {
                throw new UnsupportedOperationException("No FactResolver supplied for state machine lookup");
            }

            public List<LinkRef> linksOf(UUID itemId, UUID linkPerspectiveId) {
                throw new UnsupportedOperationException("No FactResolver supplied for link traversal");
            }

            public Map<UUID, Object> propertiesOfLink(UUID linkId) {
                throw new UnsupportedOperationException("No FactResolver supplied for link property lookup");
            }
        };
    }
}
