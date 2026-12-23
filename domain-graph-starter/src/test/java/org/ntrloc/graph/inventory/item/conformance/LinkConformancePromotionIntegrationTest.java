/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.ntrloc.graph.runtime.background.BackgroundWorker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkEndpoint;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkUpdateEntry;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// Link promotion (docs/ntrloc-schema-evolution-plan.md step 4.2, decision 24): when a link type gets a new revision,
// its links whose values already meet it move up in the background, without being written to; the rest stay.
// Operations shows a pass while it runs. Product and Contributor, linked; a role becomes required.
class LinkConformancePromotionIntegrationTest extends AbstractIntegrationTest {

    private static final Duration PASS = Duration.ofSeconds(30);

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private LinkConformanceRegister conformance;

    @Autowired
    private LinkConformancePromotions promotions;

    @Autowired
    private BackgroundWorker worker;

    @Autowired
    private UserStore userStore;

    private UUID productType;
    private UUID contributorType;
    private UUID linkType;
    private UUID contributors;
    private UUID products;
    private UUID role;

    @BeforeEach
    void productsAndContributors_withAnOptionalRole() {
        String product = "Product " + UUID.randomUUID();
        String contributor = "Contributor " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(product, "d", List.of(), null, false, null),
                new CreateItemDefinitionMutation(contributor, "d", List.of(), null, false, null)));
        productType = typeId(product);
        contributorType = typeId(contributor);
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(new CreatePropertyDefinitionMutation(
                "role", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)), List.of(
                new CreatePerspectiveDefinitionMutation(productType, "contributors", "d", 0, null),
                new CreatePerspectiveDefinitionMutation(contributorType, "products", "d", 0, null)), List.of())));
        var perspective = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(productType)).findFirst().orElseThrow()
                .links().get("contributors").getFirst();
        linkType = perspective.linkId();
        contributors = perspective.id();
        products = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(contributorType)).findFirst().orElseThrow()
                .links().get("products").getFirst().id();
        role = schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(linkType)).findFirst().orElseThrow()
                .properties().getFirst().id();
    }

    @AfterEach
    void workerRunning() {
        worker.start();
        await().atMost(PASS).until(() -> passOfType().isEmpty());
    }

    @Test
    void linksThatAlreadyMeetANewRevision_arePromoted_andTheRestStay() {
        UUID withRole = link(Map.of(role, "author"));
        UUID withoutRole = link(Map.of());

        requireRole();

        await().atMost(PASS).until(() -> revision(withRole) == 2);
        await().atMost(PASS).until(() -> passOfType().isEmpty());
        assertThat(revision(withoutRole)).isEqualTo(1);
    }

    @Test
    void whileAPassIsUnderWay_operationsListsIt() {
        link(Map.of(role, "author"));
        link(Map.of());
        worker.stop();

        requireRole();

        assertThat(passOfType()).hasValueSatisfying(pass -> {
            assertThat(pass.toRevision()).isEqualTo(2);
            assertThat(pass.linksLeft()).isEqualTo(2);
            assertThat(pass.linksChecked()).isZero();
            assertThat(pass.linkTypeName()).contains(".contributors").contains(".products");
        });
    }

    // Writes judged before revision 2 existed concluded revision 1, and post after promotion moved the link to 2. As
    // each posts it's judged again: one that keeps the role isn't put back to 1; one that clears it is.
    @Test
    void aWriteJudgedBeforeARevision_thatPostsAfterAPromotion_doesntPutTheLinkBack() {
        UUID link = link(Map.of(role, "author"));
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkUpdateEntry(link, Map.of(role, "editor"))), txn, root(), OffsetDateTime.now());

        requireRole();
        await().atMost(PASS).until(() -> revision(link) == 2);
        coordinator.commit(txn, UUID.randomUUID());

        assertThat(revision(link)).isEqualTo(2);
    }

    @Test
    void aWriteJudgedBeforeARevision_thatPostsAfterAPromotion_endsWhereItsValuesPutIt() {
        UUID link = link(Map.of(role, "author"));
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkUpdateEntry(link, Collections.singletonMap(role, null))), txn, root(), OffsetDateTime.now());

        requireRole();
        await().atMost(PASS).until(() -> revision(link) == 2);
        coordinator.commit(txn, UUID.randomUUID());

        assertThat(revision(link)).isEqualTo(1);
    }

    // --- Helpers ---

    private void requireRole() {
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(role, "role", "d", PropertyCardinality.SINGLE,
                PropertyUsage.REQUIRED, false)));
    }

    // A link between a new product and a new contributor.
    private UUID link(Map<UUID, Object> properties) {
        UUID product = UUID.randomUUID();
        UUID contributor = UUID.randomUUID();
        UUID link = UUID.randomUUID();
        List<LedgerEntry> entries = List.of(new ItemCreateEntry(product, productType, Map.of(), Map.of(), Set.of()),
                new ItemCreateEntry(contributor, contributorType, Map.of(), Map.of(), Set.of()),
                new ItemLinkCreateEntry(link, linkType, new ItemLinkEndpoint(contributors, product), new ItemLinkEndpoint(products, contributor), properties));
        UUID txn = UUID.randomUUID();
        coordinator.prepare(entries, txn, root(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return link;
    }

    private UUID root() {
        return userStore.findUserByEmail("root@example.com").orElseThrow().id();
    }

    private int revision(UUID link) {
        return conformance.current(link).orElseThrow().revision();
    }

    private UUID typeId(String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow().id();
    }

    private Optional<LinkConformancePromotionStore.Pass> passOfType() {
        return promotions.passes().stream().filter(p -> p.linkTypeId().equals(linkType)).findFirst();
    }
}
