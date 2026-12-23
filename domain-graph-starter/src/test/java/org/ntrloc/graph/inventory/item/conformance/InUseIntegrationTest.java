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

// What's in use across the inventory (docs/ntrloc-schema-evolution-plan.md step 5.3, decisions 29, 32, 35, 42): the
// revisions items are at and the latest, each property's cardinalities in them, the deprecated properties still held;
// when that changes, consumers are signalled.
class InUseIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private InUse inUse;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private UserStore userStore;

    @Autowired
    private ConfigurableApplicationContext context;

    private final List<InUseChanged> signals = new CopyOnWriteArrayList<>();

    private final ApplicationListener<PayloadApplicationEvent<InUseChanged>> listener = event -> signals.add(event.getPayload());

    @BeforeEach
    void listen() {
        context.addApplicationListener(listener);
    }

    @AfterEach
    void stopListening() {
        context.removeApplicationListener(listener);
    }

    // Decision 35: genre went from a list (revision 1) to a single value (revision 2); while an item is still at 1, it's
    // in use as both. That item moving up retires revision 1, and the list with it.
    @Test
    void theLastItemMovingUp_retiresItsRevision_andSignals() {
        AdminItemDefinitionView type = createType(PropertyCardinality.SET, PropertyUsage.OPTIONAL);
        UUID genre = genre(type);
        UUID item = create(type.name(), Map.of("genre", List.of("drama", "comedy")));
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(genre, "genre", "d", PropertyCardinality.SINGLE,
                PropertyUsage.OPTIONAL, false)));

        assertThat(inUse(type).revisions()).containsExactly(1, 2);
        assertThat(inUse(type).cardinalities().get(genre)).containsExactlyInAnyOrder(PropertyCardinality.SINGLE, PropertyCardinality.SET);
        assertThat(signalsFor(type)).isNotEmpty();
        signals.clear();

        create(type.name(), Map.of("genre", "thriller"));
        assertThat(signalsFor(type)).isEmpty();

        processor.process(new MutationRequest(List.of(new ItemUpdateMutation(item, Map.of("genre", "drama"))), List.of()), admin());

        assertThat(inUse(type).revisions()).containsExactly(2);
        assertThat(inUse(type).cardinalities().get(genre)).containsExactly(PropertyCardinality.SINGLE);
        assertThat(signalsFor(type)).hasSize(1);
    }

    @Test
    void theLastItemHoldingADeprecatedProperty_beingDeleted_retiresIt_andSignals() {
        AdminItemDefinitionView type = createType(PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL);
        UUID genre = genre(type);
        UUID holder = create(type.name(), Map.of("genre", "drama"));
        create(type.name(), Map.of());
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(genre, "genre", "d", PropertyCardinality.SINGLE,
                PropertyUsage.DEPRECATED, false)));
        assertThat(inUse(type).deprecatedHeld()).containsExactly(genre);
        signals.clear();

        processor.process(new MutationRequest(List.of(new ItemDeleteMutation(holder)), List.of()), admin());

        assertThat(inUse(type).deprecatedHeld()).isEmpty();
        assertThat(signalsFor(type)).hasSize(1);
    }

    // The latest is always in use: new items land there.
    @Test
    void aTypeWithoutItems_hasOnlyItsLatestInUse() {
        AdminItemDefinitionView type = createType(PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL);

        assertThat(inUse(type).revisions()).containsExactly(1);
        assertThat(inUse(type).cardinalities()).containsOnlyKeys(genre(type));
        assertThat(inUse(type).deprecatedHeld()).isEmpty();
    }

    // --- Helpers ---

    private InUseRegister.InUse inUse(AdminItemDefinitionView type) {
        return inUse.of(type.id()).orElseThrow();
    }

    private List<InUseChanged> signalsFor(AdminItemDefinitionView type) {
        return signals.stream().filter(s -> s.ownerIds().contains(type.id())).toList();
    }

    private AdminItemDefinitionView createType(PropertyCardinality cardinality, PropertyUsage usage) {
        String name = "InUse" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(
                new CreatePropertyDefinitionMutation("genre", "d", PropertyType.STRING, cardinality, usage, false)), null, false, null)));
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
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
