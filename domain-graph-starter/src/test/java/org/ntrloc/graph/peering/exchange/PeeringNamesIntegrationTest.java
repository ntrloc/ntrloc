/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.ntrloc.graph.peering.exchange.PeeringDomain.Lend.placeholders;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * Two peering domains changing what they call themselves and where they're reached, with a relationship open: each
 * tells the other in the status checks that go between them (Delivery.Identity), so neither loses the other. Domains of
 * their own, since they're renamed here.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Peering names and URLs")
class PeeringNamesIntegrationTest {

    private static final Duration HEARD = Duration.ofSeconds(20);

    private PeeringDomain source;
    private PeeringDomain target;

    @BeforeAll
    void startDomains() {
        source = PeeringDomain.start("north");
        target = PeeringDomain.start("south");
    }

    @AfterAll
    void stopDomains() {
        if (target != null) target.close();
        if (source != null) source.close();
    }

    @Test
    @DisplayName("each side hears the other's name and URL as they are, once it's checked")
    void eachSideHearsTheOther() {
        UUID id = accepted();

        assertThat(source.outbound(id)).containsEntry("targetName", "south").containsEntry("upToDate", true);
        assertThat(target.inbound(id)).containsEntry("requesterName", "north").containsEntry("sourceUrl", source.url())
                .containsEntry("upToDate", true);
    }

    // The source checks every open relationship at once after a change, so its targets hear it without waiting.
    @Test
    @DisplayName("a source's new name and URL reach its target at once")
    void aSourcesNewNameReachesItsTarget() {
        UUID id = accepted();
        String moved = "http://127.0.0.1:" + source.port();

        source.put("/api/admin/peering/self", Map.of("name", "North depot", "url", moved)).ok();

        await().atMost(HEARD).until(() -> "North depot".equals(target.inbound(id).get("requesterName")));
        assertThat(target.inbound(id)).containsEntry("sourceUrl", moved);
        await().atMost(HEARD).until(() -> Boolean.TRUE.equals(source.outbound(id).get("upToDate")));
        source.put("/api/admin/peering/self", Map.of("name", "north", "url", source.url())).ok();
    }

    // A target is never the one to call: its source hears it at its next check, and from then on reaches it there.
    @Test
    @DisplayName("a target's new name and URL reach its source at the source's next check, and the source reaches it there")
    void aTargetsNewNameReachesItsSource() {
        UUID id = accepted();
        String moved = "http://127.0.0.1:" + target.port();

        target.put("/api/admin/peering/self", Map.of("name", "South depot", "url", moved)).ok();
        assertThat(target.inbound(id)).as("not heard until the source checks").containsEntry("upToDate", false);

        assertThat(source.check(id)).containsEntry("targetName", "South depot").containsEntry("targetUrl", moved).containsEntry("status", "ACCEPTED");
        assertThat(target.inbound(id)).containsEntry("upToDate", true);
        assertThat(source.check(id)).as("reached at the new URL").containsEntry("lastCheckError", null);
        target.put("/api/admin/peering/self", Map.of("name", "south", "url", target.url())).ok();
        source.check(id);
    }

    @Test
    @DisplayName("while a relationship is open, neither side's name and URL can be removed")
    void notRemovedWhileOpen() {
        accepted();

        assertThat(source.delete("/api/admin/peering/self").status()).isEqualTo(409);
        assertThat(target.delete("/api/admin/peering/self").status()).isEqualTo(409);
    }

    // For a target that moved before its source could hear it say so: its admin sets where it's reached by hand.
    @Test
    @DisplayName("a target that can't be reached any more can be given its URL by hand")
    void aTargetsUrlCanBeSetByHand() {
        UUID id = accepted();

        source.put("/api/admin/peering/outbound/" + id + "/url", Map.of("url", "http://localhost:1")).ok();
        assertThat(source.check(id).get("lastCheckError")).as("not there").isNotNull();

        Map<String, Object> back = source.put("/api/admin/peering/outbound/" + id + "/url", Map.of("url", target.url())).ok();
        assertThat(back).containsEntry("targetUrl", target.url()).containsEntry("lastCheckError", null);
    }

    private UUID accepted() {
        String book = "Book-" + UUID.randomUUID().toString().substring(0, 8);
        source.itemType(book, "title");
        UUID id = UUID.fromString((String) source.request(target, placeholders(book)).ok().get("relationshipId"));
        target.post("/api/admin/peering/inbound/" + id + "/accept", null).ok();
        assertThat(source.check(id)).containsEntry("status", "ACCEPTED");
        return id;
    }
}
