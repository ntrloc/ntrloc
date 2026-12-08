package org.ntrloc.graph.db.coordinator;

import org.ntrloc.graph.db.partition.ledger.Conformance;
import org.ntrloc.graph.db.partition.register.ConformanceRegister;
import org.ntrloc.graph.db.partition.register.RegisterStoreReader;
import org.ntrloc.graph.db.partition.schema.StructuralRevisions;
import org.ntrloc.graph.db.partition.schema.StructuralRevisions.Judgement;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Where a property write leaves an existing item's structural revision (docs/ntrloc-schema-evolution-plan.md
 * decisions 12-13): its committed values, binary ones included, with the write's diff applied, judged by
 * StructuralRevisions from the item's revision in the conformance register. Used by validation (to refuse) and by
 * the coordinator (to record the conclusion).
 */
@Component
public class ItemRevisions {

    private final RegisterStoreReader register;
    private final ConformanceRegister conformance;
    private final StructuralRevisions revisions;

    public ItemRevisions(RegisterStoreReader register, ConformanceRegister conformance, StructuralRevisions revisions) {
        this.register = register;
        this.conformance = conformance;
        this.revisions = revisions;
    }

    public Judgement judgeWrite(UUID itemId, Map<UUID, Object> diff) {
        return judge(itemId, conformance.current(itemId).orElseThrow().revision(), diff);
    }

    /** The item's committed values, with the diff applied, judged from revision `from` on. */
    Judgement judge(UUID itemId, int from, Map<UUID, Object> diff) {
        UUID itemTypeId = register.findItemTypeId(itemId).orElseThrow();
        Map<UUID, Object> before = new HashMap<>();
        register.binaryPropertyValues(itemId).forEach((property, binary) -> before.put(property, binary.toString()));
        before.putAll(register.currentPropertiesById(itemId, itemTypeId));
        Map<UUID, Object> after = new HashMap<>(before);
        diff.forEach((property, value) -> {
            if (value == null) after.remove(property);
            else after.put(property, value);
        });
        return revisions.judgeWrite(itemTypeId, StructuralRevisions.Element.ITEM, from, before, after);
    }

    /** A write's conclusion: where the judgement leaves the item (its own revision when refused), as of now. */
    Conformance conclude(UUID itemId, Map<UUID, Object> diff) {
        long judgedAt = revisions.currentSchemaRevision();
        return new Conformance(judgeWrite(itemId, diff).revision(), judgedAt);
    }
}
