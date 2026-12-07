package org.ntrloc.graph.db.partition.schema;

import org.springframework.context.event.EventListener;
import org.ntrloc.graph.events.DatabaseReplacedEvent;
import com.hazelcast.topic.ITopic;
import org.ntrloc.graph.cluster.ClusterService;
import org.ntrloc.graph.db.partition.authorization.AccessService;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.ReplaceControlledListMutation;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyGroupView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminStateMachineView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminStateView;
import org.ntrloc.graph.events.ClusterEventBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.ntrloc.graph.db.partition.schema.event.SchemaAppliedEvent;
import org.ntrloc.graph.db.partition.schema.event.SchemaCacheRebuilt;
import org.ntrloc.graph.db.partition.schema.event.SchemaApplyingEvent;
import org.springframework.context.ApplicationEventPublisher;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

@Service
@DependsOnDatabaseInitialization
public class SchemaService {

    private static final Logger LOG = LoggerFactory.getLogger(SchemaService.class);

    // Cluster-wide "the schema changed, refresh your own copy" signal -- an ITopic, not the
    // IMap.put()-as-a-side-channel trick the old domain-graph-starter SchemaManagerImpl used
    // (its own comment flagged that as a hack). Every node's own SchemaService, including the one
    // that made the change, subscribes; the publishing node's rebuild already happened locally
    // (see applyMutations), so its own message is filtered out by publishing-member comparison
    // rather than skipped some other way.
    //
    // SchemaChangeBroadcaster independently listens on this same topic (same name, obtained the
    // same way) to relay every message to the admin UI over SSE -- deliberately without this
    // class's self-publishing-member filter, since a local admin's own edit should still refresh
    // their own other browser tabs, not just other cluster nodes.
    private static final String SCHEMA_CHANGED_TOPIC = "schemaChanged";

    private final ControlledListService controlledListService;
    private final SchemaAdminViewBuilder adminViewBuilder;
    private final ItemMutationApplier itemMutationApplier;
    private final TraitMutationApplier traitMutationApplier;
    private final PropertyMutationApplier propertyMutationApplier;
    private final LinkMutationApplier linkMutationApplier;
    private final StateMutationApplier stateMutationApplier;
    private final ControlledListMutationApplier controlledListMutationApplier;
    private final RestoreMutationApplier restoreMutationApplier;
    private final AccessService accessService;
    private final ClusterService clusterService;
    private final ITopic<String> schemaChangedTopic;
    // New, parallel signal -- see ClusterEventBroadcaster's own comment. Published alongside
    // schemaChangedTopic above, not instead of it, while the new SSE relay is proven out.
    private final ClusterEventBroadcaster clusterEventBroadcaster;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher events;
    private final SchemaHistory history;
    private final StructuralRevisions structuralRevisions;
    private final Transitions transitions;
    private final CardinalityRevisions cardinalityRevisions;

    // AtomicReference, not a plain volatile field: rebuildCache() can now run on the Hazelcast
    // message-listener thread (a remote node's change arriving) as well as on whatever thread
    // called applyMutations() -- readers of getAdminSchema() need to see a completed
    // rebuild from either thread promptly, not just eventually. AdminSchemaView is
    // itself an immutable record, so this is safe publication of the reference either way.
    private final AtomicReference<AdminSchemaView> cachedAdminSchema = new AtomicReference<>();

    public SchemaService(ControlledListService controlledListService, SchemaAdminViewBuilder adminViewBuilder,
                          ItemMutationApplier itemMutationApplier, TraitMutationApplier traitMutationApplier,
                          PropertyMutationApplier propertyMutationApplier, LinkMutationApplier linkMutationApplier,
                          StateMutationApplier stateMutationApplier, ControlledListMutationApplier controlledListMutationApplier,
                          RestoreMutationApplier restoreMutationApplier,
                          AccessService accessService, ClusterService clusterService,
                          ClusterEventBroadcaster clusterEventBroadcaster, TransactionTemplate transactionTemplate,
                          ApplicationEventPublisher events, SchemaHistory history, StructuralRevisions structuralRevisions,
                          Transitions transitions, CardinalityRevisions cardinalityRevisions) {
        this.controlledListService = controlledListService;
        this.adminViewBuilder = adminViewBuilder;
        this.itemMutationApplier = itemMutationApplier;
        this.traitMutationApplier = traitMutationApplier;
        this.propertyMutationApplier = propertyMutationApplier;
        this.linkMutationApplier = linkMutationApplier;
        this.stateMutationApplier = stateMutationApplier;
        this.controlledListMutationApplier = controlledListMutationApplier;
        this.restoreMutationApplier = restoreMutationApplier;
        this.accessService = accessService;
        this.clusterService = clusterService;
        this.clusterEventBroadcaster = clusterEventBroadcaster;
        this.transactionTemplate = transactionTemplate;
        this.events = events;
        this.history = history;
        this.structuralRevisions = structuralRevisions;
        this.transitions = transitions;
        this.cardinalityRevisions = cardinalityRevisions;
        rebuildCache();

        this.schemaChangedTopic = clusterService.getTopic(SCHEMA_CHANGED_TOPIC);
        schemaChangedTopic.addMessageListener(message -> {
            if (!message.getPublishingMember().equals(clusterService.getLocalMember())) {
                rebuildCache();
                accessService.schemaChanged();
            }
        });
    }

