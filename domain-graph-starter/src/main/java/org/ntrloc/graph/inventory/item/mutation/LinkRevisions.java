/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.ledger.Conformance;
import org.ntrloc.graph.inventory.item.conformance.LinkConformanceRegister;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions.Judgement;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Where a property write leaves a link's revision: as for items (ItemRevisions), its committed values with the diff
 * applied, judged by its link type's revisions from the link's own, in the link conformance register. A link is judged
 * by its own revision alone, never by its ends'.
 */
@Component
public class LinkRevisions {

    private final RegisterStoreReader register;
    private final LinkConformanceRegister conformance;
    private final StructuralRevisions revisions;

    /**
     * Creates the judge.
     *
     * @param register reads links' values
     * @param conformance the links' conformance
     * @param revisions structural revisions
     */
    public LinkRevisions(RegisterStoreReader register, LinkConformanceRegister conformance, StructuralRevisions revisions) {
        this.register = register;
        this.conformance = conformance;
        this.revisions = revisions;
    }

    /**
     * Judges a write to an existing link, from its current revision.
     *
     * @param linkId the link
     * @param diff the write's values, by property id
     * @return the judgement
     */
    public Judgement judgeWrite(UUID linkId, Map<UUID, Object> diff) {
        return judge(linkId, conformance.current(linkId).orElseThrow().revision(), diff);
    }

    /** The link's committed values, with the diff applied, judged from revision {@code from} on. */
    Judgement judge(UUID linkId, int from, Map<UUID, Object> diff) {
        UUID linkTypeId = register.findLinkTypeId(linkId).orElseThrow();
        Map<UUID, Object> before = new HashMap<>(register.currentLinkPropertiesById(linkId, linkTypeId));
        Map<UUID, Object> after = new HashMap<>(before);
        diff.forEach((property, value) -> {
            if (value == null) after.remove(property);
            else after.put(property, value);
        });
        return revisions.judgeWrite(linkTypeId, StructuralRevisions.Element.LINK, from, before, after);
    }

    /** A write's conclusion: where the judgement leaves the link (its own revision when refused), as of now. */
    Conformance conclude(UUID linkId, Map<UUID, Object> diff) {
        long judgedAt = revisions.currentSchemaRevision();
        return new Conformance(judgeWrite(linkId, diff).revision(), judgedAt);
    }
}
