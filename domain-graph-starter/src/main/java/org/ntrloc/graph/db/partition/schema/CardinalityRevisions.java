package org.ntrloc.graph.db.partition.schema;

import org.ntrloc.graph.db.partition.changelog.ChangeLog;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView;
import org.ntrloc.graph.db.partition.schema.repository.CardinalityRevisionStore;
import org.ntrloc.graph.db.partition.schema.repository.CardinalityRevisionStore.Revision;
import org.ntrloc.graph.db.partition.schema.event.SchemaCacheRebuilt;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Perspectives' cardinality revisions (docs/ntrloc-schema-evolution-plan.md step 4.3, decision 23): what an item's link
 * count on a perspective is judged by. A raised minimum or a lowered maximum makes the next revision; anything else
 * (a widened target, a loosened limit, a rename) updates the latest in place (decisions 6, 21). A perspective is the
 * same one on every type that has it (one declared on a trait or supertype is inherited, not copied), so it has one set.
 * A new perspective with a minimum, added to types that already have items, starts at a revision without the minimum:
 * every existing item meets its first revision.
 */
@Service
public class CardinalityRevisions {

    static final String CARDINALITY_KEY_PREFIX = "cardinality:";

    private final CardinalityRevisionStore store;
    private final ChangeLog changeLog;
    private final ApplicationEventPublisher events;
    private final Map<UUID, List<Revision>> cache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicLong cacheGeneration = new java.util.concurrent.atomic.AtomicLong();

    public CardinalityRevisions(CardinalityRevisionStore store, ChangeLog changeLog, ApplicationEventPublisher events) {
        this.store = store;
        this.changeLog = changeLog;
        this.events = events;
    }

    public Optional<Revision> latest(UUID perspectiveId) {
        return store.latest(perspectiveId);
    }

    /** Each perspective's revisions, oldest first, by perspective id: cached until the schema cache is next rebuilt. */
    public Map<UUID, List<Revision>> all(java.util.Collection<UUID> perspectiveIds) {
        Map<UUID, List<Revision>> all = new HashMap<>();
        List<UUID> missing = new ArrayList<>();
        perspectiveIds.forEach(id -> {
            List<Revision> cached = cache.get(id);
            if (cached == null) missing.add(id);
            else all.put(id, cached);
        });
        if (missing.isEmpty()) return all;
        long generation = cacheGeneration.get();
        Map<UUID, List<Revision>> loaded = store.all(missing);
        missing.forEach(id -> {
            List<Revision> revisions = loaded.getOrDefault(id, List.of());
            all.put(id, revisions);
            if (cacheGeneration.get() == generation) cache.putIfAbsent(id, revisions);
        });
        return all;
    }

    // A load started before this doesn't keep its answer (all checks the generation).
    @EventListener(SchemaCacheRebuilt.class)
    void forget() {
        cacheGeneration.incrementAndGet();
        cache.clear();
    }

    /** The perspective's revisions from `revision` on, oldest first. */
    public List<Revision> from(UUID perspectiveId, int revision) {
        return store.from(perspectiveId, revision);
    }

    /**
     * The newest of a perspective's `revisions`, from `from` on, whose limits a link count of `count` meets; empty
     * when none does. Conformance never goes back, so only an item's own revision and later ones count; `from` 0: an
     * item not judged on the perspective yet.
     */
    public static Optional<Integer> newestMet(List<Revision> revisions, int from, int count) {
        for (Revision r : revisions.reversed()) {
            if (r.revision() < from) break;
            if (r.metBy(count)) return Optional.of(r.revision());
        }
        return Optional.empty();
    }

    /** The item types that have this perspective, declared or inherited (abstract ones included). */
    public static List<UUID> itemTypesWith(AdminSchemaView schema, UUID perspectiveId) {
        Declared declared = perspectives(schema).get(perspectiveId);
        return declared == null ? List.of() : declared.itemTypes();
    }

    /** Each perspective an item of this type has, by id. */
    public static List<UUID> perspectivesOf(AdminSchemaView schema, UUID itemTypeId) {
        return schema.items().stream().filter(t -> t.id().equals(itemTypeId) && t.links() != null).findFirst()
                .map(t -> t.links().values().stream().flatMap(List::stream).map(AdminItemLinkPerspectiveView::id).distinct().toList())
                .orElse(List.of());
    }