    @EventListener(DatabaseReplacedEvent.class)
    void onDatabaseReplaced() {
        rebuildCache();
    }

    private void rebuildCache() {
        cachedAdminSchema.set(adminViewBuilder.buildAdminSchema());
        events.publishEvent(new SchemaCacheRebuilt());
    }

    // Returns one ControlledListMutationResult per controlled list the batch created: the caller's
    // only way to learn a new list's id. Later mutations in the batch refer to a list, item type or
    // trait created earlier in it by its refId.
    //
    // The batch is all-or-nothing: one transaction covers every mutation, including the register
    // tables, grants and pipelines the SchemaChangeEvent listeners create along the way, and a
    // SchemaApplyingEvent listener (roles, pipelines, guards or display labels that would no longer be valid) may
    // still refuse it. What it changed goes into the live changelog in the same transaction (SchemaHistory), item
    // types' and traits' structural revisions keep up with it (StructuralRevisions), and so do open transitions
    // (Transitions). The cache is
    // rebuilt (and other nodes told) only after that transaction commits.
    public List<ControlledListMutationResult> applyMutations(List<DefinitionMutation> mutations) {
        List<ControlledListMutationResult> results = transactionTemplate.execute(_ -> {
            var before = history.before();
            Map<String, UUID> refIdToListId = new HashMap<>();
            Map<String, UUID> refIdToEntityId = new HashMap<>();
            List<ControlledListMutationResult> applied = new ArrayList<>();
            for (DefinitionMutation mutation : mutations) {
                applyMutation(mutation, refIdToListId, refIdToEntityId, applied);
            }
            AdminSchemaView schema = adminViewBuilder.buildAdminSchema();
            SchemaApplyingEvent applying = new SchemaApplyingEvent(cachedAdminSchema.get(), schema);
            events.publishEvent(applying);
            if (!applying.refusals().isEmpty()) throw new IllegalArgumentException(String.join(" ", applying.refusals()));
            long schemaRevision = history.recordSince(before);
            structuralRevisions.keepUp(schema, schemaRevision);
            transitions.keepUp(schema);
            cardinalityRevisions.keepUp(schema, schemaRevision);
            return applied;
        });
        refreshCache();
        events.publishEvent(new SchemaAppliedEvent());
        return results;
    }

    // Public because BinaryDynamicPropertyRegistrar writes new dynamic field paths straight to the
    // DB, outside applyMutations.
    public void refreshCache() {
        rebuildCache();
        accessService.schemaChanged();
        LOG.info("Schema changed: cache rebuilt ({} item types), publishing schemaChanged", cachedAdminSchema.get().items().size());
        schemaChangedTopic.publish(UUID.randomUUID().toString());
        clusterEventBroadcaster.publish(SCHEMA_CHANGED_TOPIC, UUID.randomUUID().toString());
    }

    // Dispatches to one applier per mutation family (item, trait, property, link, state machine)
    // -- see those classes' own history for why this isn't one flat if-instanceof chain over all
    // ~25 DefinitionMutation subtypes (that alone drove this class's dependency count sky-high).
    private void applyMutation(DefinitionMutation mutation, Map<String, UUID> refIdToListId, Map<String, UUID> refIdToEntityId,
                               List<ControlledListMutationResult> results) {
        if (itemMutationApplier.apply(mutation, refIdToEntityId)) return;
        if (traitMutationApplier.apply(mutation, refIdToEntityId)) return;
        if (propertyMutationApplier.apply(mutation)) return;
        if (linkMutationApplier.apply(mutation, refIdToEntityId)) return;
        if (stateMutationApplier.apply(mutation, refIdToEntityId)) return;
        if (controlledListMutationApplier.apply(mutation, refIdToListId, results)) return;
        if (restoreMutationApplier.apply(mutation)) return;
        if (mutation instanceof ReplaceControlledListMutation m) {
            var list = controlledListService.getListForProperty(m.propertyId())
                    .orElseThrow(() -> new IllegalArgumentException("No controlled list for property: " + m.propertyId()));
            controlledListService.replaceValues(list.id(), list.valueType(), m.values());
            return;
        }
        throw new IllegalArgumentException("Unsupported mutation: " + mutation.getClass().getSimpleName());
    }

