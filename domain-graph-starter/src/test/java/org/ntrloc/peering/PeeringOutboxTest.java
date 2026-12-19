package org.ntrloc.peering;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.peering.PeeringOutbox.Sent;
import org.ntrloc.peering.PeeringRelationshipStore.OutboundStatus;

// What's been sent over a relationship, as the outbox records it (§11.12, §11.13): each type's state is its last type
// message, only placeholder types' items go, and a type withdrawn and lent again has its items sent anew.
class PeeringOutboxTest {

    private final PeeringOutbox outbox = new PeeringOutbox(PeeringDatabase.JDBC);
    private final PeeringRelationshipStore store = new PeeringRelationshipStore(PeeringDatabase.JDBC);
    private UUID relationship;

    @BeforeEach
    void setUp() {
        relationship = UUID.randomUUID();
        store.insertOutbound(new PeeringRelationshipStore.NewOutbound(relationship, "http://warehouse", "warehouse", "private", "public",
                "fingerprint", OutboundStatus.ACCEPTED, PeeringDatabase.user(), true, null, null, List.of()));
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
        var ends = new PeeringOutbox.LinkEnds(kit, UUID.randomUUID(), bolt, UUID.randomUUID());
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
