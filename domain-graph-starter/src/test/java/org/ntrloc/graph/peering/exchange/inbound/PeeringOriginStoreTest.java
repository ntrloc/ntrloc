/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.exchange.PeeringDatabase;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.LentKind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** What's foreign here, as peering stores it for the starter (peering_type_origin, peering_item_origin). */
class PeeringOriginStoreTest {

    private final PeeringOriginStore store = new PeeringOriginStore(PeeringDatabase.JDBC);
    private final JdbcClient jdbcClient = PeeringDatabase.JDBC;

    @Test
    void nothingIsForeignUntilRecorded() {
        UUID itemTypeId = createItemType("Local Thing");
        UUID itemId = UUID.randomUUID();

        assertThat(store.isForeignType(itemTypeId)).isFalse();
        assertThat(store.isProxy(itemId)).isFalse();
        assertThat(store.itemOrigins(List.of(itemId))).isEmpty();
        assertThat(store.itemOrigins(List.of())).isEmpty();
    }

    @Test
    void lentTypeIsReadableBothWays() {
        UUID itemTypeId = createItemType("Product");
        ForeignOrigin origin = new ForeignOrigin("product", UUID.randomUUID());

        store.recordTypeOrigin(itemTypeId, origin);

        assertThat(store.typeOrigin(itemTypeId)).contains(origin);
        assertThat(store.isForeignType(itemTypeId)).isTrue();
        assertThat(store.localTypeId(origin)).contains(itemTypeId);
        assertThat(store.localTypeId(new ForeignOrigin("other-domain", origin.id()))).isEmpty();
    }

    @Test
    void lentTraitIsReadableBothWays_listedWhileInTheSchema_andRemappedWhenLentAgain() {
        UUID traitId = PeeringDatabase.trait("Tagged");
        String source = "relationship-" + UUID.randomUUID();
        ForeignOrigin origin = new ForeignOrigin(source, UUID.randomUUID());

        assertThat(store.traitOrigin(traitId)).isEmpty();
        store.recordTraitOrigin(traitId, origin);

        assertThat(store.traitOrigin(traitId)).contains(origin);
        assertThat(store.localTraitId(origin)).contains(traitId);
        assertThat(store.lentTraitsFrom(source)).containsExactly(traitId);
        assertThat(store.isForeignType(traitId)).isFalse();

        jdbcClient.sql("UPDATE schema_trait SET removal_id = :removal WHERE id = :id").param("removal", UUID.randomUUID()).param("id", traitId).update();
        assertThat(store.lentTraitsFrom(source)).isEmpty();
        UUID again = PeeringDatabase.trait("Tagged");
        store.remapTraitOrigin(origin, again);
        assertThat(store.localTraitId(origin)).contains(again);
    }

    @Test
    void proxyIdIsMappedNotReused() {
        UUID localId = UUID.randomUUID();
        ForeignOrigin origin = new ForeignOrigin("product", UUID.randomUUID());

        store.recordItemOrigin(localId, origin);

        assertThat(store.itemOrigin(localId)).contains(origin);
        assertThat(store.localItemId(origin)).contains(localId);
        assertThat(store.isProxy(origin.id())).isFalse();
    }

    @Test
    void batchedReadReturnsOnlyProxies() {
        UUID proxyA = UUID.randomUUID();
        UUID proxyB = UUID.randomUUID();
        UUID local = UUID.randomUUID();
        ForeignOrigin originA = new ForeignOrigin("product", UUID.randomUUID());
        ForeignOrigin originB = new ForeignOrigin("product", UUID.randomUUID());
        store.recordItemOrigin(proxyA, originA);
        store.recordItemOrigin(proxyB, originB);

        assertThat(store.itemOrigins(List.of(proxyA, proxyB, local))).isEqualTo(Map.of(proxyA, originA, proxyB, originB));
    }

    @Test
    void sameForeignIdFromDifferentDomainsDoesNotCollide() {
        UUID sharedForeignId = UUID.randomUUID();
        UUID fromProduct = UUID.randomUUID();
        UUID fromSupplier = UUID.randomUUID();

        store.recordItemOrigin(fromProduct, new ForeignOrigin("product", sharedForeignId));
        store.recordItemOrigin(fromSupplier, new ForeignOrigin("supplier", sharedForeignId));

        assertThat(store.localItemId(new ForeignOrigin("product", sharedForeignId))).contains(fromProduct);
        assertThat(store.localItemId(new ForeignOrigin("supplier", sharedForeignId))).contains(fromSupplier);
    }

