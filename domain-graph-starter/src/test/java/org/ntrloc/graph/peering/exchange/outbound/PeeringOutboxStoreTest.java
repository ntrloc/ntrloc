/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.PeeringDatabase;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.peering.exchange.outbound.PeeringOutboxStore.Sent;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.OutboundStatus;

// What's been sent over a relationship, as the outbox records it (§11.12, §11.13): each type's state is its last type
// message, only placeholder types' items go, and a type withdrawn and lent again has its items sent anew.
class PeeringOutboxStoreTest {

    private final PeeringOutboxStore outbox = new PeeringOutboxStore(PeeringDatabase.JDBC);
    private final PeeringRelationshipStore store = new PeeringRelationshipStore(PeeringDatabase.JDBC, PeeringDatabase.SECRETS);
    private UUID relationship;

    @BeforeEach
    void setUp() {
        relationship = UUID.randomUUID();
        store.insertOutbound(new PeeringRelationshipStore.NewOutbound(relationship, "http://warehouse", "warehouse", "private", "public",
                "fingerprint", OutboundStatus.ACCEPTED, PeeringDatabase.user(), true, null, null, List.of()));
    }

    // A copy's ITEM_SETTLED names the files that went with it, not yet delivered (operational problems §3.7).
    @Test
    void anItemSettledNamesItsGroupsFiles() {
        UUID type = UUID.randomUUID(), dune = UUID.randomUUID(), emma = UUID.randomUUID();
        UUID cover = UUID.randomUUID(), back = UUID.randomUUID(), emmasCover = UUID.randomUUID();
        outbox.enqueue(relationship, Delivery.Kind.ITEM_COPIED, type, dune, PeeringOutboxStore.ARRIVING);
        outbox.enqueueBinaryLink(relationship, type, UUID.randomUUID(), dune, UUID.randomUUID(), cover);
        outbox.enqueueBinaryLink(relationship, type, UUID.randomUUID(), dune, UUID.randomUUID(), back);
        outbox.enqueueBinaryLink(relationship, type, UUID.randomUUID(), emma, UUID.randomUUID(), emmasCover);
        outbox.enqueueSettled(relationship, type, dune);

        var settled = outbox.lockPending(relationship, 10).stream().filter(p -> p.kind() == Delivery.Kind.ITEM_SETTLED).findFirst().orElseThrow();
        assertThat(settled.originItemId()).isEqualTo(dune);
        assertThat(settled.payload()).contains(cover.toString(), back.toString()).doesNotContain(emmasCover.toString());
    }

    // Refused (docs/ntrloc-operational-problems-design.md §3.4, §3.5, core repo): definitely, held until tried again;
    // unexpectedly, due again at its time; how often and since when kept for the problems; tried again, as if new.
    @Test
    void aRefusedMessage_isHeldOrDueAgain_andTryingAgainMakesItNew() {
        UUID type = UUID.randomUUID(), held = UUID.randomUUID(), failing = UUID.randomUUID();
        outbox.enqueue(relationship, Delivery.Kind.ITEM_CREATED, type, held, null);
        outbox.enqueue(relationship, Delivery.Kind.ITEM_CREATED, type, failing, null);
        var pending = outbox.lockPending(relationship, 10);
        java.time.Instant now = java.time.Instant.now();
        outbox.markRefused(pending.get(0).id(), Delivery.Reason.NOT_VALID, "title is too short", null);
        // Refused again: its later time to go again replaces the earlier one, which has passed.
        outbox.markRefused(pending.get(1).id(), Delivery.Reason.FAILED, "lock timeout", now.minus(java.time.Duration.ofHours(1)));
        outbox.markRefused(pending.get(1).id(), Delivery.Reason.FAILED, "lock timeout", now.plus(java.time.Duration.ofHours(1)));

        var after = outbox.lockPending(relationship, 10);
        assertThat(after.get(0).due(now.plus(java.time.Duration.ofDays(1)))).as("held").isFalse();
        assertThat(after.get(1).due(now)).as("waiting for its later time").isFalse();
        assertThat(after.get(1).due(now.plus(java.time.Duration.ofHours(2)))).as("its time has come").isTrue();
        assertThat(outbox.refused()).filteredOn(r -> r.relationshipId().equals(relationship))
                .extracting(PeeringOutboxStore.Refused::reason, PeeringOutboxStore.Refused::refusals)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(Delivery.Reason.NOT_VALID, 1), org.assertj.core.groups.Tuple.tuple(Delivery.Reason.FAILED, 2));

