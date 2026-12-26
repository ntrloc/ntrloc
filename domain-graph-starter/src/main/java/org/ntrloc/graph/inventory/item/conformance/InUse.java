/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.configuration.schema.SchemaAppliedEvent;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisionStore;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisionStore.Latest;
import com.hazelcast.topic.ITopic;
import org.ntrloc.graph.runtime.cluster.ClusterService;
import org.ntrloc.graph.runtime.event.ClusterEventBroadcaster;
import org.ntrloc.graph.runtime.event.DatabaseReplacedEvent;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What's in use across the whole inventory, per item type and link type: the revisions items or links are at, with the
 * latest (new ones land there); each property's cardinalities in those revisions; the deprecated properties some item
 * or link still holds. Worked out again after the commit of anything that can change it: a write moving an item or link
 * to another revision, a delete, a promotion, a schema change. Each owner's row is worked out under its own lock, so
 * the last of two concurrent changes sees both. When a row changes, consumers are told ({@code schemaChanged})
 * and re-request their schema.
 */
@Component
public class InUse {

    static final String SIGNAL = "schemaChanged";
    /** Every node's own cache of what may be held as a list is dropped when any node changes what's in use. */
    private static final String CHANGED_TOPIC = "inUseChanged";

    private final InUseRegister register;
    private final StructuralRevisionStore revisions;
    private final SchemaService schemaService;
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;
    private final ClusterEventBroadcaster broadcaster;
    private final ITopic<String> changedTopic;
    private final AtomicReference<Set<UUID>> heldAsList = new AtomicReference<>();
    private final java.util.concurrent.atomic.AtomicLong heldAsListGeneration = new java.util.concurrent.atomic.AtomicLong();

    /**
     * Creates the service.
     *
     * @param register what's in use, as last worked out
     * @param revisions structural revisions
     * @param schemaService reads the schema
     * @param transaction works it out in a transaction of its own
     * @param events publishes InUseChanged
     * @param broadcaster tells admins
     * @param clusterService tells other nodes
     */
    public InUse(InUseRegister register, StructuralRevisionStore revisions, SchemaService schemaService, TransactionTemplate transaction,
                 ApplicationEventPublisher events, ClusterEventBroadcaster broadcaster, ClusterService clusterService) {
        this.register = register;
        this.revisions = revisions;
        this.schemaService = schemaService;
        this.transaction = transaction;
        this.events = events;
        this.broadcaster = broadcaster;
        this.changedTopic = clusterService.getTopic(CHANGED_TOPIC);
        changedTopic.addMessageListener(_ -> forget());
    }

    /**
     * What's in use for an item type or link type, as last worked out.
     *
     * @param ownerId the item type or link type
     * @return what's in use, or empty if it isn't worked out yet
     */
    public Optional<InUseRegister.InUse> of(UUID ownerId) {
        return register.get(ownerId);
    }

    /**
     * Whether some item or link may hold the property as a list: its latest has it as a list or set, or a revision in
     * use does. Queries over it then match a value held singly or in a list.
     *
     * @param propertyId the property
     * @param latest its cardinality in the latest revision
     * @return whether it may
     */
    public boolean mayHoldList(UUID propertyId, PropertyCardinality latest) {
        if (latest != PropertyCardinality.SINGLE) return true;
        Set<UUID> held = heldAsList.get();
        if (held == null) {
            long generation = heldAsListGeneration.get();
            held = register.heldAsList();
            if (heldAsListGeneration.get() == generation) heldAsList.compareAndSet(null, held);
        }
        return held.contains(propertyId);
    }

    /** A load started before this doesn't keep its answer (mayHoldList checks the generation). */
    @EventListener(DatabaseReplacedEvent.class)
    void forget() {
        heldAsListGeneration.incrementAndGet();
        heldAsList.set(null);
    }

    /**
     * What's in use for every item type and link type worked out so far, by its id.
     *
     * @return what's in use, by owner id
     */
    public Map<UUID, InUseRegister.InUse> all() {
        return register.all();
    }

    /**
     * Something that can change what's in use for this item type or link type happened; worked out after it commits.
     *
     * @param ownerId the item type or link type
     */
    public void touched(UUID ownerId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            refresh(List.of(ownerId));
            return;
        }
        @SuppressWarnings("unchecked")
        Set<UUID> pending = (Set<UUID>) TransactionSynchronizationManager.getResource(this);
        if (pending == null) {
            Set<UUID> owners = new LinkedHashSet<>();
            TransactionSynchronizationManager.bindResource(this, owners);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    TransactionSynchronizationManager.unbindResourceIfPossible(InUse.this);
                    if (status == STATUS_COMMITTED) refresh(owners);
                }
            });
            pending = owners;
        }
        pending.add(ownerId);
    }

    @EventListener({SchemaAppliedEvent.class, ApplicationReadyEvent.class})
    void refreshAll() {
        AdminSchemaView schema = schemaService.getAdminSchema();
        refresh(Stream.concat(schema.items().stream().map(AdminItemDefinitionView::id), schema.links().stream().map(AdminLinkView::id)).toList());
    }

    private void refresh(Collection<UUID> owners) {
        Set<UUID> changed = new LinkedHashSet<>();
        for (UUID owner : owners) {
            if (Boolean.TRUE.equals(transaction.execute(_ -> refresh(owner)))) changed.add(owner);
        }
        if (changed.isEmpty()) return;
        forget();
        changedTopic.publish(UUID.randomUUID().toString());
        events.publishEvent(new InUseChanged(changed));
        broadcaster.publish(SIGNAL, UUID.randomUUID().toString());
    }

    private boolean refresh(UUID owner) {
        AdminSchemaView schema = schemaService.getAdminSchema();
        Optional<AdminItemDefinitionView> itemType = schema.items().stream().filter(t -> t.id().equals(owner)).findFirst();
        Optional<AdminLinkView> linkType = schema.links().stream().filter(l -> l.id().equals(owner)).findFirst();
        if (itemType.isEmpty() && linkType.isEmpty()) return false;
        register.lock(owner);
        List<Latest> all = revisions.from(owner, 1);
        if (all.isEmpty()) return false;
        Map<UUID, AdminPropertyDefinitionView> properties = itemType.map(AdminSchemaView::properties)
                .orElseGet(() -> AdminSchemaView.properties(linkType.orElseThrow()));
        TreeSet<Integer> inUse = new TreeSet<>(itemType.isPresent() ? register.itemRevisions(owner) : register.linkRevisions(owner));
        inUse.add(all.getLast().revision());
        Map<UUID, Set<PropertyCardinality>> cardinalities = new TreeMap<>();
        all.stream().filter(r -> inUse.contains(r.revision())).flatMap(r -> r.definitions().properties().stream())
                .filter(p -> properties.containsKey(p.id()))
                .forEach(p -> cardinalities.computeIfAbsent(p.id(), _ -> new TreeSet<>()).add(p.cardinality()));
        Set<UUID> held = properties.values().stream().filter(p -> p.usage() == PropertyUsage.DEPRECATED)
                .filter(p -> itemType.isPresent() ? register.anyItemHolding(owner, p.id())
                        : register.anyLinkHolding(owner, p.id()))
                .map(AdminPropertyDefinitionView::id).collect(Collectors.toCollection(TreeSet::new));
        return register.put(owner, new InUseRegister.InUse(List.copyOf(inUse), cardinalities, held));
    }
}
