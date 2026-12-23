/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * One grant compiled from a role (docs/ntrloc-roles-plan.md A.3): what one principal may do with items in one
 * category, through that role. Properties and link properties (item and binary) map to (read, write); item link lists
 * and binary links to (create, read, delete).
 */
public record CompiledGrant(UUID categoryId, String principalType, UUID principalId, boolean itemRead, boolean itemDelete,
                            Map<UUID, ReadWrite> properties, Map<UUID, ReadWrite> linkProperties,
                            Map<UUID, LinkListAccess> linkLists, Map<UUID, ReadWrite> binaryLinkProperties,
                            Map<UUID, LinkListAccess> binaryLinks, Set<UUID> transitionIds, Set<UUID> stateMachineStartIds) {
    public CompiledGrant {
        properties = Map.copyOf(properties);
        linkProperties = Map.copyOf(linkProperties);
        linkLists = Map.copyOf(linkLists);
        binaryLinkProperties = Map.copyOf(binaryLinkProperties);
        binaryLinks = Map.copyOf(binaryLinks);
        transitionIds = Set.copyOf(transitionIds);
        stateMachineStartIds = Set.copyOf(stateMachineStartIds);
    }

    public record ReadWrite(boolean read, boolean write) {
        /** Both together: read or write where either does. */
        public ReadWrite or(ReadWrite other) {
            return new ReadWrite(read || other.read, write || other.write);
        }
    }

    public record LinkListAccess(boolean create, boolean read, boolean delete) {}
}
