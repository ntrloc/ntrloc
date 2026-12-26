/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * One grant compiled from a role: what one principal may do with items in one category, through that role. Properties
 * and link properties (item and binary) map to (read, write); item link lists and binary links to (create, read,
 * delete).
 *
 * @param categoryId the category
 * @param principalType USER or USER_GROUP
 * @param principalId the principal
 * @param itemRead whether items may be read
 * @param itemDelete whether items may be deleted
 * @param properties property access, by property id
 * @param linkProperties link property access, by property id
 * @param linkLists item link list access, by perspective id
 * @param binaryLinkProperties binary link property access, by property id
 * @param binaryLinks binary link access, by perspective id
 * @param transitionIds the transitions it may take
 * @param stateMachineStartIds the state machines it may start
 */
public record CompiledGrant(UUID categoryId, String principalType, UUID principalId, boolean itemRead, boolean itemDelete,
                            Map<UUID, ReadWrite> properties, Map<UUID, ReadWrite> linkProperties,
                            Map<UUID, LinkListAccess> linkLists, Map<UUID, ReadWrite> binaryLinkProperties,
                            Map<UUID, LinkListAccess> binaryLinks, Set<UUID> transitionIds, Set<UUID> stateMachineStartIds) {
    /** Copies the maps and sets. */
    public CompiledGrant {
        properties = Map.copyOf(properties);
        linkProperties = Map.copyOf(linkProperties);
        linkLists = Map.copyOf(linkLists);
        binaryLinkProperties = Map.copyOf(binaryLinkProperties);
        binaryLinks = Map.copyOf(binaryLinks);
        transitionIds = Set.copyOf(transitionIds);
        stateMachineStartIds = Set.copyOf(stateMachineStartIds);
    }

    /**
     * Read and write access.
     *
     * @param read whether it may be read
     * @param write whether it may be written
     */
    public record ReadWrite(boolean read, boolean write) {
        /**
         * Both together: read or write where either does.
         *
         * @param other the other access
         * @return the access
         */
        public ReadWrite or(ReadWrite other) {
            return new ReadWrite(read || other.read, write || other.write);
        }
    }

    /**
     * Create, read and delete access to a link list.
     *
     * @param create whether links may be made
     * @param read whether it may be read
     * @param delete whether links may be removed
     */
    public record LinkListAccess(boolean create, boolean read, boolean delete) {}
}
