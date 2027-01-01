/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.PayloadApplicationEvent;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What's in use across the inventory: the revisions items are at and the latest (RevisionsInUseService); each property's
 * cardinalities in them, the deprecated properties still held (PropertiesInUseService); when either changes, consumers
 * are signalled.
 */
class InUseIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private RevisionsInUseService revisionsInUse;

    @Autowired
    private PropertiesInUseService propertiesInUse;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private UserStore userStore;

    @Autowired
    private ConfigurableApplicationContext context;

    private final List<RevisionsInUseChanged> revisionSignals = new CopyOnWriteArrayList<>();
    private final List<PropertiesInUseChanged> propertySignals = new CopyOnWriteArrayList<>();

    private final ApplicationListener<PayloadApplicationEvent<RevisionsInUseChanged>> revisionListener = event -> revisionSignals.add(event.getPayload());
    private final ApplicationListener<PayloadApplicationEvent<PropertiesInUseChanged>> propertyListener = event -> propertySignals.add(event.getPayload());

    @BeforeEach
    void listen() {
        context.addApplicationListener(revisionListener);
        context.addApplicationListener(propertyListener);
    }

    @AfterEach
    void stopListening() {
        context.removeApplicationListener(revisionListener);
        context.removeApplicationListener(propertyListener);
    }

    // Genre went from a list (revision 1) to a single value (revision 2); while an item is still at 1, it's
    // in use as both. That item moving up retires revision 1, and the list with it.
    @Test
    void theLastItemMovingUp_retiresItsRevision_andSignals() {
        AdminItemDefinitionView type = createType(PropertyCardinality.SET, PropertyUsage.OPTIONAL);
        UUID genre = genre(type);
        UUID item = create(type.name(), Map.of("genre", List.of("drama", "comedy")));
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(genre, "genre", "d", PropertyCardinality.SINGLE,
                PropertyUsage.OPTIONAL, false)));

        assertThat(revisionsInUse(type)).containsExactly(1, 2);
        assertThat(propertiesInUse(type).cardinalities().get(genre)).containsExactlyInAnyOrder(PropertyCardinality.SINGLE, PropertyCardinality.SET);
        assertThat(revisionSignalsFor(type)).isNotEmpty();
        clearSignals();

        create(type.name(), Map.of("genre", "thriller"));
        assertThat(revisionSignalsFor(type)).isEmpty();
        assertThat(propertySignalsFor(type)).isEmpty();

        processor.process(new MutationRequest(List.of(new ItemUpdateMutation(item, Map.of("genre", "drama"))), List.of()), admin());

        assertThat(revisionsInUse(type)).containsExactly(2);
        assertThat(propertiesInUse(type).cardinalities().get(genre)).containsExactly(PropertyCardinality.SINGLE);
        assertThat(revisionSignalsFor(type)).hasSize(1);
        assertThat(propertySignalsFor(type)).hasSize(1);
    }

    @Test
    void theLastItemHoldingADeprecatedProperty_beingDeleted_retiresIt_andSignals() {
        AdminItemDefinitionView type = createType(PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL);
        UUID genre = genre(type);
        UUID holder = create(type.name(), Map.of("genre", "drama"));
        create(type.name(), Map.of());
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(genre, "genre", "d", PropertyCardinality.SINGLE,
                PropertyUsage.DEPRECATED, false)));
        assertThat(propertiesInUse(type).deprecatedHeld()).containsExactly(genre);
        clearSignals();

        processor.process(new MutationRequest(List.of(new ItemDeleteMutation(holder)), List.of()), admin());

        assertThat(propertiesInUse(type).deprecatedHeld()).isEmpty();
        assertThat(propertySignalsFor(type)).hasSize(1);
    }

    // The latest is always in use: new items land there.
    @Test
    void aTypeWithoutItems_hasOnlyItsLatestInUse() {
        AdminItemDefinitionView type = createType(PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL);

        assertThat(revisionsInUse(type)).containsExactly(1);
        assertThat(propertiesInUse(type).cardinalities()).containsOnlyKeys(genre(type));
        assertThat(propertiesInUse(type).deprecatedHeld()).isEmpty();
    }

    // --- Helpers ---

    private List<Integer> revisionsInUse(AdminItemDefinitionView type) {
        return revisionsInUse.of(type.id()).orElseThrow();
    }

    private PropertiesInUseStore.PropertiesInUseRecord propertiesInUse(AdminItemDefinitionView type) {
        return propertiesInUse.of(type.id()).orElseThrow();
    }

    private List<RevisionsInUseChanged> revisionSignalsFor(AdminItemDefinitionView type) {
        return revisionSignals.stream().filter(s -> s.ownerIds().contains(type.id())).toList();
    }

    private List<PropertiesInUseChanged> propertySignalsFor(AdminItemDefinitionView type) {
        return propertySignals.stream().filter(s -> s.ownerIds().contains(type.id())).toList();
    }

    private void clearSignals() {
        revisionSignals.clear();
        propertySignals.clear();
    }

    private AdminItemDefinitionView createType(PropertyCardinality cardinality, PropertyUsage usage) {
        String name = "InUse" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(
                new CreatePropertyDefinitionMutation("genre", "d", PropertyType.STRING, cardinality, usage, false)), null, false, null)));
        return schemaService.getAdminSchema().getItem(name).orElseThrow();
    }

    private static UUID genre(AdminItemDefinitionView type) {
        return type.properties().getFirst().id();
    }

    private UUID create(String typeName, Map<String, Object> values) {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, values)), List.of()), admin())
                .items().getFirst().itemId();
    }

    private NtrlocPrincipal admin() {
        var root = userStore.findUserByEmail("root@example.com").orElseThrow();
        return TestPrincipals.of(root.id(), root.displayName(), root.email(), Set.of(), true);
    }
}
