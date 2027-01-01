/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import org.ntrloc.graph.configuration.schema.list.ControlledListService;
import org.ntrloc.graph.configuration.schema.type.PropertyValues;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.ntrloc.graph.configuration.schema.revision.StructuralDefinitions.Kind;
import org.ntrloc.graph.configuration.schema.revision.StructuralDefinitions.Problem;
import org.ntrloc.graph.configuration.schema.revision.StructuralDefinitions.Property;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyGroupView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisionStore.Latest;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisionStore.Owner;
import org.ntrloc.graph.configuration.schema.SchemaCacheRebuilt;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Item types' and traits' structural revisions. After each batch of schema changes, each one's property definitions
 * (inherited ones included, so a trait's or supertype's change reaches every type that has its properties) are compared
 * with its latest revision: a change that could leave items not conforming makes the next revision; any other change
 * updates the latest revision's copy in place. A new item type or trait starts at revision 1. Each new revision is
 * noted in the live changelog ({@code structure:<id>}).
 */
@Component
public class StructuralRevisions {

    private static final String STRUCTURE_KEY_PREFIX = "structure:";

    private final StructuralRevisionStore store;
    private final ControlledListService controlledLists;
    private final ChangeLog changeLog;
    private final SchemaRevisionStore schemaRevisions;
    private final ApplicationEventPublisher events;
    private final Map<UUID, List<Latest>> cache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicLong cacheGeneration = new java.util.concurrent.atomic.AtomicLong();

    /**
     * Creates the revisions.
     *
     * @param store stores them
     * @param controlledLists reads controlled lists' values
     * @param changeLog notes each new revision
     * @param schemaRevisions the schema revisions
     * @param events publishes the revisions made
     */
    public StructuralRevisions(StructuralRevisionStore store, ControlledListService controlledLists, ChangeLog changeLog,
                               SchemaRevisionStore schemaRevisions, ApplicationEventPublisher events) {
        this.store = store;
        this.controlledLists = controlledLists;
        this.changeLog = changeLog;
        this.schemaRevisions = schemaRevisions;
        this.events = events;
    }

    /**
     * The schema revision now: what a conclusion about an item's conformance is judged against.
     *
     * @return the revision
     */
    public long currentSchemaRevision() {
        return schemaRevisions.current();
    }

    /**
     * The latest revision of an item type or trait; empty when it has none.
     *
     * @param ownerId the item type or trait
     * @return the revision, or empty
     */
    public Optional<Latest> latest(UUID ownerId) {
        return store.latest(ownerId);
    }

    /**
     * Where a write leaves an item now at revision {@code from} whose values would be {@code values} (by property id, unset ones
     * null or absent): the latest revision those values fully conform to, from {@code from} on; refused, with
     * every problem against its own revision, when they don't conform even to that. A problem for a property its own
     * revision doesn't have says what the item lacks for the first revision that has it.
     *
     * @param itemTypeId the item type
     * @param from the item's revision now
     * @param values its values after the write
     * @return the judgement
     */
    public Judgement judge(UUID itemTypeId, int from, Map<UUID, Object> values) {
        return judgeFor(itemTypeId).judge(from, values);
    }

    /**
     * As judge, for a write taking an item or link ({@code element}, of type {@code ownerId}) at {@code from} from {@code before} to {@code after},
     * also refused when its own revision forbids it: clearing a required-on-create value, changing a deprecated one
     * .
     *
     * @param ownerId the item type or link type
     * @param element whether it's an item or a link
     * @param from its revision now
     * @param before its values before the write
     * @param after its values after it
     * @return the judgement
     */
    public Judgement judgeWrite(UUID ownerId, Element element, int from, Map<UUID, Object> before, Map<UUID, Object> after) {
        List<Latest> revisions = store.from(ownerId, from);
        Judgement judgement = judge(revisions, element, from, after);
        if (revisions.isEmpty()) return judgement;
        List<Problem> forbidden = revisions.getFirst().definitions().writeProblems(before, after, names(revisions.getLast()));
        if (forbidden.isEmpty()) return judgement;
        List<Problem> problems = new ArrayList<>(forbidden);
        problems.addAll(judgement.problems());
        return new Judgement(from, from, problems);
    }

    /**
     * What keeps an item of this type with these values from meeting its latest revision; empty when it does.
     *
     * @param itemTypeId the item type
     * @param values the item's values
     * @return the problems
     */
    public List<Problem> gapsToLatest(UUID itemTypeId, Map<UUID, Object> values) {
        return store.latest(itemTypeId).map(latest -> latest.definitions().problems(values, names(latest))).orElse(List.of());
    }