    @Test
    void aForeignItemMapsToOneLocalProxyOnly() {
        ForeignOrigin origin = new ForeignOrigin("product", UUID.randomUUID());
        store.recordItemOrigin(UUID.randomUUID(), origin);

        assertThatThrownBy(() -> store.recordItemOrigin(UUID.randomUUID(), origin))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void forgettingAProxyRemovesItsMapping() {
        UUID localId = UUID.randomUUID();
        ForeignOrigin origin = new ForeignOrigin("product", UUID.randomUUID());
        store.recordItemOrigin(localId, origin);

        store.forgetItemOrigin(localId);
        store.forgetItemOrigin(UUID.randomUUID());

        assertThat(store.isProxy(localId)).isFalse();
        assertThat(store.localItemId(origin)).isEmpty();
    }

    @Test
    void deletingALentTypeTakesItsOriginWithIt() {
        UUID itemTypeId = createItemType("Doomed");
        ForeignOrigin origin = new ForeignOrigin("product", UUID.randomUUID());
        store.recordTypeOrigin(itemTypeId, origin);

        jdbcClient.sql("DELETE FROM schema_item WHERE id = :id").param("id", itemTypeId).update();

        assertThat(store.localTypeId(origin)).isEmpty();
    }

    @Test
    void aLentTypesKindIsRecorded_andChanges() {
        UUID itemTypeId = createItemType("Barcode");
        store.recordTypeOrigin(itemTypeId, new ForeignOrigin("product", UUID.randomUUID()), LentKind.REFERENCED);

        assertThat(store.kind(itemTypeId)).contains(LentKind.REFERENCED);
        assertThat(store.isReferenced(itemTypeId)).isTrue();

        store.setTypeKind(itemTypeId, LentKind.PLACEHOLDER);

        assertThat(store.kind(itemTypeId)).contains(LentKind.PLACEHOLDER);
        assertThat(store.kind(createItemType("Local"))).isEmpty();
    }

    @Test
    void aWithdrawnTypeLentAgain_mapsItsOriginToTheTypeMadeAnew() {
        UUID removed = createItemType("Cover");
        ForeignOrigin origin = new ForeignOrigin("product", UUID.randomUUID());
        store.recordTypeOrigin(removed, origin, LentKind.REFERENCED);
        UUID madeAnew = createItemType("Cover");

        store.remapTypeOrigin(origin, madeAnew, LentKind.PLACEHOLDER);

        assertThat(store.localTypeId(origin)).contains(madeAnew);
        assertThat(store.kind(madeAnew)).contains(LentKind.PLACEHOLDER);
        assertThat(store.isForeignType(removed)).isFalse();
    }

    @Test
    void aSourcesProxiesAndLiveLentTypes() {
        String source = "relationship-" + UUID.randomUUID();
        UUID live = createItemType("Live");
        UUID removed = createItemType("Removed");
        store.recordTypeOrigin(live, new ForeignOrigin(source, UUID.randomUUID()));
        store.recordTypeOrigin(removed, new ForeignOrigin(source, UUID.randomUUID()));
        jdbcClient.sql("UPDATE schema_item SET removal_id = :removal WHERE id = :id").param("removal", UUID.randomUUID()).param("id", removed).update();
        UUID proxy = UUID.randomUUID();
        store.recordItemOrigin(proxy, new ForeignOrigin(source, UUID.randomUUID()));
        store.recordItemOrigin(UUID.randomUUID(), new ForeignOrigin("elsewhere-" + UUID.randomUUID(), UUID.randomUUID()));

        assertThat(store.lentTypesFrom(source)).containsExactly(live);
        assertThat(store.proxiesFrom(source)).containsExactly(proxy);
        assertThat(store.isForeignType(removed)).as("still known as lent once removed").isTrue();
    }

    private UUID createItemType(String name) {
        return PeeringDatabase.itemType(name);
    }
}
