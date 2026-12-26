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
     * regardless of the step's own {@code each} flag; it's ContextResolver, not this method, that decides whether more than
     * one result is allowed for a given step.
     *
     * @param itemId the item
     * @param linkPerspectiveId the perspective
     * @return the items
     */
    List<UUID> linkedItemIds(UUID itemId, UUID linkPerspectiveId);

    /**
     * An item's own current properties, keyed by property id -- the same shape a pipeline's root item's properties
     * already arrive in, for any OTHER item reached by traversal.
     *
     * @param itemId the item
     * @return the properties
     */
    Map<UUID, Object> propertiesOfItem(UUID itemId);

    /**
     * An item's current state in the given state machine, or null if that machine has never been started on this item.
     *
     * @param itemId the item
     * @param stateMachineId the state machine
     * @return the state's id, or null
     */
    UUID currentStateId(UUID itemId, UUID stateMachineId);

    /**
     * A link of an item on one of its perspectives, and the item at its far end.
     *
     * @param linkId the link
     * @param farItemId the item at its far end
     */
    record LinkRef(UUID linkId, UUID farItemId) {}

    /**
     * Every link itemId has on linkPerspectiveId -- what a StepToLink stands on, one per link.
     *
     * @param itemId the item
     * @param linkPerspectiveId the perspective
     * @return the links
     */
    List<LinkRef> linksOf(UUID itemId, UUID linkPerspectiveId);

    /**
     * A link's own current properties, keyed by property id.
     *
     * @param linkId the link
     * @return the properties
     */
    Map<UUID, Object> propertiesOfLink(UUID linkId);

    /**
     * A resolver that answers nothing, throwing UnsupportedOperationException: for callers that never read beyond the
     * item.
     *
     * @return the resolver
     */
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
