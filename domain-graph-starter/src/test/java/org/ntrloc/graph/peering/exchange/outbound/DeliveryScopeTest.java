/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

// What goes and what waits (docs/ntrloc-operational-problems-design.md §3.6, core repo): a message the target hasn't
// applied holds up only what depends on it, and within a batch each message names the earlier ones it depends on.
class DeliveryScopeTest {

    private final DeliveryScope scope = new DeliveryScope(JsonMapper.builder().build());
    private final Instant now = Instant.now();
    private final UUID book = UUID.randomUUID();
    private final UUID film = UUID.randomUUID();
    private final UUID dune = UUID.randomUUID();
    private final UUID emma = UUID.randomUUID();
    private final UUID alien = UUID.randomUUID();

    private static PeeringOutboxStore.Pending message(Delivery.Kind kind, UUID type, UUID item, String payload, Instant nextAttemptAt) {
        return new PeeringOutboxStore.Pending(UUID.randomUUID(), null, kind, type, item, payload, nextAttemptAt == null ? 0 : 1, nextAttemptAt);
    }

    private static PeeringOutboxStore.Pending message(Delivery.Kind kind, UUID type, UUID item) {
        return message(kind, type, item, null, null);
    }

    private List<PeeringOutboxStore.Pending> chosen(List<PeeringOutboxStore.Pending> queued, int limit) {
        return scope.choose(queued, now, limit).stream().map(DeliveryScope.Chosen::message).toList();
    }

    @Test
    void anItemWaitingToGoAgain_holdsUpItsOwnLaterMessages_notOtherItems() {
        var duneCreated = message(Delivery.Kind.ITEM_COPIED, book, dune, null, now.plusSeconds(30));
        var emmaCreated = message(Delivery.Kind.ITEM_COPIED, book, emma);
        var duneUpdated = message(Delivery.Kind.ITEM_UPDATED, book, dune);
        var emmaUpdated = message(Delivery.Kind.ITEM_UPDATED, book, emma);

        assertThat(chosen(List.of(duneCreated, emmaCreated, duneUpdated, emmaUpdated), 100)).containsExactly(emmaCreated, emmaUpdated);
    }

    // So the other end's removal can't overtake the link, which would then fail for ever (DeliveryScope's comment).
    @Test
    void aLinkWaitingForOneEnd_holdsUpTheOtherEndsLaterMessages() {
        var duneCreated = message(Delivery.Kind.ITEM_COPIED, book, dune, null, now.plusSeconds(30));
        var emmaCreated = message(Delivery.Kind.ITEM_COPIED, book, emma);
        var duneUpdated = message(Delivery.Kind.ITEM_UPDATED, book, dune);
        var linked = message(Delivery.Kind.LINK_MADE, UUID.randomUUID(), UUID.randomUUID(),
                "{\"itemA\":\"%s\",\"perspectiveA\":\"a\",\"itemB\":\"%s\",\"perspectiveB\":\"b\"}".formatted(emma, dune), null);
        var emmaUpdated = message(Delivery.Kind.ITEM_UPDATED, book, emma);

        assertThat(chosen(List.of(duneCreated, emmaCreated, duneUpdated, linked, emmaUpdated), 100)).containsExactly(emmaCreated);
    }

    @Test
    void aTypeWaitingToGoAgain_holdsUpItsItems_notAnotherTypes() {
        var bookLent = message(Delivery.Kind.TYPE_MATERIALIZED, book, null, null, now.plusSeconds(30));
        var filmLent = message(Delivery.Kind.TYPE_MATERIALIZED, film, null);
        var duneCopied = message(Delivery.Kind.ITEM_COPIED, book, dune);
        var alienCopied = message(Delivery.Kind.ITEM_COPIED, film, alien);

        assertThat(chosen(List.of(bookLent, filmLent, duneCopied, alienCopied), 100)).containsExactly(filmLent, alienCopied);
    }

    @Test
    void oneWhoseTimeHasCome_goesAgain() {
        var duneCreated = message(Delivery.Kind.ITEM_COPIED, book, dune, null, now.minusSeconds(1));
        var duneUpdated = message(Delivery.Kind.ITEM_UPDATED, book, dune);

        assertThat(chosen(List.of(duneCreated, duneUpdated), 100)).containsExactly(duneCreated, duneUpdated);
    }

