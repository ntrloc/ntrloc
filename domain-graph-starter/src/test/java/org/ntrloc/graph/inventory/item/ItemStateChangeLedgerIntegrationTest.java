/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import org.ntrloc.graph.inventory.item.projection.RegisterProjectionTestDomainInitializer;
import org.ntrloc.graph.inventory.item.projection.ItemProjectionEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// A state change is ledger-backed -- it's an ItemUpdateEntry with only its stateChanges facet
// populated, staged/committed through the same LedgerRegisterCoordinator every other mutation uses,
// not a direct, unaudited register UPDATE. This covers that write path specifically -- read-side
// behavior (projectOne reflecting the new state, StateValuePredicate filtering, state facets) is
// already covered by ItemProjectionEngineIntegrationTest and unaffected. The real
// transition entry points (ItemWriteService.startStateMachine / executeTransition) are covered end to
// end by StateMachineExecutionIntegrationTest; here we drive the coordinator directly so the write
// path is tested in isolation from START-pseudostate wiring and permission checks.
class ItemStateChangeLedgerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired

    private ItemProjectionEngine projectionEngine;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private RegisterProjectionTestDomainInitializer fixture;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private UserStore userStore;

    // ledger_entry.created_by/register_item.created_by (Part E) are NOT NULL FKs to
    // security_user.id -- every coordinator.prepare call below needs a real, backed actor.
    private UUID actor;

    @BeforeEach
    void setUpActor() {
        actor = userStore.createUser("State Change Test Actor", "iscl-actor-" + UUID.randomUUID() + "@example.com", true).id();
    }

    private UUID createBook(String title) {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.bookTypeId(),
                Map.of(fixture.titlePropertyId(), title), Map.of(), Set.of())), txn, actor, OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    private void setState(UUID itemId, String machineName, String stateName) {
        UUID smId = schemaService.resolveStateMachineId(fixture.bookTypeId(), machineName);
        UUID stateId = schemaService.resolveStateId(smId, stateName);
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(itemId, Map.of(), Map.of(smId, stateId), Set.of(), Set.of(), Set.of())), txn, actor, OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
    }

    @Test
    void stateChange_writesAnItemUpdateLedgerEntryWithAStateChangesFacet() {
        UUID bookId = createBook("Ledger Test Book");

        setState(bookId, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE,
                RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);

        Long ledgerRows = jdbcClient.sql("""
                SELECT COUNT(*) FROM ledger_entry
                WHERE target_type = 'ITEM' AND target_id = :itemId AND entry_type = 'ITEM_UPDATE' AND state = 'COMMITTED'
                """)
                .param("itemId", bookId).query(Long.class).single();
        assertThat(ledgerRows).isEqualTo(1L);
    }

    @Test
    void propertyUpdateAfterStateChange_doesNotWipeTheState() {
        // Regression guard for a real bug the ledger-backing change fixed: register_item rows are
        // swapped wholesale on any update (never patched in place), so carrying `states` forward on
        // every property-only update matters regardless of which facet of ItemUpdateEntry triggered
        // the write.
        UUID bookId = createBook("Carry-Forward Test Book");
        setState(bookId, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE,
                RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);

        UUID updateTxn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(bookId, Map.of(fixture.pageCountPropertyId(), 250), Map.of(), Set.of(), Set.of(), Set.of())), updateTxn, actor, OffsetDateTime.now());
        coordinator.commit(updateTxn, UUID.randomUUID());

        var book = projectionEngine.projectOne(fixture.bookTypeId(), bookId).orElseThrow();
        assertThat(book.states().get(RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE).currentState())
                .isEqualTo(RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);
        assertThat(book.properties()).containsEntry("pageCount", 250);
    }

    @Test
    void stateChangeAfterPropertyUpdate_doesNotWipeExistingProperties() {
        UUID bookId = createBook("Symmetric Test Book");
        UUID updateTxn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(bookId, Map.of(fixture.pageCountPropertyId(), 400), Map.of(), Set.of(), Set.of(), Set.of())), updateTxn, actor, OffsetDateTime.now());
        coordinator.commit(updateTxn, UUID.randomUUID());

        setState(bookId, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE,
                RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);

        var book = projectionEngine.projectOne(fixture.bookTypeId(), bookId).orElseThrow();
        assertThat(book.properties()).containsEntry("title", "Symmetric Test Book");
        assertThat(book.properties()).containsEntry("pageCount", 400);
        assertThat(book.states().get(RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE).currentState())
                .isEqualTo(RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);
    }

    @Test
    void propertyAndStateChange_asOneEntry_bothApplyInASingleCommittedRow() {
        // Properties and state are two facets of the same ItemUpdateEntry, not two separate entries
        // that need reconciling -- this proves one entry with both facets populated produces exactly
        // one committed row carrying both changes, with a single ledger entry recording them together.
        UUID bookId = createBook("Combined Change Book");
        UUID stateMachineId = schemaService.resolveStateMachineId(fixture.bookTypeId(),
                RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE);
        UUID stateId = schemaService.resolveStateId(stateMachineId,
                RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);

        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(bookId, Map.of(fixture.pageCountPropertyId(), 500),
                Map.of(stateMachineId, stateId), Set.of(), Set.of(), Set.of())), txn, actor, OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());

        var book = projectionEngine.projectOne(fixture.bookTypeId(), bookId).orElseThrow();
        assertThat(book.properties()).containsEntry("pageCount", 500);
        assertThat(book.states().get(RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE).currentState())
                .isEqualTo(RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);

        Long committedRows = jdbcClient.sql("SELECT COUNT(*) FROM register_item WHERE item_id = :itemId AND state = 'COMMITTED'")
                .param("itemId", bookId).query(Long.class).single();
        Long uncommittedRows = jdbcClient.sql("SELECT COUNT(*) FROM register_item WHERE item_id = :itemId AND state = 'UNCOMMITTED'")
                .param("itemId", bookId).query(Long.class).single();
        assertThat(committedRows).isEqualTo(1L);
        assertThat(uncommittedRows).isEqualTo(0L);

        Long ledgerEntryCount = jdbcClient.sql("""
                SELECT COUNT(*) FROM ledger_entry WHERE target_id = :itemId AND transaction_id = :txn AND state = 'COMMITTED'
                """)
                .param("itemId", bookId).param("txn", txn).query(Long.class).single();
        assertThat(ledgerEntryCount).isEqualTo(1L);
    }
}
