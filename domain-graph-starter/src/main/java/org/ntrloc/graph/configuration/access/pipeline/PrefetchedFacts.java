/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.FactResolver;
import org.ntrloc.graph.configuration.access.lang.ReadPaths.ReadPath;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The register's facts for deciding many items at once: what their pipelines read along each read path is fetched
 * a step at a time for all of them (one query per step, and per type for the properties at the end), not an item at
 * a time. Anything not prefetched (links themselves and their properties among it) is read from the register when
 * asked, and kept.
 */
final class PrefetchedFacts implements FactResolver {

    private final RegisterStoreReader register;
    private final Map<UUID, Map<UUID, List<UUID>>> linkedByPerspective = new HashMap<>();
    private final Map<UUID, Map<UUID, Object>> properties = new HashMap<>();
    private final Map<UUID, Map<UUID, List<LinkRef>>> links = new HashMap<>();
    private final Map<UUID, Map<UUID, Object>> linkProperties = new HashMap<>();

    PrefetchedFacts(RegisterStoreReader register) {
        this.register = register;
    }

    /** Fetches along each path from the given items. */
    void prefetch(Collection<UUID> items, Set<ReadPath> paths) {
        for (ReadPath path : paths) {
            if (path.perspectives().isEmpty()) continue;
            Set<UUID> current = new HashSet<>(items);
            for (UUID perspective : path.perspectives()) {
                Map<UUID, List<UUID>> linked = linkedByPerspective.computeIfAbsent(perspective, _ -> new HashMap<>());
                Set<UUID> missing = new HashSet<>(current);
                missing.removeAll(linked.keySet());
                if (!missing.isEmpty()) {
                    Map<UUID, List<UUID>> fetched = register.linkedItemIds(missing, perspective);
                    missing.forEach(item -> linked.put(item, fetched.getOrDefault(item, List.of())));
                }
                Set<UUID> next = new HashSet<>();
                current.forEach(item -> next.addAll(linked.get(item)));
                current = next;
            }
            if (path.fact() != null && !path.onLink()) prefetchProperties(current);
        }
    }

    private void prefetchProperties(Set<UUID> items) {
        Set<UUID> missing = new HashSet<>(items);
        missing.removeAll(properties.keySet());
        if (missing.isEmpty()) return;
        Map<UUID, Set<UUID>> byType = new HashMap<>();
        register.itemTypeIds(missing).forEach((item, type) -> byType.computeIfAbsent(type, _ -> new HashSet<>()).add(item));
        byType.forEach((type, ids) -> properties.putAll(register.currentPropertiesById(type, ids)));
    }

    @Override
    public List<UUID> linkedItemIds(UUID itemId, UUID linkPerspectiveId) {
        return linkedByPerspective.computeIfAbsent(linkPerspectiveId, _ -> new HashMap<>())
                .computeIfAbsent(itemId, _ -> register.linkedItemIds(itemId, linkPerspectiveId));
    }

    @Override
    public Map<UUID, Object> propertiesOfItem(UUID itemId) {
        return properties.computeIfAbsent(itemId, register::propertiesOfItem);
    }

    @Override
    public UUID currentStateId(UUID itemId, UUID stateMachineId) {
        return register.currentStateId(itemId, stateMachineId);
    }

    @Override
    public List<LinkRef> linksOf(UUID itemId, UUID linkPerspectiveId) {
        return links.computeIfAbsent(linkPerspectiveId, _ -> new HashMap<>()).computeIfAbsent(itemId, _ -> register.linksOf(itemId, linkPerspectiveId));
    }

    @Override
    public Map<UUID, Object> propertiesOfLink(UUID linkId) {
        return linkProperties.computeIfAbsent(linkId, register::propertiesOfLink);
    }
}
