/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import org.ntrloc.graph.configuration.schema.history.RestoreMutationApplier;
import org.ntrloc.graph.configuration.schema.history.SchemaHistory;
import org.ntrloc.graph.configuration.schema.list.ControlledListMutationApplier;
import org.ntrloc.graph.configuration.schema.list.ControlledListMutationResult;
import org.ntrloc.graph.configuration.schema.list.ControlledListService;
import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisions;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions;
import org.ntrloc.graph.configuration.schema.state.StateMutationApplier;
import org.ntrloc.graph.configuration.schema.state.Transitions;
import org.ntrloc.graph.configuration.schema.view.SchemaAdminViewBuilder;
import org.springframework.context.event.EventListener;
import org.ntrloc.graph.runtime.event.DatabaseReplacedEvent;
import com.hazelcast.topic.ITopic;
import org.ntrloc.graph.runtime.cluster.ClusterService;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.schema.mutation.DefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.ReplaceControlledListMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateMachineView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateView;
import org.ntrloc.graph.runtime.event.ClusterEventBroadcaster;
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
import org.ntrloc.graph.configuration.schema.SchemaAppliedEvent;
import org.ntrloc.graph.configuration.schema.SchemaCacheRebuilt;
import org.ntrloc.graph.configuration.schema.SchemaApplyingEvent;
import org.springframework.context.ApplicationEventPublisher;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/** The schema: changing it, a batch of mutations at a time, and reading it from a cache rebuilt after every change. */
@Service
@DependsOnDatabaseInitialization
public class SchemaService {

    private static final Logger LOG = LoggerFactory.getLogger(SchemaService.class);

    /**
     * Tells every node the schema changed; the node that changed it has already rebuilt, and ignores its own message.
     */
    private static final String SCHEMA_CHANGED_TOPIC = "schemaChanged";

    private final ControlledListService controlledListService;
    private final SchemaAdminViewBuilder adminViewBuilder;
    private final ItemMutationApplier itemMutationApplier;
    private final TraitMutationApplier traitMutationApplier;
    private final PropertyMutationApplier propertyMutationApplier;
    private final LinkMutationApplier linkMutationApplier;
    private final BinaryLinkMutationApplier binaryLinkMutationApplier;
    private final StateMutationApplier stateMutationApplier;
    private final ControlledListMutationApplier controlledListMutationApplier;
    private final RestoreMutationApplier restoreMutationApplier;
    private final AccessService accessService;
    private final ClusterService clusterService;
    private final ITopic<String> schemaChangedTopic;
    /** Tells the admin UI (over /api/events) the schema changed. */
    private final ClusterEventBroadcaster clusterEventBroadcaster;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher events;
    private final SchemaHistory history;
    private final StructuralRevisions structuralRevisions;
    private final Transitions transitions;
    private final CardinalityRevisions cardinalityRevisions;

    /** Rebuilt on the thread making a change or on a cluster message's, and read from any. */
    private final AtomicReference<AdminSchemaView> cachedAdminSchema = new AtomicReference<>();

    /**
     * Creates the service.
     *
     * @param controlledListService checks controlled lists
     * @param adminViewBuilder builds the admin view
     * @param itemMutationApplier applies item type mutations
     * @param traitMutationApplier applies trait mutations
     * @param propertyMutationApplier applies property and group mutations
     * @param linkMutationApplier applies link mutations
     * @param binaryLinkMutationApplier applies binary link mutations
     * @param stateMutationApplier applies state machine mutations
     * @param controlledListMutationApplier applies controlled list mutations
     * @param restoreMutationApplier applies restores
     * @param accessService removes what goes with a removed element
     * @param clusterService tells other nodes to rebuild their caches
     * @param clusterEventBroadcaster tells the UIs
     * @param transactionTemplate runs each batch in one transaction
     * @param events publishes the batch's events
     * @param history records the batch's history
     * @param structuralRevisions keeps structural revisions up
     * @param transitions keeps open transitions up
     * @param cardinalityRevisions keeps cardinality revisions up
     */
    public SchemaService(ControlledListService controlledListService, SchemaAdminViewBuilder adminViewBuilder,
                          ItemMutationApplier itemMutationApplier, TraitMutationApplier traitMutationApplier,
                          PropertyMutationApplier propertyMutationApplier, LinkMutationApplier linkMutationApplier,
                          BinaryLinkMutationApplier binaryLinkMutationApplier,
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
        this.binaryLinkMutationApplier = binaryLinkMutationApplier;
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

    /**
     * Applies a batch of schema mutations, all or nothing: one transaction covers them, what listeners create along the
     * way, the changelog, structural revisions and open transitions, and a SchemaApplyingEvent listener may still
     * refuse it. Later mutations name what earlier ones created by refId. The cache is rebuilt, and other nodes told,
     * after commit. Returns each controlled list created, the only way to learn its id.
     *
     * @param mutations the mutations
     * @return the controlled lists created
     */
    public List<ControlledListMutationResult> applyMutations(List<DefinitionMutation> mutations) {
        Set<UUID> restructured = new HashSet<>();
        List<ControlledListMutationResult> results = transactionTemplate.execute(_ -> {
            restructured.clear();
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
            restructured.addAll(structuralRevisions.keepUp(schema, schemaRevision));
            transitions.keepUp(schema);
            cardinalityRevisions.keepUp(schema, schemaRevision);
            return applied;
        });
        refreshCache();
        events.publishEvent(new SchemaAppliedEvent(Set.copyOf(restructured)));
        return results;
    }

    /**
     * Public because BinaryDynamicPropertyRegistrar writes new dynamic field paths straight to the DB, outside
     * applyMutations.
     */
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
        if (binaryLinkMutationApplier.apply(mutation, refIdToEntityId)) return;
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

    /**
     * The schema, from the cache.
     *
     * @return the schema
     */
    public AdminSchemaView getAdminSchema() {
        return cachedAdminSchema.get();
    }

    /**
     * A state machine name is mutable, so callers translate it to the machine's stable id here and never store the
     * name.
     *
     * @param itemTypeId the item type
     * @param stateMachineName the state machine's name
     * @return its id
     */
    public UUID resolveStateMachineId(UUID itemTypeId, String stateMachineName) {
        return getAdminSchema().getItem(itemTypeId)
                .flatMap(item -> Optional.ofNullable(item.stateMachines()).orElse(List.of()).stream()
                        .filter(m -> m.name().equals(stateMachineName))
                        .map(AdminStateMachineView::id)
                        .findFirst())
                .orElseThrow(() -> new IllegalArgumentException("Unknown state machine: " + stateMachineName));
    }

    /**
     * A state's name is only unique within its own machine (schema_state's UNIQUE constraint is (state_machine_id,
     * name)), so resolution is scoped to a specific machine id, not global.
     *
     * @param stateMachineId the state machine
     * @param stateName the state's name
     * @return its id
     */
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

    /**
     * An item type and all its descendants: what a query by a supertype covers.
     *
     * @param rootItemTypeId the item type
     * @return the ids
     */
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

    /**
     * Every item type implementing the trait, itself or through a supertype.
     *
     * @param traitId the trait
     * @return the item types' ids
     */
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