    /**
     * An item type's, trait's or link type's revisions from {@code revision} on, oldest first, as reads see them: cached until
     * the schema cache is next rebuilt (revisions change only with the schema).
     *
     * @param ownerId the item type, trait or link type
     * @param revision the first revision
     * @return the revisions
     */
    public List<Latest> from(UUID ownerId, int revision) {
        return cached(ownerId).stream().filter(r -> r.revision() >= revision).toList();
    }

    private List<Latest> cached(UUID ownerId) {
        List<Latest> all = cache.get(ownerId);
        if (all != null) return all;
        long generation = cacheGeneration.get();
        all = store.from(ownerId, 1);
        if (cacheGeneration.get() == generation) cache.putIfAbsent(ownerId, all);
        return all;
    }

    /** A load started before this doesn't keep its answer (cached checks the generation). */
    @EventListener(SchemaCacheRebuilt.class)
    void forget() {
        cacheGeneration.incrementAndGet();
        cache.clear();
    }

    /**
     * The type's properties as its latest revision defines them, by id.
     *
     * @param ownerId the item type
     * @return the properties
     */
    public Map<UUID, Property> latestProperties(UUID ownerId) {
        Map<UUID, Property> properties = new HashMap<>();
        store.latest(ownerId).ifPresent(latest -> latest.definitions().properties().forEach(p -> properties.put(p.id(), p)));
        return properties;
    }

    private static Map<UUID, String> names(Latest latest) {
        Map<UUID, String> names = new HashMap<>();
        latest.definitions().properties().forEach(p -> names.put(p.id(), p.name()));
        return names;
    }

    /**
     * Judges many items of one type against its revisions, read once.
     *
     * @param itemTypeId the item type
     * @return the judge
     */
    public Judge judgeFor(UUID itemTypeId) {
        List<Latest> all = store.from(itemTypeId, 1);
        return (from, values) -> judge(all.stream().filter(r -> r.revision() >= from).toList(), Element.ITEM, from, values);
    }

    /** What is being judged, as messages name it. */
    public enum Element {
        /** An item. */
        ITEM("item"),

        /** A link. */
        LINK("link");

        private final String noun;

        Element(String noun) {
            this.noun = noun;
        }
    }

    /** Judges items of one type. */
    @FunctionalInterface
    public interface Judge {
        /**
         * Where a write leaves an item.
         *
         * @param from the item's revision now
         * @param values its values after the write
         * @return the judgement
         */
        Judgement judge(int from, Map<UUID, Object> values);
    }

    private static Judgement judge(List<Latest> revisions, Element element, int from, Map<UUID, Object> values) {
        if (revisions.isEmpty()) return new Judgement(from, from, List.of());
        Map<UUID, String> currentNames = new HashMap<>();
        revisions.getLast().definitions().properties().forEach(p -> currentNames.put(p.id(), p.name()));
        for (Latest revision : revisions.reversed()) {
            if (revision.definitions().problems(values, currentNames).isEmpty()) return new Judgement(from, revision.revision(), List.of());
        }
        List<Problem> own = revisions.getFirst().definitions().problems(values, currentNames);
        return new Judgement(from, from, own.stream().map(p -> p.kind() == Kind.NOT_IN_REVISION
                ? p.withMessage(withGap(p, element, revisions, values, currentNames)) : p).toList());
    }

    private static String withGap(Problem problem, Element element, List<Latest> revisions, Map<UUID, Object> values, Map<UUID, String> currentNames) {
        return revisions.stream()
                .filter(r -> r.definitions().properties().stream().anyMatch(p -> p.id().equals(problem.propertyId())))
                .findFirst()
                .map(r -> problem.message().replace("isn't part of this revision", "isn't part of this " + element.noun + "'s revision " + revisions.getFirst().revision())
                        + "; it can be set once the " + element.noun + " meets revision " + r.revision() + ", which needs: "
                        + String.join("; ", r.definitions().problems(values, currentNames).stream().map(Problem::message).toList()))
                .orElse(problem.message());
    }

    /**
     * from: the item's revision before the write; revision: after it. Refused when there are problems.
     *
     * @param from the item's revision before the write
     * @param revision its revision after it
     * @param problems why it's refused; empty if it isn't
     */
    public record Judgement(int from, int revision, List<Problem> problems) {
        /**
         * Whether the write is refused.
         *
         * @return whether it is
         */
        public boolean refused() {
            return !problems.isEmpty();
        }
    }