    /**
     * Whether an item meeting `earlier` might not meet `now`. A limit that applies going forward binds no existing item,
     * so setting one makes no revision, and making one apply to every item is a tightening.
     */
    static boolean tightens(Revision earlier, Revision now) {
        if (bindingMin(now) > bindingMin(earlier)) return true;
        Integer max = bindingMax(now);
        Integer was = bindingMax(earlier);
        return max != null && (was == null || max < was);
    }

    private static int bindingMin(Revision r) {
        return r.minOnCreate() ? 0 : r.min();
    }

    @Nullable
    private static Integer bindingMax(Revision r) {
        return r.maxGoingForward() ? null : r.max();
    }

    /** Brings every perspective's revisions up to the schema as it now is, as part of `schemaRevision`. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void keepUp(AdminSchemaView schema, long schemaRevision) {
        Map<UUID, Revision> latest = store.latest();
        Map<UUID, List<UUID>> revised = new HashMap<>();
        for (var perspective : perspectives(schema).entrySet()) {
            UUID id = perspective.getKey();
            AdminItemLinkPerspectiveView p = perspective.getValue().view();
            int min = p.minCardinality() == null ? 0 : p.minCardinality();
            Integer max = p.maxCardinality();
            Revision was = latest.get(id);
            if (was == null) {
                if (min > 0 && !p.minimumOnCreate() && store.anyItems(perspective.getValue().itemTypes())) {
                    addRevision(id, schemaRevision, new Revision(1, 0, max, false, p.maximumGoingForward()));
                    addRevision(id, schemaRevision, new Revision(2, min, max, false, p.maximumGoingForward()));
                } else {
                    addRevision(id, schemaRevision, new Revision(1, min, max, p.minimumOnCreate(), p.maximumGoingForward()));
                }
                continue;
            }
            Revision now = new Revision(was.revision(), min, max, p.minimumOnCreate(), p.maximumGoingForward());
            if (tightens(was, now)) {
                addRevision(id, schemaRevision, new Revision(was.revision() + 1, min, max, now.minOnCreate(), now.maxGoingForward()));
                revised.put(id, List.copyOf(perspective.getValue().itemTypes()));
            } else if (!now.equals(was)) {
                store.update(id, schemaRevision, now);
            }
        }
        if (!revised.isEmpty()) events.publishEvent(new CardinalityRevisionsMade(revised));
    }

    private void addRevision(UUID perspectiveId, long schemaRevision, Revision revision) {
        store.insert(perspectiveId, schemaRevision, revision);
        changeLog.appendSchemaChange(schemaRevision, "cardinality.revised", CARDINALITY_KEY_PREFIX + perspectiveId, List.of(perspectiveId),
                revision.revision() == 1 ? null : Map.of("revision", revision.revision() - 1), summary(revision));
    }

    private static Map<String, Object> summary(Revision revision) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("revision", revision.revision());
        summary.put("min", revision.min());
        summary.put("max", revision.max());
        if (revision.minOnCreate()) summary.put("minOnCreate", true);
        if (revision.maxGoingForward()) summary.put("maxGoingForward", true);
        return summary;
    }

    /** A perspective as declared, and the concrete or abstract item types that have it (by declaration or inheritance). */
    private record Declared(AdminItemLinkPerspectiveView view, List<UUID> itemTypes) {}

    private static Map<UUID, Declared> perspectives(AdminSchemaView schema) {
        Map<UUID, Declared> all = new HashMap<>();
        for (AdminItemDefinitionView type : schema.items()) {
            if (type.links() == null) continue;
            type.links().values().forEach(list -> list.forEach(p ->
                    all.computeIfAbsent(p.id(), _ -> new Declared(p, new ArrayList<>())).itemTypes().add(type.id())));
        }
        schema.traits().forEach(trait -> {
            if (trait.links() != null) trait.links().values().forEach(list -> list.forEach(p -> all.putIfAbsent(p.id(), new Declared(p, new ArrayList<>()))));
        });
        return all;
    }
}