    @Test
    void inABatch_eachNamesTheEarlierOnesItDependsOn() {
        var bookLent = message(Delivery.Kind.TYPE_MATERIALIZED, book, null);
        var duneCopied = message(Delivery.Kind.ITEM_COPIED, book, dune);
        var emmaCopied = message(Delivery.Kind.ITEM_COPIED, book, emma);
        var duneUpdated = message(Delivery.Kind.ITEM_UPDATED, book, dune);

        var chosen = scope.choose(List.of(bookLent, duneCopied, emmaCopied, duneUpdated), now, 100);

        assertThat(chosen).extracting(DeliveryScope.Chosen::after).containsExactly(
                java.util.Set.of(), java.util.Set.of(bookLent.id()), java.util.Set.of(bookLent.id()), java.util.Set.of(bookLent.id(), duneCopied.id()));
    }

    // A file link waits for its file's bytes, holding up its item's later changes, nothing else (§3.7).
    @Test
    void aFileLinkWaitsForItsBytes() {
        UUID picture = UUID.randomUUID();
        var duneCopied = message(Delivery.Kind.ITEM_COPIED, book, dune);
        var pictured = message(Delivery.Kind.BINARY_LINKED, book, UUID.randomUUID(),
                "{\"itemId\":\"%s\",\"perspectiveId\":\"%s\",\"binaryId\":\"%s\"}".formatted(dune, UUID.randomUUID(), picture), null);
        var duneUpdated = message(Delivery.Kind.ITEM_UPDATED, book, dune);
        var emmaCopied = message(Delivery.Kind.ITEM_COPIED, book, emma);

        assertThat(scope.choose(List.of(duneCopied, pictured, duneUpdated, emmaCopied), now, 100, java.util.Set.of(picture)))
                .extracting(DeliveryScope.Chosen::message).containsExactly(duneCopied, emmaCopied);
        assertThat(scope.choose(List.of(duneCopied, pictured, duneUpdated, emmaCopied), now, 100, java.util.Set.of()))
                .extracting(DeliveryScope.Chosen::message).containsExactly(duneCopied, pictured, duneUpdated, emmaCopied);
    }

    // A copy's ITEM_SETTLED goes only once its group has (§3.7): its file link, waiting for its bytes, and a derivation
    // of the group's file; another item's changes don't wait.
    @Test
    void anItemSettlesOnlyOnceItsGroupHasGone() {
        UUID picture = UUID.randomUUID(), thumbnail = UUID.randomUUID();
        var duneCopied = message(Delivery.Kind.ITEM_COPIED, book, dune, PeeringOutboxStore.ARRIVING, null);
        var pictured = message(Delivery.Kind.BINARY_LINKED, book, UUID.randomUUID(),
                "{\"itemId\":\"%s\",\"perspectiveId\":\"%s\",\"binaryId\":\"%s\"}".formatted(dune, UUID.randomUUID(), picture), null);
        var derived = message(Delivery.Kind.DERIVED_LINKED, book, UUID.randomUUID(),
                "{\"binaryA\":\"%s\",\"binaryB\":\"%s\"}".formatted(picture, thumbnail), null);
        var duneSettled = message(Delivery.Kind.ITEM_SETTLED, book, dune, "{\"binaries\":[\"%s\"]}".formatted(picture), null);
        var emmaCopied = message(Delivery.Kind.ITEM_COPIED, book, emma, PeeringOutboxStore.ARRIVING, null);
        var queued = List.of(duneCopied, pictured, derived, duneSettled, emmaCopied);

        assertThat(scope.choose(queued, now, 100, java.util.Set.of(picture))).extracting(DeliveryScope.Chosen::message)
                .as("the picture's bytes haven't gone").containsExactly(duneCopied, emmaCopied);
        assertThat(scope.choose(queued, now, 100, java.util.Set.of(thumbnail))).extracting(DeliveryScope.Chosen::message)
                .as("the thumbnail's haven't").containsExactly(duneCopied, pictured, emmaCopied);
        assertThat(scope.choose(queued, now, 100, java.util.Set.of())).extracting(DeliveryScope.Chosen::message)
                .containsExactly(duneCopied, pictured, derived, duneSettled, emmaCopied);
    }

    @Test
    void aBatchStopsAtItsLimit() {
        assertThat(chosen(List.of(message(Delivery.Kind.ITEM_COPIED, book, dune), message(Delivery.Kind.ITEM_COPIED, book, emma)), 1)).hasSize(1);
    }
}
