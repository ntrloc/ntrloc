/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.history;

import org.ntrloc.graph.configuration.schema.type.SchemaMutationValidation;
import org.ntrloc.graph.configuration.schema.mutation.DefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.RestoreDefinitionMutation;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.configuration.schema.history.SchemaRestoreStore.Orphan;
import org.ntrloc.graph.configuration.schema.history.SchemaRestoreStore.Removed;
import org.ntrloc.graph.configuration.schema.type.SchemaStore;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Restores a removed element as it was, with its id, and everything its removal took along. Refused while anything
 * coming back would sit under a removed parent, or would take a name that's in use now. Its revisions follow as for any
 * added element (StructuralRevisions, CardinalityRevisions).
 */
@Component
public class RestoreMutationApplier {

    static final Set<String> RESTORABLE = Set.of("item-type", "trait", "link", "binary-link", "property-group", "property");

    private final SchemaRestoreStore restores;
    private final SchemaStore store;
    private final PeeringOrigins peeringOrigins;

    RestoreMutationApplier(SchemaRestoreStore restores, SchemaStore store, PeeringOrigins peeringOrigins) {
        this.restores = restores;
        this.store = store;
        this.peeringOrigins = peeringOrigins;
    }

    /**
     * Whether a removed element can be restored on its own. A lent item type can't: it was another domain's definition,
     * removed when the relationship it came over ended, and comes back only by being lent again (org.ntrloc.graph.peering).
     */
    boolean canRestore(String kind, UUID id) {
        return RESTORABLE.contains(kind) && !("item-type".equals(kind) && peeringOrigins.isForeignType(id));
    }

    /**
     * Applies a mutation, if it's a restore.
     *
     * @param mutation the mutation
     * @return whether it was a restore
     */
    public boolean apply(DefinitionMutation mutation) {
        if (!(mutation instanceof RestoreDefinitionMutation m)) return false;
        List<Removed> removed = restores.removed();
        Removed element = removed.stream().filter(r -> r.id().equals(m.id())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Nothing removed has the id " + m.id()));
        if (!RESTORABLE.contains(element.kind())) {
            throw new IllegalArgumentException("A " + element.kind().replace('-', ' ') + " comes back only with what it was removed with");
        }
        if (!canRestore(element.kind(), element.id())) {
            throw new IllegalArgumentException("The item type '" + element.name() + "' was lent by another domain; it comes back only by being lent again");
        }
        Map<UUID, Removed> coming = removed.stream().filter(r -> r.removalId().equals(element.removalId()))
                .collect(Collectors.toMap(Removed::id, Function.identity()));
        m.names().forEach((id, name) -> rename(coming.get(id), id, name));
        List<String> taken = restores.takenNames(element.removalId());
        if (!taken.isEmpty()) throw new IllegalArgumentException("The " + taken.getFirst() + " exists now; restore it under another name");
        restores.restoreElement(element.kind(), element.id(), element.removalId());
        requireNoOrphans();
        restores.restoreRemoval(element.removalId());
        requireNoOrphans();
        restores.detachRemovedLists();
        SchemaMutationValidation.requireNoNameCollisions(store, restores);
        return true;
    }

    private void rename(Removed element, UUID id, String name) {
        if (element == null || !SchemaRestoreStore.renameable(element.kind())) {
            throw new IllegalArgumentException("Only a named element coming back can be renamed: " + id);
        }
        if (name == null || name.isBlank()) throw new IllegalArgumentException("A new name can't be blank");
        restores.rename(element.kind(), id, name);
    }

    private void requireNoOrphans() {
        restores.orphans().stream().findFirst().ifPresent(this::refuse);
    }

    private void refuse(Orphan orphan) {
        throw new IllegalArgumentException("The " + orphan.kind() + " '" + orphan.name() + "' can't come back while the " + orphan.parentKind()
                + " '" + orphan.parentName() + "' is removed; restore that first");
    }
}
