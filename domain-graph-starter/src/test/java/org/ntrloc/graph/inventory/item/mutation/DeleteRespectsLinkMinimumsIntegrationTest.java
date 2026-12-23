/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Deleting an item takes its links with it, so an item on the other end left below its minimum blocks the
// delete -- unless the same request deletes or relinks it (docs/ntrloc-roles-plan.md B.5; notes §40.4). The
// data model is a floor nobody passes, admins included. A delete is recorded as a final ledger entry for the
// item and one for each link it took with it.
class DeleteRespectsLinkMinimumsIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private RegisterStoreReader registerStore;

    @Autowired
    private UserStore userStore;

    @Autowired
    private JdbcClient jdbc;

    private String cover;
    private String product;
    private NtrlocPrincipal admin;
    private UUID productId;
    private UUID otherProductId;
    private UUID coverId;
    private UUID linkId;

    @BeforeEach
    void aProductWithItsCover() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        cover = "DelCover" + suffix;
        product = "DelProduct" + suffix;
        schemaService.applyMutations(List.of(
                new CreateItemDefinitionMutation(cover, "d", List.of(), null, false, null),
                new CreateItemDefinitionMutation(product, "d", List.of(), null, false, null)));
        UUID coverType = typeId(cover);
        UUID productType = typeId(product);
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(coverType, "product", "d", 1, 1),
                new CreatePerspectiveDefinitionMutation(productType, "cover", "d", 0, 1)))));
        var user = userStore.createUser("Admin", "drlm-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), "Admin", user.email(), Set.of(), true);

        productId = create(product);
        otherProductId = create(product);
        var created = processor.process(new MutationRequest(List.of(new ItemCreateMutation("c", cover, Map.of())), List.of(
                new ItemLinkCreateMutation(new NewItemReference("c"), "product", new ExistingItemReference(productId), Map.of()))), admin);
        coverId = created.items().getFirst().itemId();
        linkId = created.itemLinks().getFirst().linkId();
    }

    private UUID typeId(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow().id();
    }

    private UUID create(String typeName) {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), admin)
                .items().getFirst().itemId();
    }

    private MutationResponse process(List<ItemMutation> items, List<ItemLinkMutation> links) {
        return processor.process(new MutationRequest(items, links), admin);
    }

    @Test
    void deletingTheProduct_alone_isRefused_becauseItsCoverWouldHaveNone() {
        assertThatThrownBy(() -> process(List.of(new ItemDeleteMutation(productId)), List.of()))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0]") && err.message().contains("'product' requires a minimum of 1")));

        assertThat(registerStore.findItemTypeId(productId)).isPresent();
    }

    @Test
    void deletingTheCoverInTheSameRequest_resolvesIt() {
        process(List.of(new ItemDeleteMutation(productId), new ItemDeleteMutation(coverId)), List.of());

        assertThat(registerStore.findItemTypeId(productId)).isEmpty();
        assertThat(registerStore.findItemTypeId(coverId)).isEmpty();
    }

    @Test
    void relinkingTheCoverInTheSameRequest_resolvesItToo() {
        process(List.of(new ItemDeleteMutation(productId)), List.of(new ItemLinkCreateMutation(
                new ExistingItemReference(coverId), "product", new ExistingItemReference(otherProductId), Map.of())));

        assertThat(registerStore.findItemTypeId(productId)).isEmpty();
        assertThat(registerStore.findLinksForItem(coverId)).extracting(RegisterStoreReader.RegisterLinkedItem::connectedItemId)
                .containsExactly(otherProductId);
    }

    @Test
    void aDelete_isAFinalLedgerEntry_plusOneForEachLinkItTook() {
        process(List.of(new ItemDeleteMutation(coverId)), List.of()); // a Product may have no cover

        assertThat(entryTypes(coverId)).last().isEqualTo("ITEM_DELETE");
        assertThat(entryTypes(linkId)).last().isEqualTo("ITEM_LINK_DELETE");
        assertThat(registerStore.findLinksForItem(productId)).isEmpty();
    }

    private List<String> entryTypes(UUID targetId) {
        return jdbc.sql("SELECT entry_type FROM ledger_entry WHERE target_id = :id ORDER BY sequence_number")
                .param("id", targetId).query(String.class).list();
    }
}