        outbox.retry(List.of(after.get(0).id()));
        assertThat(outbox.lockPending(relationship, 10).get(0).due(now)).as("tried again").isTrue();
        assertThat(outbox.refused()).filteredOn(r -> r.relationshipId().equals(relationship)).hasSize(1);
        outbox.markDelivered(List.of(after.get(1).id()));
        assertThat(outbox.refused()).filteredOn(r -> r.relationshipId().equals(relationship)).isEmpty();
    }

    @Test
    void eachTypesStateIsItsLastTypeMessage() {
        UUID product = UUID.randomUUID(), barcode = UUID.randomUUID(), cover = UUID.randomUUID(), gone = UUID.randomUUID();
        UUID copied = UUID.randomUUID();
        typeMessage(Delivery.Kind.TYPE_LENT, product, null);
        typeMessage(Delivery.Kind.TYPE_MATERIALIZED, copied, null);
        typeMessage(Delivery.Kind.TYPE_REACHABLE, barcode, null);
        typeMessage(Delivery.Kind.TYPE_LENT, cover, null);
        typeMessage(Delivery.Kind.TYPE_WITHDRAWN, cover, "{\"keptAs\":\"REFERENCED\"}");
        typeMessage(Delivery.Kind.TYPE_REACHABLE, gone, null);
        typeMessage(Delivery.Kind.TYPE_WITHDRAWN, gone, "{\"keptAs\":null}");
        outbox.enqueue(relationship, Delivery.Kind.LINK_TYPE_LENT, UUID.randomUUID(), null, "{}");

        assertThat(outbox.typeStates(relationship)).isEqualTo(Map.of(product, Sent.PLACEHOLDER, copied, Sent.MATERIALIZED,
                barcode, Sent.REFERENCED, cover, Sent.REFERENCED, gone, Sent.WITHDRAWN));
        assertThat(outbox.lentTypes(relationship)).isEqualTo(Map.of(product, Sent.PLACEHOLDER, copied, Sent.MATERIALIZED));
    }

    @Test
    void anItemCountsAsSentOnlySinceItsTypeWasLastLent() {
        UUID cover = UUID.randomUUID();
        UUID before = UUID.randomUUID(), after = UUID.randomUUID();
        typeMessage(Delivery.Kind.TYPE_LENT, cover, null);
        outbox.enqueue(relationship, Delivery.Kind.ITEM_CREATED, cover, before, null);
        assertThat(outbox.sentItems(relationship)).containsExactly(before);

        typeMessage(Delivery.Kind.TYPE_WITHDRAWN, cover, "{\"keptAs\":\"REFERENCED\"}");
        typeMessage(Delivery.Kind.TYPE_LENT, cover, null);
        outbox.enqueue(relationship, Delivery.Kind.ITEM_CREATED, cover, after, null);

        assertThat(outbox.sentItems(relationship)).containsExactly(after);
        assertThat(outbox.lentTypes(relationship)).containsOnlyKeys(cover);
    }

    @Test
    void placeholdersBecomingCopies_areSentAgain_asCopies() {
        UUID product = UUID.randomUUID(), item = UUID.randomUUID();
        typeMessage(Delivery.Kind.TYPE_LENT, product, null);
        outbox.enqueue(relationship, Delivery.Kind.ITEM_CREATED, product, item, null);

        typeMessage(Delivery.Kind.TYPE_WITHDRAWN, product, "{\"keptAs\":null}");
        typeMessage(Delivery.Kind.TYPE_MATERIALIZED, product, null);
        assertThat(outbox.sentItems(relationship)).isEmpty();

        outbox.enqueue(relationship, Delivery.Kind.ITEM_COPIED, product, item, null);
        assertThat(outbox.sentItems(relationship)).containsExactly(item);
        assertThat(outbox.typeOfSent(relationship, item)).isEqualTo(product);
    }

    @Test
    void theLastDefinitionSent_isTheLatestTypeMessageOrRedefinition_andARedefinitionLeavesTheTypesState() {
        UUID product = UUID.randomUUID();
        assertThat(outbox.lastDefinition(relationship, product)).isEmpty();
        typeMessage(Delivery.Kind.TYPE_MATERIALIZED, product, "{\"name\":\"Product\",\"description\":\"\",\"properties\":[]}");
        typeMessage(Delivery.Kind.TYPE_REDEFINED, product, "{\"name\":\"Item\",\"description\":\"\",\"properties\":[]}");
        outbox.enqueue(relationship, Delivery.Kind.ITEM_COPIED, product, UUID.randomUUID(), null);

        assertThat(outbox.lastDefinition(relationship, product).orElseThrow()).contains("\"Item\"");
        assertThat(outbox.typeStates(relationship)).isEqualTo(Map.of(product, Sent.MATERIALIZED));
        assertThat(outbox.sentItems(relationship)).hasSize(1);
    }

    @Test
    void aLinkIsHeldThere_untilRemoved_orUntilAnEndIsSentAnew() {
        UUID product = UUID.randomUUID(), holds = UUID.randomUUID();
        UUID kit = UUID.randomUUID(), bolt = UUID.randomUUID(), link = UUID.randomUUID(), other = UUID.randomUUID();
        typeMessage(Delivery.Kind.TYPE_MATERIALIZED, product, null);
        outbox.enqueue(relationship, Delivery.Kind.ITEM_COPIED, product, kit, null);
        outbox.enqueue(relationship, Delivery.Kind.ITEM_COPIED, product, bolt, null);
        var ends = new PeeringOutboxStore.LinkEnds(kit, UUID.randomUUID(), bolt, UUID.randomUUID());
        outbox.enqueueLink(relationship, holds, link, ends);
        outbox.enqueueLink(relationship, holds, other, ends);

        assertThat(outbox.sentLinks(relationship)).containsExactlyInAnyOrder(link, other);
        assertThat(outbox.typeOfSentLink(relationship, link)).contains(holds);

        outbox.enqueue(relationship, Delivery.Kind.LINK_REMOVED, holds, link, null);
        assertThat(outbox.sentLinks(relationship)).containsExactly(other);
        assertThat(outbox.typeOfSentLink(relationship, link)).isEmpty();

        // The type lent again: its items are made anew there, without their links, until they're sent again.
        typeMessage(Delivery.Kind.TYPE_MATERIALIZED, product, null);
        outbox.enqueue(relationship, Delivery.Kind.ITEM_COPIED, product, kit, null);
        assertThat(outbox.sentLinks(relationship)).isEmpty();
        outbox.enqueueLink(relationship, holds, other, ends);
        assertThat(outbox.sentLinks(relationship)).containsExactly(other);
    }

    @Test
    void aBinaryLinkIsHeldThere_untilUnlinked_orUntilItsCopyIsSentAnew_andSaysWhereItsBinaryIsHeld() {
        UUID product = UUID.randomUUID(), kit = UUID.randomUUID(), cover = UUID.randomUUID(), link = UUID.randomUUID(), binary = UUID.randomUUID();
        typeMessage(Delivery.Kind.TYPE_MATERIALIZED, product, null);
        outbox.enqueue(relationship, Delivery.Kind.ITEM_COPIED, product, kit, null);
        outbox.enqueueBinaryLink(relationship, product, link, kit, cover, binary);

        assertThat(outbox.sentBinaryLinks(relationship)).containsExactly(link);
        assertThat(outbox.typeHoldingBinary(relationship, binary)).contains(product);
        assertThat(outbox.typeHoldingBinary(relationship, UUID.randomUUID())).isEmpty();

        outbox.enqueue(relationship, Delivery.Kind.BINARY_UNLINKED, product, link, null);
        assertThat(outbox.sentBinaryLinks(relationship)).isEmpty();
        assertThat(outbox.typeOfSentBinaryLink(relationship, link)).isEmpty();

        outbox.enqueueBinaryLink(relationship, product, link, kit, cover, binary);
        outbox.enqueue(relationship, Delivery.Kind.ITEM_COPIED, product, kit, null);
        assertThat(outbox.sentBinaryLinks(relationship)).as("its copy made anew, without it").isEmpty();
    }

    @Test
    void anotherRelationshipsMessagesDontCount() {
        UUID other = UUID.randomUUID();
        store.insertOutbound(new PeeringRelationshipStore.NewOutbound(other, "http://elsewhere", "elsewhere", "private", "public",
                "fingerprint", OutboundStatus.ACCEPTED, PeeringDatabase.user(), true, null, null, List.of()));
        outbox.enqueue(other, Delivery.Kind.TYPE_LENT, UUID.randomUUID(), null, "{}");

        assertThat(outbox.typeStates(relationship)).isEmpty();
    }

    private void typeMessage(Delivery.Kind kind, UUID type, String payload) {
        outbox.enqueue(relationship, kind, type, null, payload == null ? "{\"name\":\"T\",\"description\":\"\",\"properties\":[]}" : payload);
    }
}
