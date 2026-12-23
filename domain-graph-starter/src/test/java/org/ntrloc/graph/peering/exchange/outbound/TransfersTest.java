/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;

// How many transfers go at once (docs/ntrloc-operational-problems-design.md §3.7, core repo).
class TransfersTest {

    private final UUID warehouse = UUID.randomUUID();
    private final UUID shop = UUID.randomUUID();

    @Test
    void atMostSoManyOverall_andSoManyToOnePeer() {
        Transfers transfers = new Transfers(3, 2, 10);
        assertThat(transfers.take(warehouse)).isTrue();
        assertThat(transfers.take(warehouse)).isTrue();
        assertThat(transfers.take(warehouse)).as("its own limit").isFalse();
        assertThat(transfers.take(shop)).isTrue();
        assertThat(transfers.take(shop)).as("the overall limit").isFalse();

        assertThat(transfers.release(warehouse, false)).as("someone was turned away: offer the slot again").isTrue();
        assertThat(transfers.take(shop)).isTrue();
        assertThat(transfers.release(shop, false)).as("nobody turned away since").isFalse();
    }

    @Test
    void oneSlotPerPeer_isKeptFromLargeFiles() {
        Transfers transfers = new Transfers(16, 4, 10);
        for (int i = 0; i < 3; i++) {
            assertThat(transfers.mayTakeLarge(warehouse)).isTrue();
            transfers.take(warehouse);
            transfers.large(warehouse);
        }
        assertThat(transfers.mayTakeLarge(warehouse)).as("the last slot is for small files and changes").isFalse();
        assertThat(transfers.take(warehouse)).isTrue();
        transfers.release(warehouse, true);
        assertThat(transfers.mayTakeLarge(warehouse)).isTrue();
    }
}
