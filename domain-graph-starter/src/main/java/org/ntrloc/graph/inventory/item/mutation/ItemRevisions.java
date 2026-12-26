/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.ledger.Conformance;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions.Judgement;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Where a property write leaves an existing item's structural revision: its committed values, binary ones included,
 * with the write's diff applied, judged by StructuralRevisions from the item's revision in the conformance register.
 * Used by validation (to refuse) and by the coordinator (to record the conclusion).
 */
@Component
public class ItemRevisions {

    private final RegisterStoreReader register;
    private final ConformanceRegister conformance;
    private final StructuralRevisions revisions;

    /**
     * Creates the judge.
     *
     * @param register reads items' values
     * @param conformance the items' conformance
     * @param revisions structural revisions
     */
    public ItemRevisions(RegisterStoreReader register, ConformanceRegister conformance, StructuralRevisions revisions) {
        this.register = register;
        this.conformance = conformance;
        this.revisions = revisions;
    }

    /**
     * Judges a write to an existing item, from its current revision.
     *
     * @param itemId the item
     * @param diff the write's values, by property id
     * @return the judgement
     */
    public Judgement judgeWrite(UUID itemId, Map<UUID, Object> diff) {
        return judge(itemId, conformance.current(itemId).orElseThrow().revision(), diff);
    }

    /** The item's committed values, with the diff applied, judged from revision {@code from} on. */
    Judgement judge(UUID itemId, int from, Map<UUID, Object> diff) {
        UUID itemTypeId = register.findItemTypeId(itemId).orElseThrow();
        Map<UUID, Object> before = new HashMap<>(register.currentPropertiesById(itemId, itemTypeId));
        Map<UUID, Object> after = new HashMap<>(before);
        diff.forEach((property, value) -> {
            if (value == null) after.remove(property);
            else after.put(property, value);
        });
        return revisions.judgeWrite(itemTypeId, StructuralRevisions.Element.ITEM, from, before, after);
    }

    /**
     * A write's conclusion: where the judgement leaves the item (its own revision when refused), as of now.
     *
     * @param itemId the item
     * @param diff the write's values, by property id
     * @return the conformance
     */
    public Conformance conclude(UUID itemId, Map<UUID, Object> diff) {
        long judgedAt = revisions.currentSchemaRevision();
        return new Conformance(judgeWrite(itemId, diff).revision(), judgedAt);
    }
}
