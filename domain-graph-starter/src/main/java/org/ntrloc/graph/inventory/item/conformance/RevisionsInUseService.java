/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.ntrloc.graph.configuration.schema.SchemaAppliedEvent;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisionStore;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisionStore.Latest;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.runtime.event.ClusterEventBroadcaster;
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
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The structural revisions in use per item type and link type: those some item or link is at, and the latest (new ones
 * land there). Worked out again after the commit of anything that can change it: a write moving an item or link to
 * another revision, a delete, a promotion, a schema change restructuring it. Each owner is worked out under its own
 * lock, so the last of two concurrent changes sees both, and its properties in use (PropertiesInUseService) along with
 * it. When either changes, consumers are told ({@code schemaChanged}) and re-request their schema.
 */
@Component
public class RevisionsInUseService {

    static final String SIGNAL = "schemaChanged";

    private final RevisionsInUseStore store;
    private final StructuralRevisionStore revisions;
    private final SchemaService schemaService;
    private final PropertiesInUseService properties;
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;
    private final ClusterEventBroadcaster broadcaster;

    /**
     * Creates the service.
     *
     * @param store the revisions in use, as last worked out
     * @param revisions structural revisions
     * @param schemaService reads the schema
     * @param properties works out the properties in use along with the revisions
     * @param transaction works each owner out in a transaction of its own
     * @param events publishes RevisionsInUseChanged
     * @param broadcaster tells admins
     */
    public RevisionsInUseService(RevisionsInUseStore store, StructuralRevisionStore revisions, SchemaService schemaService,
                                 PropertiesInUseService properties, TransactionTemplate transaction, ApplicationEventPublisher events,
                                 ClusterEventBroadcaster broadcaster) {
        this.store = store;
        this.revisions = revisions;
        this.schemaService = schemaService;
        this.properties = properties;
        this.transaction = transaction;
        this.events = events;
        this.broadcaster = broadcaster;
    }

    /**
     * The revisions in use for an item type or link type, as last worked out.
     *
     * @param ownerId the item type or link type
     * @return its revisions, ascending, or empty if they aren't worked out yet
     */
    public Optional<List<Integer>> of(UUID ownerId) {
        return store.get(ownerId);
    }

    /**
     * Something that can change the revisions in use for this item type or link type happened; worked out after it
     * commits.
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
                    TransactionSynchronizationManager.unbindResourceIfPossible(RevisionsInUseService.this);
                    if (status == STATUS_COMMITTED) refresh(owners);
                }
            });
            pending = owners;
        }
        pending.add(ownerId);
    }

    /** A schema change can change only what it restructured; the rest stays as it was. */
    @EventListener
    void onSchemaApplied(SchemaAppliedEvent applied) {
        refresh(applied.restructured());
    }

    @EventListener(ApplicationReadyEvent.class)
    void refreshAll() {
        AdminSchemaView schema = schemaService.getAdminSchema();
        refresh(Stream.concat(schema.items().stream().map(AdminItemDefinitionView::id), schema.links().stream().map(AdminLinkView::id)).toList());
    }

    private void refresh(Collection<UUID> owners) {
        Set<UUID> revisionsChanged = new LinkedHashSet<>();
        Set<UUID> propertiesChanged = new LinkedHashSet<>();
        for (UUID owner : owners) {
            transaction.executeWithoutResult(_ -> refresh(owner, revisionsChanged, propertiesChanged));
        }
        if (!propertiesChanged.isEmpty()) properties.changed(propertiesChanged);
        if (!revisionsChanged.isEmpty()) events.publishEvent(new RevisionsInUseChanged(revisionsChanged));
        if (!revisionsChanged.isEmpty() || !propertiesChanged.isEmpty()) broadcaster.publish(SIGNAL, UUID.randomUUID().toString());
    }

    private void refresh(UUID owner, Set<UUID> revisionsChanged, Set<UUID> propertiesChanged) {
        AdminSchemaView schema = schemaService.getAdminSchema();
        Optional<AdminItemDefinitionView> itemType = schema.getItem(owner);
        Optional<AdminLinkView> linkType = schema.getLink(owner);
        if (itemType.isEmpty() && linkType.isEmpty()) return;
        store.lock(owner);
        List<Latest> all = revisions.from(owner, 1);
        if (all.isEmpty()) return;
        TreeSet<Integer> inUse = new TreeSet<>(itemType.isPresent() ? store.itemRevisions(owner) : store.linkRevisions(owner));
        inUse.add(all.getLast().revision());
        if (store.put(owner, List.copyOf(inUse))) revisionsChanged.add(owner);
        List<Latest> revisionsInUse = all.stream().filter(r -> inUse.contains(r.revision())).toList();
        boolean changed = itemType.isPresent() ? properties.refresh(itemType.get(), revisionsInUse) : properties.refresh(linkType.orElseThrow(), revisionsInUse);
        if (changed) propertiesChanged.add(owner);
    }
}
