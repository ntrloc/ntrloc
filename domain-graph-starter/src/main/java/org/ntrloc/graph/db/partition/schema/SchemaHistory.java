package org.ntrloc.graph.db.partition.schema;

import org.ntrloc.graph.db.partition.changelog.ChangeLog;
import org.ntrloc.graph.db.partition.schema.repository.SchemaElements;
import org.ntrloc.graph.db.partition.schema.repository.SchemaElements.Element;
import org.ntrloc.graph.db.partition.schema.repository.SchemaRevisionStore;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The schema's history in the live changelog (docs/ntrloc-schema-evolution-plan.md steps 1.1, 1.2): for a batch of
 * schema changes, one new schema revision, and one entry per element it created, changed or deleted (`<kind>.created`, `.updated`, `.deleted`), with the
 * element before and after. Worked out by comparing the schema's stored elements before and after the batch, so a
 * cascade (an item type's properties going with it) is recorded as what it really removed.
 */
@Component
public class SchemaHistory {

    private final SchemaElements elements;
    private final SchemaRevisionStore revisions;
    private final ChangeLog changeLog;

    public SchemaHistory(SchemaElements elements, SchemaRevisionStore revisions, ChangeLog changeLog) {
        this.elements = elements;
        this.revisions = revisions;
        this.changeLog = changeLog;
    }

    /**
     * Holds the schema for the batch (batches go one at a time, so each compares against the one before it) and
     * returns it as it is now, to compare with after the batch.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Element> before() {
        revisions.lock();
        return elements.snapshot();
    }

    /**
     * Records what the batch changed since `before`, in the batch's transaction, as one new schema revision. A
     * batch that changed nothing makes none. Returns the schema revision the schema is now at.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public long record(Map<String, Element> before) {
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
            changeLog.appendSchemaChange(revision, either.kind() + "." + change(was, is), key, refs, was == null ? null : was.fields(),
                    is == null ? null : is.fields());
        }
        return revision;
    }

    private static boolean same(Element was, Element is) {
        return was != null && is != null && was.fields().equals(is.fields());
    }

    private static String change(Element was, Element is) {
        if (was == null) return "created";
        return is == null ? "deleted" : "updated";
    }
}
