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
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.OutboundStatus;

// Files' bytes as units of their own (docs/ntrloc-operational-problems-design.md §3.7, core repo).
class PeeringContentOutboxStoreTest {

    private final PeeringContentOutboxStore content = new PeeringContentOutboxStore(PeeringDatabase.JDBC);
    private final PeeringRelationshipStore store = new PeeringRelationshipStore(PeeringDatabase.JDBC, PeeringDatabase.SECRETS);
    private final UUID type = UUID.randomUUID();
    private UUID relationship;

    @BeforeEach
    void setUp() {
        relationship = UUID.randomUUID();
        store.insertOutbound(new PeeringRelationshipStore.NewOutbound(relationship, "http://warehouse", "warehouse", "private", "public",
                "fingerprint", OutboundStatus.ACCEPTED, PeeringDatabase.user(), true, null, null, List.of()));
    }

    @Test
    void eachFileIsQueuedOnce_andClaimedByOneSenderAtATime_inOrder() {
        UUID picture = UUID.randomUUID(), video = UUID.randomUUID();
        content.enqueue(relationship, picture, type, null);
        content.enqueue(relationship, video, type, null);
        content.enqueue(relationship, picture, type, null);
        assertThat(content.unsent(relationship)).containsExactlyInAnyOrder(picture, video);

        var first = content.claim(relationship, false, 10).orElseThrow();
        var second = content.claim(relationship, false, 10).orElseThrow();
        assertThat(List.of(first.binaryId(), second.binaryId())).containsExactly(picture, video);
        assertThat(content.claim(relationship, false, 10)).as("both claimed").isEmpty();

        content.sent(first.id());
        content.release(second.id());
        assertThat(content.unsent(relationship)).containsExactly(video);
        assertThat(content.claim(relationship, false, 10)).map(PeeringContentOutboxStore.Unit::binaryId).contains(video);
    }

    @Test
    void aFileRefusedDefinitely_isHeldUntilTriedAgain_andOneFailing_waitsItsTime() {
        UUID mismatched = UUID.randomUUID(), timedOut = UUID.randomUUID();
        content.enqueue(relationship, mismatched, type, null);
        content.enqueue(relationship, timedOut, type, null);
        var a = content.claim(relationship, false, 10).orElseThrow();
        var b = content.claim(relationship, false, 10).orElseThrow();
        content.refused(a.id(), Delivery.Reason.CONTENT_MISMATCH, "didn't match", null);
        content.refused(b.id(), Delivery.Reason.FAILED, "timed out", java.time.Instant.now().plusSeconds(3600));

        assertThat(content.claim(relationship, false, 10)).isEmpty();
        assertThat(content.refused()).filteredOn(r -> r.relationshipId().equals(relationship)).extracting(PeeringOutboxStore.Refused::reason)
                .containsExactly(Delivery.Reason.CONTENT_MISMATCH, Delivery.Reason.FAILED);

        content.retry(List.of(a.id()));
        assertThat(content.claim(relationship, false, 10)).map(PeeringContentOutboxStore.Unit::binaryId).contains(mismatched);
    }

    // Only files the register knows have a length and an original; others count as small. A rendition and its original
    // are exercised with real binaries in the copies module's tests and live.
    @Test
    void whenOnlySmallFilesHaveASlot_onlyTheyAreClaimed() {
        UUID unknownLength = UUID.randomUUID();
        content.enqueue(relationship, unknownLength, type, null);
        assertThat(content.claim(relationship, true, 1)).as("length 0 is small").isPresent();
        PeeringDatabase.JDBC.sql("UPDATE peering_content_outbox SET length = 50, claimed_until = NULL WHERE relationship_id = :id")
                .param("id", relationship).update();
        assertThat(content.claim(relationship, true, 10)).as("50 bytes isn't below 10").isEmpty();
        assertThat(content.claim(relationship, false, 10)).isPresent();
    }

    @Test
    void aRendition_waitsForItsOriginalsBytes() {
        UUID original = UUID.randomUUID(), rendition = UUID.randomUUID();
        content.enqueue(relationship, rendition, type, null);
        content.enqueue(relationship, original, type, null);
        PeeringDatabase.JDBC.sql("UPDATE peering_content_outbox SET made_from = :original WHERE binary_id = :rendition")
                .param("original", original).param("rendition", rendition).update();

        var first = content.claim(relationship, false, 10).orElseThrow();
        assertThat(first.binaryId()).as("queued first, but waits for its original").isEqualTo(original);
        assertThat(content.claim(relationship, false, 10)).as("its original is still on its way").isEmpty();
        content.sent(first.id());
        assertThat(content.claim(relationship, false, 10)).map(PeeringContentOutboxStore.Unit::binaryId).contains(rendition);
    }
}
