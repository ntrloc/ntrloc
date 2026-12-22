package org.ntrloc.graph.peering;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.security.secret.TestSecrets;
import org.ntrloc.graph.peering.PeeringRelationshipStore.OutboundStatus;
import org.ntrloc.graph.peering.PeeringRelationshipStore.ProposalStatus;

// Changing what a relationship lends (§11.13), as each side stores it: one proposal at a time, by id; accepted, its
// grants are the relationship's; declined or superseded, they aren't.
class PeeringRelationshipStoreTest {

    private final PeeringRelationshipStore store = new PeeringRelationshipStore(PeeringDatabase.JDBC, PeeringDatabase.SECRETS);
    private final UUID admin = PeeringDatabase.user();
    private static final List<Delivery.Lend> NOW = List.of(new Delivery.Lend("Product", Delivery.Send.PLACEHOLDER, true));
    private static final List<Delivery.Lend> PROPOSED = List.of(new Delivery.Lend("Product", Delivery.Send.PLACEHOLDER, true),
            new Delivery.Lend("Cover", Delivery.Send.NONE, true));

    @Test
    void theSourcesProposal_becomesItsGrantsOnlyWhenThatProposalIsAccepted() {
        UUID relationship = outbound();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        store.propose(relationship, first, PROPOSED, admin);
        store.propose(relationship, second, PROPOSED, admin);

        assertThat(store.changeAccepted(relationship, first)).as("superseded").isFalse();
        assertThat(store.outbound(relationship).orElseThrow().lends()).isEqualTo(NOW);

        assertThat(store.changeAccepted(relationship, second)).isTrue();
        var accepted = store.outbound(relationship).orElseThrow();
        assertThat(accepted.lends()).isEqualTo(PROPOSED);
        assertThat(accepted.proposal().status()).isEqualTo(ProposalStatus.ACCEPTED);
        assertThat(accepted.proposal().by()).isEqualTo("Peering Admin");
        assertThat(store.changeAccepted(relationship, second)).as("applied once").isFalse();
    }

    @Test
    void aDeclinedProposal_leavesTheSourcesGrants() {
        UUID relationship = outbound();
        UUID change = UUID.randomUUID();
        store.propose(relationship, change, PROPOSED, admin);

        store.changeDeclined(relationship, change);

        var declined = store.outbound(relationship).orElseThrow();
        assertThat(declined.lends()).isEqualTo(NOW);
        assertThat(declined.proposal().status()).isEqualTo(ProposalStatus.DECLINED);
        assertThat(declined.proposal().decidedAt()).isNotNull();
    }

    @Test
    void theTargetDecidesThePendingProposalOnce_andAcceptingMakesItsGrantsTheRelationships() {
        UUID accepted = inbound();
        store.receiveProposal(accepted, UUID.randomUUID(), PROPOSED);

        assertThat(store.decideProposal(accepted, true, admin)).isTrue();
        assertThat(store.decideProposal(accepted, false, admin)).as("decided already").isFalse();
        var relationship = store.inbound(accepted).orElseThrow();
        assertThat(relationship.lends()).isEqualTo(PROPOSED);
        assertThat(relationship.proposal().status()).isEqualTo(ProposalStatus.ACCEPTED);
        assertThat(relationship.proposal().by()).isEqualTo("Peering Admin");

        UUID declined = inbound();
        store.receiveProposal(declined, UUID.randomUUID(), PROPOSED);
        store.decideProposal(declined, false, admin);
        assertThat(store.inbound(declined).orElseThrow().lends()).isEqualTo(NOW);
        assertThat(store.decideProposal(inbound(), true, admin)).as("nothing pending").isFalse();
    }

    @Test
    void whetherTheTargetHoldsCopies_isUnknownUntilItSays_andAnAnswerThatDoesntSayChangesNothing() {
        UUID relationship = outbound();
        assertThat(store.outbound(relationship).orElseThrow().targetHoldsCopies()).isNull();

        store.recordHoldsCopies(relationship, false);
        store.recordHoldsCopies(relationship, null);
        assertThat(store.outbound(relationship).orElseThrow().targetHoldsCopies()).isFalse();
        store.recordHoldsCopies(relationship, true);
        assertThat(store.outbound(relationship).orElseThrow().targetHoldsCopies()).isTrue();
    }

    @Test
    void whatsApplied_isKnownMessageByMessage_outOfSequence_andTheMarkFoldsInWhatsAppliedWithoutAGap() {
        UUID relationship = inbound();
        store.recordApplied(relationship, 1);
        store.recordApplied(relationship, 3); // 2 is held at the source
        store.recordApplied(relationship, 4);

        assertThat(store.appliedAmong(relationship, List.of(1L, 2L, 3L, 4L, 5L))).containsExactlyInAnyOrder(1L, 3L, 4L);
        assertThat(store.inbound(relationship).orElseThrow().lastAppliedSequence()).isEqualTo(1);

        store.recordApplied(relationship, 2);
        assertThat(store.inbound(relationship).orElseThrow().lastAppliedSequence()).as("folded in").isEqualTo(4);
        assertThat(store.appliedAmong(relationship, List.of(2L, 4L, 5L))).containsExactlyInAnyOrder(2L, 4L);
        assertThat(PeeringDatabase.JDBC.sql("SELECT count(*) FROM peering_inbound_applied WHERE inbound_id = :id").param("id", relationship)
                .query(Long.class).single()).as("forgotten once the mark passes").isZero();

        store.recordApplied(relationship, 3);
        assertThat(store.inbound(relationship).orElseThrow().lastAppliedSequence()).as("applied again: nothing changes").isEqualTo(4);
    }

    @Test
    void aLongRunAboveAGap_foldsInPastAPage() {
        UUID relationship = inbound();
        for (long s = 2; s <= 1_200; s++) store.recordApplied(relationship, s);
        store.recordApplied(relationship, 1);
        assertThat(store.inbound(relationship).orElseThrow().lastAppliedSequence()).isEqualTo(1_200);
    }

    @Test
    void aRelationshipsPrivateKey_isASecret_thatGoesWhenTheRelationshipIsFinished() {
        UUID asked = outbound();
        UUID key = store.outbound(asked).orElseThrow().privateKeySecretId();
        assertThat(store.privateKey(store.outbound(asked).orElseThrow())).isEqualTo("private");

        store.finishOutbound(asked);

        assertThat(store.outbound(asked).orElseThrow().privateKeySecretId()).isNull();
        assertThat(PeeringDatabase.JDBC.sql("SELECT count(*) FROM secret WHERE id = :id").param("id", key).query(Integer.class).single())
                .isZero();
        UUID received = inbound();
        assertThat(store.targetPrivateKey(store.inbound(received).orElseThrow())).isEqualTo("private");
        assertThat(TestSecrets.withoutExactlyOneOwner(PeeringDatabase.JDBC)).isEmpty();
    }

    private UUID outbound() {
        UUID id = UUID.randomUUID();
        store.insertOutbound(new PeeringRelationshipStore.NewOutbound(id, "http://warehouse", "warehouse", "private", "public", "fingerprint",
                OutboundStatus.ACCEPTED, admin, true, null, null, NOW));
        return id;
    }

    private UUID inbound() {
        return store.insertInbound(new PeeringRelationshipStore.NewInbound("product", "public", "fingerprint", null, false, "private", "public",
                "fingerprint", NOW));
    }
}