    /**
     * Brings every item type's, trait's and link type's revisions up to the schema as it now is, as part of {@code schemaRevision}.
     *
     * @param schema the schema as it now is
     * @param schemaRevision the schema revision
     * @return the item types, traits and link types whose structural definitions changed (new ones among them)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Set<UUID> keepUp(AdminSchemaView schema, long schemaRevision) {
        Map<UUID, Latest> latest = store.latest();
        Map<UUID, List<String>> listValues = new HashMap<>();
        Set<UUID> restructured = new LinkedHashSet<>();
        List<UUID> revisedTypes = new ArrayList<>();
        schema.items().forEach(t -> {
            Kept kept = keepUp(Owner.ITEM_TYPE, t.id(), definitions(t.properties(), t.groups(), listValues), latest.get(t.id()), schemaRevision);
            if (kept != Kept.UNCHANGED) restructured.add(t.id());
            if (kept == Kept.REVISED) revisedTypes.add(t.id());
        });
        schema.traits().forEach(t -> {
            Kept kept = keepUp(Owner.TRAIT, t.id(), definitions(t.properties(), t.groups(), listValues), latest.get(t.id()), schemaRevision);
            if (kept != Kept.UNCHANGED) restructured.add(t.id());
        });
        List<UUID> revisedLinkTypes = new ArrayList<>();
        schema.links().forEach(l -> {
            Kept kept = keepUp(Owner.LINK_TYPE, l.id(), definitions(l.properties(), l.groups(), listValues), latest.get(l.id()), schemaRevision);
            if (kept != Kept.UNCHANGED) restructured.add(l.id());
            if (kept == Kept.REVISED) revisedLinkTypes.add(l.id());
        });
        if (!revisedTypes.isEmpty()) events.publishEvent(new StructuralRevisionsMade(revisedTypes));
        if (!revisedLinkTypes.isEmpty()) events.publishEvent(new LinkRevisionsMade(revisedLinkTypes));
        return restructured;
    }

    /** What keeping an owner up did: nothing, its first revision, a new (tighter) revision, or its latest updated in place. */
    private enum Kept { UNCHANGED, FIRST, REVISED, UPDATED }

    private Kept keepUp(Owner owner, UUID ownerId, StructuralDefinitions now, Latest latest, long schemaRevision) {
        if (latest == null) {
            store.insert(owner, ownerId, 1, schemaRevision, now);
            note(ownerId, 1, schemaRevision);
            return Kept.FIRST;
        } else if (now.tightens(latest.definitions())) {
            store.insert(owner, ownerId, latest.revision() + 1, schemaRevision, now);
            note(ownerId, latest.revision() + 1, schemaRevision);
            return Kept.REVISED;
        } else if (!now.equals(latest.definitions())) {
            store.update(ownerId, latest.revision(), schemaRevision, now);
            return Kept.UPDATED;
        }
        return Kept.UNCHANGED;
    }

    private void note(UUID ownerId, int revision, long schemaRevision) {
        changeLog.appendSchemaChange(schemaRevision, "structure.revised", STRUCTURE_KEY_PREFIX + ownerId, List.of(ownerId),
                revision == 1 ? null : Map.of("revision", revision - 1), Map.of("revision", revision));
    }

    private StructuralDefinitions definitions(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups,
                                              Map<UUID, List<String>> listValues) {
        List<Property> all = new ArrayList<>();
        collect(properties, groups, listValues, all);
        all.sort((a, b) -> a.id().compareTo(b.id()));
        return new StructuralDefinitions(all);
    }

    private void collect(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups, Map<UUID, List<String>> listValues,
                         List<Property> into) {
        for (AdminPropertyDefinitionView p : properties) {
            List<String> allowed = p.controlledListId() == null ? null
                    : listValues.computeIfAbsent(p.controlledListId(), id -> controlledLists.getValues(id, p.type()).stream()
                            .map(v -> PropertyValues.comparable(p.type(), v.value())).sorted().toList());
            into.add(new Property(p.id(), p.name(), p.type(), p.cardinality(), p.usage(), p.controlledListId(), allowed));
        }
        for (AdminPropertyGroupView g : groups) collect(g.properties(), g.groups(), listValues, into);
    }
}
