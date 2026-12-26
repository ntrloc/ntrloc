/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.history;

import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.ntrloc.graph.configuration.schema.type.SchemaElements;
import org.ntrloc.graph.configuration.schema.type.SchemaElements.Element;
import org.ntrloc.graph.configuration.schema.type.SchemaElementStatusStore;
import org.ntrloc.graph.configuration.schema.type.SchemaElementStatusStore.Status;
import org.ntrloc.graph.configuration.schema.revision.SchemaRevisionStore;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The schema's history in the live changelog: for a batch of schema changes, one new schema revision, and one entry per
 * element it created, changed, removed or restored ({@code <kind>.created}, {@code .updated}, {@code .removed}, {@code .restored}; {@code .deleted}
 * only for a trait implementation), with the element before and after. A removal or restore also appends the element's
 * status entry. Worked out by comparing the schema's stored elements before and after the batch, so a
 * cascade (an item type's properties going with it) is recorded as what it really removed.
 */
@Component
public class SchemaHistory {

    private static final String REMOVED = "removed";
    private static final String RESTORED = "restored";

    private final SchemaElements elements;
    private final SchemaRevisionStore revisions;
    private final ChangeLog changeLog;
    private final SchemaElementStatusStore statuses;

    /**
     * Creates the history.
     *
     * @param elements the schema as stored
     * @param revisions the schema revisions
     * @param changeLog the live changelog
     * @param statuses removals and restores
     */
    public SchemaHistory(SchemaElements elements, SchemaRevisionStore revisions, ChangeLog changeLog, SchemaElementStatusStore statuses) {
        this.elements = elements;
        this.revisions = revisions;
        this.changeLog = changeLog;
        this.statuses = statuses;
    }

    /**
     * Holds the schema for the batch (batches go one at a time, so each compares against the one before it) and
     * returns it as it is now, to compare with after the batch.
     *
     * @return the schema as stored, by element key
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Element> before() {
        revisions.lock();
        return elements.snapshot();
    }

    /**
     * Records what the batch changed since {@code before}, in the batch's transaction, as one new schema revision. A
     * batch that changed nothing makes none. Returns the schema revision the schema is now at.
     *
     * @param before the schema before the batch
     * @return the schema revision
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public long recordSince(Map<String, Element> before) {
        Map<String, Element> after = elements.snapshot();
        Set<String> keys = new LinkedHashSet<>(before.keySet());
        keys.addAll(after.keySet());
        List<String> changed = keys.stream().filter(key -> !same(before.get(key), after.get(key))).toList();
        if (changed.isEmpty()) return revisions.current();
        long revision = revisions.next();
        for (String key : changed) {
            Element was = before.get(key);
            Element is = after.get(key);
            Element either = is != null ? is : was;
            Set<UUID> refs = new LinkedHashSet<>(either.refs());
            if (was != null) refs.addAll(was.refs());
            String change = change(was, is);
            changeLog.appendSchemaChange(revision, either.kind() + "." + change, key, refs, was == null ? null : was.fields(),
                    is == null ? null : is.fields());
            if (change.equals(REMOVED)) statuses.append(is.kind(), id(is), Status.REMOVED, removal(is), revision);
            if (change.equals(RESTORED)) statuses.append(is.kind(), id(is), Status.RESTORED, removal(was), revision);
        }
        return revision;
    }

    private static boolean same(Element was, Element is) {
        return was != null && is != null && was.fields().equals(is.fields());
    }

    private static String change(Element was, Element is) {
        if (was == null) return "created";
        if (is == null) return "deleted";
        if (removal(was) == null && removal(is) != null) return REMOVED;
        if (removal(was) != null && removal(is) == null) return RESTORED;
        return "updated";
    }

    private static UUID removal(Element element) {
        Object removal = element.fields().get("removal_id");
        return removal == null ? null : UUID.fromString(removal.toString());
    }

    private static UUID id(Element element) {
        return UUID.fromString(element.fields().get("id").toString());
    }
}
