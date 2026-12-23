/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.PeeringDatabase;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

// What this domain has refused from a source, one refusal per thing it's about (operational problems §3.9).
class InboundRefusalStoreTest {

    private final PeeringRelationshipStore store = new PeeringRelationshipStore(PeeringDatabase.JDBC, PeeringDatabase.SECRETS);
    private final InboundRefusalStore refusals = new InboundRefusalStore(PeeringDatabase.JDBC);

    @Test
    void aRefusal_isReplacedByAnotherAboutTheSameThing_andRemovedOnce() {
        UUID relationship = inbound(), item = UUID.randomUUID(), type = UUID.randomUUID();

        assertThat(refusals.save(relationship, item, InboundRefusalStore.Level.ITEM, type, "Book", Delivery.Reason.NOT_VALID, "title is too short")).isTrue();
        assertThat(refusals.save(relationship, item, InboundRefusalStore.Level.ITEM, type, "Book", Delivery.Reason.NOT_VALID, "title is too short"))
                .as("the same again changes nothing").isFalse();
        assertThat(refusals.save(relationship, item, InboundRefusalStore.Level.ITEM, type, "Book", Delivery.Reason.NOT_VALID, "title is missing")).isTrue();

        assertThat(refusals.all()).filteredOn(r -> r.relationshipId().equals(relationship))
                .extracting(InboundRefusalStore.Refusal::about, InboundRefusalStore.Refusal::text)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(item, "title is missing"));

        assertThat(refusals.remove(relationship, item)).isTrue();
        assertThat(refusals.remove(relationship, item)).as("already gone").isFalse();
    }

    private UUID inbound() {
        return store.insertInbound(new PeeringRelationshipStore.NewInbound("product", "public", "fingerprint", null, false, "private", "public",
                "fingerprint", List.of()));
    }
}
