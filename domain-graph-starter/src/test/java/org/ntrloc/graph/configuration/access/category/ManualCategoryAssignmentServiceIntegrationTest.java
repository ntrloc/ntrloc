/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.inventory.item.RegisterStore;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Covers ManualCategoryAssignmentService's ledger+register write path in isolation from any
// permission enforcement (that's UserGrantsViewItemReadIntegrationTest) -- just: does
// adding/removing a category actually write a ledger_entry and land in register_item_category. Items
// only -- categories never apply to links (see docs/ntrloc-marker-admin-ui-design-notes.md,
// "Decision: categories apply to items only").
class ManualCategoryAssignmentServiceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ManualCategoryAssignmentService categoryAssignmentService;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private RegisterStore registerStore;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private UserStore userStore;

    private NtrlocPrincipal testActor() {
        var user = userStore.createUser("Category Test Actor", "mast-actor-" + UUID.randomUUID() + "@example.com", true);
        return TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
    }

    private UUID createItem(NtrlocPrincipal actor) {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(), Map.of(fixture.namePropertyId(), "Widget"), Map.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    private UUID createCategory() {
        return categoryStore.createCategory("mast-" + UUID.randomUUID(), "test category", "ITEM_TYPE", fixture.productTypeId()).id();
    }

    @Test
    void addItemCategory_writesLedgerEntryAndPostsToRegister() {
        NtrlocPrincipal actor = testActor();
        UUID itemId = createItem(actor);
        UUID categoryId = createCategory();

        categoryAssignmentService.addItemCategory(itemId, categoryId, actor, "flagged for review");

        assertThat(registerStore.getCategoryIdsForItem(itemId)).contains(categoryId);

        Long ledgerRows = jdbcClient.sql("""
                SELECT COUNT(*) FROM ledger_entry
                WHERE target_type = 'ITEM' AND target_id = :itemId AND entry_type = 'ITEM_UPDATE' AND state = 'COMMITTED'
                """)
                .param("itemId", itemId).query(Long.class).single();
        assertThat(ledgerRows).isEqualTo(1L);

        UUID createdBy = jdbcClient.sql("""
                SELECT created_by FROM ledger_entry
                WHERE target_type = 'ITEM' AND target_id = :itemId AND entry_type = 'ITEM_UPDATE'
                """)
                .param("itemId", itemId).query(UUID.class).single();
        assertThat(createdBy).isEqualTo(actor.id());

        // ManuallyAppliedCategory's userId/reason are separate from the entry-level actor --
        // this proves both actually made it into the payload, not just the entry-level attribution.
        Long attributedRows = jdbcClient.sql("""
                SELECT COUNT(*) FROM ledger_entry
                WHERE target_type = 'ITEM' AND target_id = :itemId AND entry_type = 'ITEM_UPDATE' AND state = 'COMMITTED'
                  AND EXISTS (
                      SELECT 1 FROM jsonb_array_elements(payload::jsonb -> 'categoriesAdded') category
                      WHERE category ->> 'categoryId' = :categoryId
                        AND category ->> 'userId' = :actorUserId
                        AND category ->> 'reason' = 'flagged for review'
                  )
                """)
                .param("itemId", itemId).param("categoryId", categoryId.toString())
                .param("actorUserId", actor.id().toString()).query(Long.class).single();
        assertThat(attributedRows).isEqualTo(1L);
    }

    @Test
    void addItemCategory_calledTwice_isIdempotentInTheRegister() {
        NtrlocPrincipal actor = testActor();
        UUID itemId = createItem(actor);
        UUID categoryId = createCategory();

        categoryAssignmentService.addItemCategory(itemId, categoryId, actor, "test reason");
        categoryAssignmentService.addItemCategory(itemId, categoryId, actor, "test reason");

        Long registerRows = jdbcClient.sql("""
                SELECT COUNT(*) FROM register_item_category rim
                JOIN register_item ri ON ri.id = rim.register_item_id
                WHERE ri.item_id = :itemId AND rim.category_id = :categoryId
                """)
                .param("itemId", itemId).param("categoryId", categoryId).query(Long.class).single();
        assertThat(registerRows).isEqualTo(1L);
    }

    @Test
    void removeItemCategory_removesFromRegisterAndWritesLedgerEntry() {
        NtrlocPrincipal actor = testActor();
        UUID itemId = createItem(actor);
        UUID categoryId = createCategory();
        categoryAssignmentService.addItemCategory(itemId, categoryId, actor, "test reason");

        categoryAssignmentService.removeItemCategory(itemId, categoryId, actor, "test reason");

        assertThat(registerStore.getCategoryIdsForItem(itemId)).doesNotContain(categoryId);

        // Both add and remove write an ITEM_UPDATE entry now (categories are a facet, not their own
        // entry type) -- entry_type alone can't distinguish them, so this checks the payload's
        // categoriesRemoved facet specifically for this category. categoriesRemoved is an array of
        // CategoryAttribution objects (not bare category-id strings), so this has to look inside each
        // element rather than use jsonb's top-level string-array `?` existence operator.
        Long ledgerRows = jdbcClient.sql("""
                SELECT COUNT(*) FROM ledger_entry
                WHERE target_type = 'ITEM' AND target_id = :itemId AND entry_type = 'ITEM_UPDATE' AND state = 'COMMITTED'
                  AND EXISTS (
                      SELECT 1 FROM jsonb_array_elements(payload::jsonb -> 'categoriesRemoved') category
                      WHERE category ->> 'categoryId' = :categoryId
                  )
                """)
                .param("itemId", itemId).param("categoryId", categoryId.toString()).query(Long.class).single();
        assertThat(ledgerRows).isEqualTo(1L);
    }

    @Test
    void itemCategory_survivesAnOrdinaryPropertyUpdateAfterward() {
        // Regression guard: register_item_category FKs to register_item.id (ON DELETE CASCADE), and
        // an update swaps that row out for a new one wholesale (see RegisterStore.
        // commitItem). Without explicitly carrying register_item_category rows forward to the new id
        // before deleting the old one, this category would be silently wiped by the cascade.
        NtrlocPrincipal actor = testActor();
        UUID itemId = createItem(actor);
        UUID categoryId = createCategory();
        categoryAssignmentService.addItemCategory(itemId, categoryId, actor, "test reason");

        UUID updateTxn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(itemId, Map.of(fixture.namePropertyId(), "Widget Pro"), Map.of(), Set.of(), Set.of(), Set.of())), updateTxn, actor.id(), OffsetDateTime.now());
        coordinator.commit(updateTxn, UUID.randomUUID());

        assertThat(registerStore.getCategoryIdsForItem(itemId)).contains(categoryId);
    }
}
