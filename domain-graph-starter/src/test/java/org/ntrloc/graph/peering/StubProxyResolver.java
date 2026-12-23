/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

// The shared test context's stand-in for the sources proxies point to, in place of peering's own resolver (which asks
// them over HTTP; the two-domain tests use it). Answers only for sources a test has set up (by origin id), and fails
// for one it has marked down; any other source answers nothing.
@Component
@Primary
public class StubProxyResolver implements ProxyResolver {

    private final Map<String, Map<UUID, ResolvedItem>> answers = new ConcurrentHashMap<>();
    private final Set<String> down = ConcurrentHashMap.newKeySet();
    private final Map<String, Integer> calls = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> lastLinks = new ConcurrentHashMap<>();

    /** The links last asked to be followed at this source. */
    public Set<String> lastLinks(String source) {
        return lastLinks.getOrDefault(source, Set.of());
    }

    @Override
    public Map<UUID, ResolvedItem> resolve(String source, Set<UUID> originItemIds, Set<String> links) {
        calls.merge(source, 1, Integer::sum);
        lastLinks.put(source, Set.copyOf(links));
        if (down.contains(source)) throw new IllegalStateException("source '" + source + "' is down");
        Map<UUID, ResolvedItem> known = answers.getOrDefault(source, Map.of());
        return originItemIds.stream().filter(known::containsKey).collect(Collectors.toMap(id -> id, known::get));
    }

    private final Map<String, Map<UUID, ReachedItem>> reachable = new ConcurrentHashMap<>();

    @Override
    public Map<UUID, ReachedItem> reach(String source, Set<UUID> originItemIds, Set<String> links) {
        calls.merge(source, 1, Integer::sum);
        lastLinks.put(source, Set.copyOf(links));
        if (down.contains(source)) throw new IllegalStateException("source '" + source + "' is down");
        Map<UUID, ReachedItem> known = reachable.getOrDefault(source, Map.of());
        return originItemIds.stream().filter(known::containsKey).collect(Collectors.toMap(id -> id, known::get));
    }

    private final Map<String, java.util.List<ReachedItem>> searchable = new ConcurrentHashMap<>();
    private final Map<String, org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec> lastSearch = new ConcurrentHashMap<>();

    /** Answers every search of this type (by its id at the source) with these items, whatever it asks. */
    @Override
    public Found search(String source, UUID originTypeId, org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec spec, boolean displayBinary) {
        calls.merge(source, 1, Integer::sum);
        lastSearch.put(source, spec);
        if (down.contains(source)) throw new IllegalStateException("source '" + source + "' is down");
        if (refusing.contains(source)) throw new IllegalArgumentException("source '" + source + "' refused the search");
        var items = searchable.getOrDefault(source + "/" + originTypeId, java.util.List.of());
        return new Found(items, items.size());
    }

    public void searchable(String source, UUID originTypeId, java.util.List<ReachedItem> items) {
        searchable.put(source + "/" + originTypeId, items);
    }

    /** The spec of the last search asked of this source. */
    public org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec lastSearch(String source) {
        return lastSearch.get(source);
    }

    public void reachable(String source, ReachedItem item) {
        reachable.computeIfAbsent(source, s -> new ConcurrentHashMap<>()).put(item.id(), item);
    }

    public void answer(String source, UUID originItemId, ResolvedItem item) {
        answers.computeIfAbsent(source, s -> new ConcurrentHashMap<>()).put(originItemId, item);
    }

    private final Set<String> refusing = ConcurrentHashMap.newKeySet();

    /** Refuses every search, as a source does one naming a property it doesn't lend. */
    public void refusing(String source) {
        refusing.add(source);
    }

    public void down(String source) {
        down.add(source);
    }

    public int calls(String source) {
        return calls.getOrDefault(source, 0);
    }
}