    public AdminSchemaView getAdminSchema() {
        return cachedAdminSchema.get();
    }

    // A state machine name is mutable, so callers translate it to the machine's stable id here and
    // never store the name.
    public UUID resolveStateMachineId(UUID itemTypeId, String stateMachineName) {
        return getAdminSchema().items().stream()
                .filter(item -> item.id().equals(itemTypeId))
                .findFirst()
                .flatMap(item -> Optional.ofNullable(item.stateMachines()).orElse(List.of()).stream()
                        .filter(m -> m.name().equals(stateMachineName))
                        .map(AdminStateMachineView::id)
                        .findFirst())
                .orElseThrow(() -> new IllegalArgumentException("Unknown state machine: " + stateMachineName));
    }

    // A state's name is only unique within its own machine (schema_state's UNIQUE constraint is
    // (state_machine_id, name)), so resolution is scoped to a specific machine id, not global.
    public UUID resolveStateId(UUID stateMachineId, String stateName) {
        return getAdminSchema().items().stream()
                .flatMap(item -> Optional.ofNullable(item.stateMachines()).orElse(List.of()).stream())
                .filter(m -> m.id().equals(stateMachineId))
                .findFirst()
                .flatMap(m -> m.states().stream()
                        .filter(s -> s.name().equals(stateName))
                        .map(AdminStateView::id)
                        .findFirst())
                .orElseThrow(() -> new IllegalArgumentException("Unknown state: " + stateName));
    }

    /** This item type's own BINARY-typed properties, at any group depth. The register keeps them out of the properties JSONB. */
    public Set<UUID> binaryPropertyIdsForItemType(UUID itemTypeId) {
        return getAdminSchema().items().stream()
                .filter(item -> item.id().equals(itemTypeId))
                .findFirst()
                .map(item -> binaryPropertyIds(item.properties(), item.groups()))
                .orElse(Set.of());
    }

    private static Set<UUID> binaryPropertyIds(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
        Set<UUID> result = new HashSet<>();
        for (AdminPropertyDefinitionView p : properties) {
            if (p.type() == PropertyType.BINARY) result.add(p.id());
        }
        for (AdminPropertyGroupView g : groups) {
            result.addAll(binaryPropertyIds(g.properties(), g.groups()));
        }
        return result;
    }

    // Root plus every transitive descendant -- the "polymorphic by default" resolution a
    // supertype-rooted cross-type query needs. Cycles can't exist (SchemaMutationValidation.
    // requireNoSupertypeCycle guards every supertype assignment), but result.add()'s
    // already-present check is a cheap defensive guard against ever infinite-looping if that
    // guard were somehow bypassed, rather than trusting it silently.
    public Set<UUID> resolveSupertypeInclusiveItemTypeIds(UUID rootItemTypeId) {
        var items = getAdminSchema().items();
        Map<UUID, List<UUID>> childrenByParent = items.stream()
                .filter(item -> item.supertypeId() != null)
                .collect(Collectors.groupingBy(AdminItemDefinitionView::supertypeId,
                        Collectors.mapping(AdminItemDefinitionView::id, Collectors.toList())));

        Set<UUID> result = new HashSet<>();
        Deque<UUID> queue = new ArrayDeque<>(List.of(rootItemTypeId));
        while (!queue.isEmpty()) {
            UUID current = queue.poll();
            if (!result.add(current)) continue;
            queue.addAll(childrenByParent.getOrDefault(current, List.of()));
        }
        return result;
    }

    // Every item type that implements the given trait, directly or via any ancestor in its
    // supertype chain. AdminItemDefinitionView.traits() only reflects an item's own direct
    // assignments (it isn't walked up the chain the way properties/links/state machines are), so
    // a naive itemTraits.contains(traitId) check would miss a subtype whose supertype implements
    // the trait -- this walks the chain explicitly instead.
    public Set<UUID> resolveTraitImplementerItemTypeIds(UUID traitId) {
        var items = getAdminSchema().items();
        Map<UUID, AdminItemDefinitionView> itemById = items.stream()
                .collect(Collectors.toMap(AdminItemDefinitionView::id, item -> item));

        Set<UUID> result = new HashSet<>();
        for (var item : items) {
            if (implementsTraitInChain(item, traitId, itemById)) {
                result.add(item.id());
            }
        }
        return result;
    }

    private boolean implementsTraitInChain(AdminItemDefinitionView item, UUID traitId, Map<UUID, AdminItemDefinitionView> itemById) {
        var current = item;
        while (current != null) {
            if (current.traits().stream().anyMatch(t -> t.id().equals(traitId))) return true;
            current = current.supertypeId() == null ? null : itemById.get(current.supertypeId());
        }
        return false;
    }
}
