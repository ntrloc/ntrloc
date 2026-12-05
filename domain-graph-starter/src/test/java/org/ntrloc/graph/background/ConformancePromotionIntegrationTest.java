package org.ntrloc.graph.background;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.coordinator.LedgerRegisterCoordinator;
import org.ntrloc.graph.db.partition.ledger.ItemCreateEntry;
import org.ntrloc.graph.db.partition.ledger.ItemUpdateEntry;
import org.ntrloc.graph.db.partition.ledger.LedgerEntry;
import org.ntrloc.graph.db.partition.register.ConformanceRegister;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// Promotion (docs/ntrloc-schema-evolution-plan.md step 2.4, decision 13): when an item type gets a new structural
// revision, its items whose values already meet it move up in the background, without being written to; the rest
// stay. Operations shows a pass while it runs.
class ConformancePromotionIntegrationTest extends AbstractIntegrationTest {

    private static final Duration PASS = Duration.ofSeconds(30);

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private ConformanceRegister conformance;

    @Autowired
    private ConformancePromotions promotions;

    @Autowired
    private BackgroundWorker worker;

    @Autowired
    private UserStore userStore;

    private UUID type;
    private UUID notes;

    @BeforeEach
    void aTypeWithOptionalNotes() {
        String name = "Book " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(
                new CreatePropertyDefinitionMutation("notes", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        var created = schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
        type = created.id();
        notes = created.properties().getFirst().id();
    }

    @AfterEach
    void workerRunning() {
        worker.start();
        await().atMost(PASS).until(() -> passOfType().isEmpty());
    }

    @Test
    void itemsThatAlreadyMeetANewRevision_arePromoted_andTheRestStay() {
        UUID withNotes = create(Map.of(notes, "Signed"));
        UUID withoutNotes = create(Map.of());

        makeNotesRequired();

        await().atMost(PASS).until(() -> revision(withNotes) == 2);
        await().atMost(PASS).until(() -> passOfType().isEmpty());
        assertThat(revision(withoutNotes)).isEqualTo(1);
    }

    @Test
    void whileAPassIsUnderWay_operationsListsIt() {
        create(Map.of(notes, "Signed"));
        create(Map.of());
        worker.stop();

        makeNotesRequired();

        assertThat(passOfType()).hasValueSatisfying(pass -> {
            assertThat(pass.toRevision()).isEqualTo(2);
            assertThat(pass.itemsLeft()).isEqualTo(2);
            assertThat(pass.itemsChecked()).isZero();
        });
    }

    // Writes judged before revision 2 existed concluded revision 1, and post after promotion moved the item to 2. As
    // each posts it's judged again: one that keeps the notes isn't put back to 1; one that clears them is.
    @Test
    void aWriteJudgedBeforeARevision_thatPostsAfterAPromotion_doesntPutTheItemBack() {
        UUID item = create(Map.of(notes, "Signed"));
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(item, Map.of(notes, "Signed twice"), Map.of(), Set.of(), Set.of(), Set.of())), txn,
                root(), OffsetDateTime.now());

        makeNotesRequired();
        await().atMost(PASS).until(() -> revision(item) == 2);
        coordinator.commit(txn, UUID.randomUUID());

        assertThat(revision(item)).isEqualTo(2);
    }

    @Test
    void aWriteJudgedBeforeARevision_thatPostsAfterAPromotion_endsWhereItsValuesPutIt() {
        UUID item = create(Map.of(notes, "Signed"));
        Map<UUID, Object> clearNotes = new HashMap<>();
        clearNotes.put(notes, null);
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(item, clearNotes, Map.of(), Set.of(), Set.of(), Set.of())), txn, root(), OffsetDateTime.now());

        makeNotesRequired();
        await().atMost(PASS).until(() -> revision(item) == 2);
        coordinator.commit(txn, UUID.randomUUID());

        assertThat(revision(item)).isEqualTo(1);
    }

    // --- Helpers ---

    private void makeNotesRequired() {
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(notes, "notes", "d", PropertyCardinality.SINGLE,
                PropertyUsage.REQUIRED, false)));
    }

    private UUID create(Map<UUID, Object> properties) {
        UUID item = UUID.randomUUID();
        write(new ItemCreateEntry(item, type, properties, Map.of(), Set.of()));
        return item;
    }

    private void write(LedgerEntry entry) {
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(entry), txn, root(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
    }

    private UUID root() {
        return userStore.findUserByEmail("root@example.com").orElseThrow().id();
    }

    private int revision(UUID item) {
        return conformance.current(item).orElseThrow().revision();
    }

    private java.util.Optional<ConformancePromotionStore.Pass> passOfType() {
        return promotions.passes().stream().filter(p -> p.itemTypeId().equals(type)).findFirst();
    }
}
