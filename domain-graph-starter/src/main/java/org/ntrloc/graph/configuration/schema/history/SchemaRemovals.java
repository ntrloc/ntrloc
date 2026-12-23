/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.history;

import org.ntrloc.graph.configuration.schema.type.SchemaElementStatusStore;
import org.ntrloc.graph.configuration.schema.type.SchemaElementStatusStore.Entry;
import org.ntrloc.graph.configuration.schema.history.SchemaRestoreStore.Removed;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.UUID;

/**
 * What's been removed from the schema, for admins (docs/ntrloc-schema-evolution-plan.md step 5.2, decision 25): each
 * removal by the element removed, with what it took along and the element's removals and restores so far.
 */
@Component
public class SchemaRemovals {

    public record Element(String kind, UUID id, String name, @Nullable String parent) {}

    public record Removal(UUID removalId, Element element, boolean restorable, OffsetDateTime at, @Nullable String by, long schemaRevision,
                          List<Element> alsoRemoved, List<Entry> history) {}

    // The element a removal was of: the first of these kinds among what it took.
    private static final List<String> ORDER = List.of("item-type", "trait", "link", "binary-link", "state-machine", "controlled-list", "state",
            "property-group", "property", "transition", "perspective", "binary-link-perspective");

    private final SchemaRestoreStore restores;
    private final SchemaElementStatusStore statuses;
    private final RestoreMutationApplier restoreApplier;

    public SchemaRemovals(SchemaRestoreStore restores, SchemaElementStatusStore statuses, RestoreMutationApplier restoreApplier) {
        this.restores = restores;
        this.statuses = statuses;
        this.restoreApplier = restoreApplier;
    }

    /** Every removal not restored since, newest first. */
    public List<Removal> all() {
        Map<UUID, Entry> entries = statuses.removals();
        Comparator<Removed> byKind = Comparator.comparingInt((Removed r) -> ORDER.indexOf(r.kind())).thenComparing(r -> String.valueOf(r.name()));
        return restores.removed().stream().collect(Collectors.groupingBy(Removed::removalId)).entrySet().stream()
                .filter(e -> entries.containsKey(e.getKey()))
                .map(e -> {
                    List<Removed> taken = e.getValue().stream().sorted(byKind).toList();
                    Removed root = taken.getFirst();
                    Entry entry = entries.get(e.getKey());
                    return new Removal(e.getKey(), element(root), restoreApplier.canRestore(root.kind(), root.id()), entry.at(),
                            entry.actorName(), entry.schemaRevision(), taken.subList(1, taken.size()).stream().map(SchemaRemovals::element).toList(),
                            statuses.history(root.id()));
                })
                .sorted(Comparator.comparing(Removal::at).reversed())
                .toList();
    }

    private static Element element(Removed removed) {
        return new Element(removed.kind(), removed.id(), removed.name(), removed.parent());
    }
}
