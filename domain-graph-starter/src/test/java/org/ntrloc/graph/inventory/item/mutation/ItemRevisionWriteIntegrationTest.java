/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerStoreReader;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.AddPropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// An existing item's writes are judged by its structural revision (docs/ntrloc-schema-evolution-plan.md step 2.3,
// decision 12): a write leaves the item at the latest revision its values fully conform to, without the client
// asking; one that fits neither its own revision nor a later one is refused, saying what stands in the way.
class ItemRevisionWriteIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private ConformanceRegister conformance;

    @Autowired
    private LedgerStoreReader ledger;

    @Autowired
    private UserStore userStore;

    private NtrlocPrincipal admin;
    private String typeName;
    private UUID typeId;

    @BeforeEach
    void setUp() {
        var user = userStore.createUser("Test User", "test-user-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        typeName = "Book " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                new CreatePropertyDefinitionMutation("tags", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        typeId = schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(typeName)).findFirst().orElseThrow().id();
    }

    @Test
    void anItemBehindItsType_canStillBeEdited_byItsOwnRevision_andStaysThere() {
        UUID item = create(Map.of("title", "First"));
        addProperty("isbn", PropertyUsage.REQUIRED);

        update(item, Map.of("title", "First, revised"));

        assertThat(revision(item)).isEqualTo(1);
    }

    @Test
    void aWriteThatFillsTheGap_movesTheItemToTheLatest_andTheLedgerSaysSo() {
        UUID item = create(Map.of("title", "First"));
        addProperty("isbn", PropertyUsage.REQUIRED);

        update(item, Map.of("isbn", "978-0"));

        assertThat(revision(item)).isEqualTo(2);
        assertThat(ledger.readItemStream(item).getLast()).isInstanceOfSatisfying(ItemUpdateEntry.class,
                e -> assertThat(e.conformance().revision()).isEqualTo(2));
    }

    // No partial conformance: "subtitle" belongs to revision 2, which this item doesn't otherwise meet.
    @Test
    void aPropertyItsRevisionDoesntHave_isRefused_namingWhatTheItemLacks() {
        UUID item = create(Map.of("title", "First"));
        addProperty("isbn", PropertyUsage.REQUIRED);
        addProperty("subtitle", PropertyUsage.OPTIONAL);

        assertThatThrownBy(() -> update(item, Map.of("subtitle", "A subtitle")))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors()).singleElement().satisfies(error -> {
                    assertThat(error.path()).isEqualTo("items[0].properties.subtitle");
                    assertThat(error.message()).isEqualTo("'subtitle' isn't part of this item's revision 1; it can be set once the item meets"
                            + " revision 2, which needs: 'isbn' is required");
                }));
        assertThat(revision(item)).isEqualTo(1);

        update(item, Map.of("subtitle", "A subtitle", "isbn", "978-0"));
        assertThat(revision(item)).isEqualTo(2);
    }

    @Test
    void aWriteMovesTheItemAsFarAsItsValuesAllow_evenShortOfTheLatest() {
        UUID item = create(Map.of("title", "First"));
        addProperty("isbn", PropertyUsage.REQUIRED);
        addProperty("pages", PropertyUsage.REQUIRED);

        update(item, Map.of("isbn", "978-0"));

        assertThat(revision(item)).isEqualTo(2);
    }

    // Values are checked against the item's own revision: "tags" is still a single value there.
    @Test
    void valuesAreCheckedAgainstTheItemsOwnRevision() {
        UUID item = create(Map.of("tags", "fiction"));
        UUID tags = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst().orElseThrow()
                .properties().stream().filter(p -> p.name().equals("tags")).findFirst().orElseThrow().id();
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(tags, "tags", "d", PropertyCardinality.LIST,
                PropertyUsage.OPTIONAL, false)));

        update(item, Map.of("tags", "history"));
        assertThat(revision(item)).isEqualTo(1);

        update(item, Map.of("tags", List.of("history", "maps")));
        assertThat(revision(item)).isEqualTo(2);
    }

    @Test
    void aValueThatFitsNoRevision_isRefused() {
        UUID item = create(Map.of("title", "First"));

        assertThatThrownBy(() -> update(item, Map.of("title", 42)))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors()).singleElement()
                        .satisfies(error -> assertThat(error.message()).isEqualTo("'title' takes STRING values")));
    }

    // --- Helpers ---

    private void addProperty(String name, PropertyUsage usage) {
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, typeId, name, "d", PropertyType.STRING,
                PropertyCardinality.SINGLE, usage, false, null)));
    }

    private UUID create(Map<String, Object> properties) {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, properties)), List.of()), admin)
                .items().getFirst().itemId();
    }

    private void update(UUID item, Map<String, Object> properties) {
        processor.process(new MutationRequest(List.of(new ItemUpdateMutation(item, properties)), List.of()), admin);
    }

    private int revision(UUID item) {
        return conformance.current(item).orElseThrow().revision();
    }
}
