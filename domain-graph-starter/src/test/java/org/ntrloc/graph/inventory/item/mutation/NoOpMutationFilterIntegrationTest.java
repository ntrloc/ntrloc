/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.projection.ItemProjectionEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkEndpoint;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkUpdateEntry;
import org.ntrloc.graph.inventory.item.RegisterStore;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A request for the state things are already in writes no ledger rows: each test counts them, since the end state can't
 * tell.
 */
class NoOpMutationFilterIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private RegisterStore registerStore;

    @Autowired

    private ItemProjectionEngine projectionEngine;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private UserStore userStore;

    /**
     * ledger_entry.created_by/register_item.created_by are NOT NULL FKs to security_user.id -- every
     * coordinator.prepare call below needs a real, backed actor.
     */
    private UserStore.UserRecord actor;

    @BeforeEach
    void setUpActor() {
        actor = userStore.createUser("NoOp Test Actor", "nomf-actor-" + UUID.randomUUID() + "@example.com", true);
    }

    private long itemLedgerRowCount(UUID itemId) {
        return jdbcClient.sql("SELECT COUNT(*) FROM ledger_entry WHERE target_type = 'ITEM' AND target_id = :itemId")
                .param("itemId", itemId).query(Long.class).single();
    }

    private long linkLedgerRowCount(UUID linkId) {
        return jdbcClient.sql("SELECT COUNT(*) FROM ledger_entry WHERE target_type = 'ITEM_LINK' AND target_id = :linkId")
                .param("linkId", linkId).query(Long.class).single();
    }

    private long committedLinkRowCount(UUID linkId) {
        return jdbcClient.sql("SELECT COUNT(*) FROM register_item_item_link WHERE link_id = :linkId AND state = 'COMMITTED'")
                .param("linkId", linkId).query(Long.class).single();
    }

    private UUID createProduct(Map<UUID, Object> properties) {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(), properties, Map.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    @Test
    void settingAPropertyToItsCurrentValue_producesNoLedgerEntry() {
        UUID itemId = createProduct(Map.of(fixture.colorPropertyId(), "red"));
        long before = itemLedgerRowCount(itemId);

        Map<UUID, Object> diff = new HashMap<>();
        diff.put(fixture.colorPropertyId(), "red");
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(itemId, diff, Map.of(), Set.of(), Set.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());

        assertThat(itemLedgerRowCount(itemId)).isEqualTo(before);
    }

    @Test
    void settingAPropertyToADifferentValue_stillProducesALedgerEntry() {
        UUID itemId = createProduct(Map.of(fixture.colorPropertyId(), "red"));
        long before = itemLedgerRowCount(itemId);

        Map<UUID, Object> diff = new HashMap<>();
        diff.put(fixture.colorPropertyId(), "blue");
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(itemId, diff, Map.of(), Set.of(), Set.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());

        assertThat(itemLedgerRowCount(itemId)).isGreaterThan(before);
    }

    @Test
    void aRequestMixingARealChangeWithANoOpProperty_stillAppliesTheRealChangeAlone() {
        UUID itemId = createProduct(Map.of(fixture.colorPropertyId(), "red", fixture.namePropertyId(), "Widget"));

        Map<UUID, Object> diff = new HashMap<>();
        diff.put(fixture.colorPropertyId(), "red"); // no-op
        diff.put(fixture.namePropertyId(), "Widget Pro"); // real change
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(itemId, diff, Map.of(), Set.of(), Set.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());

        var projected = projectionEngine.projectOne(fixture.productTypeId(), itemId).orElseThrow();
        assertThat(projected.properties()).containsEntry("name", "Widget Pro").containsEntry("color", "red");
    }

    @Test
    void settingAStateMachineToItsCurrentState_producesNoLedgerEntry() {
        UUID itemId = createProduct(Map.of());
        UUID smId = newThrowawayMachineStarted(itemId);
        long before = itemLedgerRowCount(itemId);

        UUID currentStateId = registerStore.currentStateIds(itemId).get(smId);
        Map<UUID, UUID> stateChanges = new HashMap<>();
        stateChanges.put(smId, currentStateId);
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(itemId, Map.of(), stateChanges, Set.of(), Set.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());

        assertThat(itemLedgerRowCount(itemId)).isEqualTo(before);
    }

    @Test
    void endingAStateMachineTheItemNeverStarted_producesNoLedgerEntry() {
        UUID itemId = createProduct(Map.of());
        UUID smId = defineThrowawayMachine(); // defined in the schema, but never started on this item
        long before = itemLedgerRowCount(itemId);

        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(itemId, Map.of(), Map.of(), Set.of(smId), Set.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());

        assertThat(itemLedgerRowCount(itemId)).isEqualTo(before);
    }

    @Test
    void creatingALinkOnAToOneCardinalityPerspective_isANoOpWhenThatExactPairAlreadyExists() {
        ToOneLinkFixture linkFixture = defineThrowawayToOneLinkFixture();
        UUID itemA = createThrowawayItem(linkFixture.typeA());
        UUID itemB = createThrowawayItem(linkFixture.typeB());

        UUID linkId = UUID.randomUUID();
        UUID createTxn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkCreateEntry(linkId, linkFixture.linkTypeId(),
                new ItemLinkEndpoint(linkFixture.perspectiveA(), itemA), new ItemLinkEndpoint(linkFixture.perspectiveB(), itemB),
                Map.of())), createTxn, actor.id(), OffsetDateTime.now());
        coordinator.commit(createTxn, UUID.randomUUID());
        assertThat(committedLinkRowCount(linkId)).isEqualTo(1);

        UUID duplicateLinkId = UUID.randomUUID();
        UUID duplicateTxn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkCreateEntry(duplicateLinkId, linkFixture.linkTypeId(),
                new ItemLinkEndpoint(linkFixture.perspectiveA(), itemA), new ItemLinkEndpoint(linkFixture.perspectiveB(), itemB),
                Map.of())), duplicateTxn, actor.id(), OffsetDateTime.now());
        coordinator.commit(duplicateTxn, UUID.randomUUID());

        assertThat(linkLedgerRowCount(duplicateLinkId)).isZero();
        assertThat(committedLinkRowCount(duplicateLinkId)).isZero();
    }

    @Test
    void deletingAToOneLinkAndCreatingTheSamePairInOneRequest_leavesTheNewLink() {
        ToOneLinkFixture linkFixture = defineThrowawayToOneLinkFixture();
        UUID itemA = createThrowawayItem(linkFixture.typeA());
        UUID itemB = createThrowawayItem(linkFixture.typeB());
        UUID oldLinkId = UUID.randomUUID();
        UUID createTxn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkCreateEntry(oldLinkId, linkFixture.linkTypeId(),
                new ItemLinkEndpoint(linkFixture.perspectiveA(), itemA), new ItemLinkEndpoint(linkFixture.perspectiveB(), itemB),
                Map.of())), createTxn, actor.id(), OffsetDateTime.now());
        coordinator.commit(createTxn, UUID.randomUUID());

        UUID newLinkId = UUID.randomUUID();
        UUID replaceTxn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkDeleteEntry(oldLinkId), new ItemLinkCreateEntry(newLinkId, linkFixture.linkTypeId(),
                new ItemLinkEndpoint(linkFixture.perspectiveA(), itemA), new ItemLinkEndpoint(linkFixture.perspectiveB(), itemB),
                Map.of())), replaceTxn, actor.id(), OffsetDateTime.now());
        coordinator.commit(replaceTxn, UUID.randomUUID());

        assertThat(committedLinkRowCount(oldLinkId)).isZero();
        assertThat(committedLinkRowCount(newLinkId)).isEqualTo(1);
    }

    @Test
    void creatingASecondLinkOnAToManyCardinalityPerspective_isNotANoOp() {
        // fixture's "products"/"contributors" perspectives are to-many (maxCardinality null) -- see
        // CoordinatorTestDomainInitializer's own CreatePerspectiveDefinitionMutation calls.
        UUID productId = createProduct(Map.of());
        UUID contributorId = createContributor();

        UUID firstLinkId = UUID.randomUUID();
        UUID firstTxn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkCreateEntry(firstLinkId, fixture.linkTypeId(),
                new ItemLinkEndpoint(fixture.productPerspectiveId(), productId), new ItemLinkEndpoint(fixture.contributorPerspectiveId(), contributorId),
                Map.of())), firstTxn, actor.id(), OffsetDateTime.now());
        coordinator.commit(firstTxn, UUID.randomUUID());

        UUID secondLinkId = UUID.randomUUID();
        UUID secondTxn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkCreateEntry(secondLinkId, fixture.linkTypeId(),
                new ItemLinkEndpoint(fixture.productPerspectiveId(), productId), new ItemLinkEndpoint(fixture.contributorPerspectiveId(), contributorId),
                Map.of())), secondTxn, actor.id(), OffsetDateTime.now());
        coordinator.commit(secondTxn, UUID.randomUUID());

        assertThat(committedLinkRowCount(firstLinkId)).isEqualTo(1);
        assertThat(committedLinkRowCount(secondLinkId)).isEqualTo(1);
    }

    @Test
    void deletingALinkThatDoesNotExist_producesNoLedgerEntryAndDoesNotThrow() {
        UUID neverExistedLinkId = UUID.randomUUID();
        long before = linkLedgerRowCount(neverExistedLinkId);

        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkDeleteEntry(neverExistedLinkId)), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());

        assertThat(linkLedgerRowCount(neverExistedLinkId)).isEqualTo(before);
    }

    @Test
    void updatingALinkPropertyToItsCurrentValue_producesNoLedgerEntry() {
        UUID productId = createProduct(Map.of());
        UUID contributorId = createContributor();
        UUID linkId = UUID.randomUUID();
        Map<UUID, Object> initial = new HashMap<>();
        initial.put(fixture.rolePropertyId(), "editor");
        UUID createTxn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkCreateEntry(linkId, fixture.linkTypeId(),
                new ItemLinkEndpoint(fixture.productPerspectiveId(), productId), new ItemLinkEndpoint(fixture.contributorPerspectiveId(), contributorId),
                initial)), createTxn, actor.id(), OffsetDateTime.now());
        coordinator.commit(createTxn, UUID.randomUUID());
        long before = linkLedgerRowCount(linkId);

        Map<UUID, Object> diff = new HashMap<>();
        diff.put(fixture.rolePropertyId(), "editor");
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkUpdateEntry(linkId, diff)), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());

        assertThat(linkLedgerRowCount(linkId)).isEqualTo(before);
    }

    @Test
    void anEntirelyNoOpRequest_stillPreparesAndCommitsWithoutError() {
        UUID itemId = createProduct(Map.of(fixture.colorPropertyId(), "red"));
        UUID txn = UUID.randomUUID();

        Map<UUID, Object> diff = new HashMap<>();
        diff.put(fixture.colorPropertyId(), "red");
        coordinator.prepare(List.of(new ItemUpdateEntry(itemId, diff, Map.of(), Set.of(), Set.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());

        var projected = projectionEngine.projectOne(fixture.productTypeId(), itemId).orElseThrow();
        assertThat(projected.properties()).containsEntry("color", "red");
    }

    // --- fixtures local to this test class ---

    private UUID createContributor() {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.contributorTypeId(),
                Map.of(fixture.contributorNamePropertyId(), "Contributor"), Map.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    private record ToOneLinkFixture(UUID typeA, UUID typeB, UUID linkTypeId, UUID perspectiveA, UUID perspectiveB) {}

    // Two brand-new throwaway item types, not the shared CoordinatorTestProduct/Contributor --
    // adding a perspective to the shared fixture types would permanently grow their own
    // createLinks() enumeration for every other test sharing this suite's singleton schema (see
    // AbstractIntegrationTest's own comment on why it's shared, not per-class).
    private ToOneLinkFixture defineThrowawayToOneLinkFixture() {
        String suffix = UUID.randomUUID().toString();
        String typeNameA = "NoOpTestToOneA-" + suffix;
        String typeNameB = "NoOpTestToOneB-" + suffix;
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeNameA, "no-op filter test fixture", List.of(), null, false, null)));
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeNameB, "no-op filter test fixture", List.of(), null, false, null)));
        UUID typeA = findItemTypeId(typeNameA);
        UUID typeB = findItemTypeId(typeNameB);

        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(
                List.of(),
                List.of(
                        new CreatePerspectiveDefinitionMutation(typeA, "toOne", "desc", 0, 1),
                        new CreatePerspectiveDefinitionMutation(typeB, "toOneInverse", "desc", 0, null)))));

        AdminItemDefinitionView itemA = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.id().equals(typeA)).findFirst().orElseThrow();
        var perspectiveA = itemA.links().get("toOne").get(0);
        AdminItemDefinitionView itemB = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.id().equals(typeB)).findFirst().orElseThrow();
        var perspectiveB = itemB.links().get("toOneInverse").get(0);
        return new ToOneLinkFixture(typeA, typeB, perspectiveA.linkId(), perspectiveA.id(), perspectiveB.id());
    }

    private UUID findItemTypeId(String name) {
        return schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(name))
                .findFirst().orElseThrow().id();
    }

    private UUID createThrowawayItem(UUID itemTypeId) {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, itemTypeId, Map.of(), Map.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    private UUID defineThrowawayMachine() {
        String name = "NoOpTestMachine-" + UUID.randomUUID();
        schemaService.applyMutations(List.<org.ntrloc.graph.configuration.schema.mutation.DefinitionMutation>of(
                new org.ntrloc.graph.configuration.schema.mutation.CreateStateMachineMutation(fixture.productTypeId(), name, null)));
        UUID smId = schemaService.resolveStateMachineId(fixture.productTypeId(), name);
        schemaService.applyMutations(List.<org.ntrloc.graph.configuration.schema.mutation.DefinitionMutation>of(
                new org.ntrloc.graph.configuration.schema.mutation.CreateStateMutation(smId, "S1", null, null, null, null)));
        return smId;
    }

    private UUID newThrowawayMachineStarted(UUID itemId) {
        UUID smId = defineThrowawayMachine();
        UUID s1 = schemaService.resolveStateId(smId, "S1");
        UUID start = schemaService.resolveStateId(smId, "__start__");
        schemaService.applyMutations(List.<org.ntrloc.graph.configuration.schema.mutation.DefinitionMutation>of(
                new org.ntrloc.graph.configuration.schema.mutation.CreateTransitionMutation(start, s1, "Begin", null, null, null)));

        Map<UUID, UUID> stateChanges = new HashMap<>();
        stateChanges.put(smId, s1);
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(itemId, Map.of(), stateChanges, Set.of(), Set.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return smId;
    }
}
