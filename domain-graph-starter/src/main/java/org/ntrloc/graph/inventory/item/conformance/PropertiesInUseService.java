/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import com.hazelcast.topic.ITopic;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisionStore.Latest;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.inventory.item.conformance.PropertiesInUseStore.PropertiesInUseRecord;
import org.ntrloc.graph.runtime.cluster.ClusterService;
import org.ntrloc.graph.runtime.event.DatabaseReplacedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * The properties in use per item type and link type: each property's cardinalities in the revisions in use, and the
 * deprecated properties some item or link still holds. Worked out along with the revisions in use
 * (RevisionsInUseService), in the same transaction and under the same lock.
 */
@Component
public class PropertiesInUseService {

    /** Every node's own cache of what may be held as a list is dropped when any node changes the properties in use. */
    private static final String CHANGED_TOPIC = "propertiesInUseChanged";

    private final PropertiesInUseStore store;
    private final ApplicationEventPublisher events;
    private final ITopic<String> changedTopic;
    private final AtomicReference<Set<UUID>> heldAsList = new AtomicReference<>();
    private final AtomicLong heldAsListGeneration = new AtomicLong();

    /**
     * Creates the service.
     *
     * @param store the properties in use, as last worked out
     * @param events publishes PropertiesInUseChanged
     * @param clusterService tells other nodes
     */
    public PropertiesInUseService(PropertiesInUseStore store, ApplicationEventPublisher events, ClusterService clusterService) {
        this.store = store;
        this.events = events;
        this.changedTopic = clusterService.getTopic(CHANGED_TOPIC);
        changedTopic.addMessageListener(_ -> forget());
    }

    /**
     * The properties in use for an item type or link type, as last worked out.
     *
     * @param ownerId the item type or link type
     * @return its properties in use, or empty if they aren't worked out yet
     */
    public Optional<PropertiesInUseRecord> of(UUID ownerId) {
        return store.get(ownerId);
    }

    /**
     * The properties in use for every item type and link type worked out so far, by its id.
     *
     * @return the properties in use, by owner id
     */
    public Map<UUID, PropertiesInUseRecord> all() {
        return store.all();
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
            held = store.heldAsList();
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

    /** Works out an item type's properties in use; true when they changed. Called under the owner's lock. */
    boolean refresh(AdminItemDefinitionView itemType, List<Latest> revisionsInUse) {
        return refresh(itemType.id(), AdminSchemaView.properties(itemType), revisionsInUse, p -> store.anyItemHolding(itemType.id(), p));
    }

    /** Works out a link type's properties in use; true when they changed. Called under the owner's lock. */
    boolean refresh(AdminLinkView linkType, List<Latest> revisionsInUse) {
        return refresh(linkType.id(), AdminSchemaView.properties(linkType), revisionsInUse, p -> store.anyLinkHolding(linkType.id(), p));
    }

    private boolean refresh(UUID owner, Map<UUID, AdminPropertyDefinitionView> properties, List<Latest> revisionsInUse, Predicate<UUID> held) {
        Map<UUID, Set<PropertyCardinality>> cardinalities = new TreeMap<>();
        revisionsInUse.stream().flatMap(r -> r.definitions().properties().stream())
                .filter(p -> properties.containsKey(p.id()))
                .forEach(p -> cardinalities.computeIfAbsent(p.id(), _ -> new TreeSet<>()).add(p.cardinality()));
        Set<UUID> deprecatedHeld = properties.values().stream().filter(p -> p.usage() == PropertyUsage.DEPRECATED)
                .map(AdminPropertyDefinitionView::id).filter(held).collect(Collectors.toCollection(TreeSet::new));
        return store.put(owner, new PropertiesInUseRecord(cardinalities, deprecatedHeld));
    }

    /** These owners' properties in use changed: every node drops what it had, and listeners are told. */
    void changed(Set<UUID> owners) {
        forget();
        changedTopic.publish(UUID.randomUUID().toString());
        events.publishEvent(new PropertiesInUseChanged(owners));
    }
}
