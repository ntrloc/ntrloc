/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerStoreReader;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.AddPropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Items record the structural revision they're at (docs/ntrloc-schema-evolution-plan.md step 2.2, decision 13):
// their type's latest when created, on the ledger's create entry and in the conformance register; an update that
// doesn't meet a later revision keeps it.
class ItemStructuralRevisionIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private ConformanceRegister conformance;

    @Autowired
    private LedgerStoreReader ledger;

    @Autowired
    private UserStore userStore;

    @Test
    void anItem_isCreatedAtItsTypesLatestRevision_andAnOlderOneStaysWhereItWas() {
        UUID type = createType();
        UUID title = propertyId(type, "title");
        UUID older = create(type, Map.of(title, "First"));

        addRequiredProperty(type, "isbn");
        UUID isbn = propertyId(type, "isbn");
        UUID newer = create(type, Map.of(title, "Second", isbn, "978-0"));

        assertThat(revision(older)).isEqualTo(1);
        assertThat(revision(newer)).isEqualTo(2);
    }

    @Test
    void theLedgersCreateEntry_recordsTheRevision() {
        UUID type = createType();
        UUID item = create(type, Map.of(propertyId(type, "title"), "First"));

        assertThat(ledger.readItemStream(item).getFirst()).isInstanceOfSatisfying(ItemCreateEntry.class,
                e -> assertThat(e.conformance().revision()).isEqualTo(1));
    }

    @Test
    void anUpdate_keepsTheItemsRevision() {
        UUID type = createType();
        UUID title = propertyId(type, "title");
        UUID item = create(type, Map.of(title, "First"));
        addRequiredProperty(type, "isbn");

        write(new ItemUpdateEntry(item, Map.of(title, "First, revised"), Map.of(), Set.of(), Set.of(), Set.of()));

        assertThat(revision(item)).isEqualTo(1);
    }

    // --- Helpers ---

    private UUID createType() {
        String name = "Book " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow().id();
    }

    private void addRequiredProperty(UUID type, String name) {
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, type, name, "d", PropertyType.STRING,
                PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false, null)));
    }

    private UUID propertyId(UUID type, String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(type)).findFirst().orElseThrow()
                .properties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }

    private UUID create(UUID type, Map<UUID, Object> properties) {
        UUID item = UUID.randomUUID();
        write(new ItemCreateEntry(item, type, properties, Map.of(), Set.of()));
        return item;
    }

    private void write(LedgerEntry entry) {
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(entry), txn, userStore.findUserByEmail("root@example.com").orElseThrow().id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
    }

    private int revision(UUID item) {
        return conformance.current(item).orElseThrow().revision();
    }
}
