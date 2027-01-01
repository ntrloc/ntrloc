/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering;

import org.ntrloc.graph.peering.exchange.inbound.ProxyReceiver;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.projection.ItemReadService;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.LinkProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedProxy;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Proxies resolved on demand: a projection asks the installed ProxyResolver for its proxies' data, once per source,
 * wherever they sit in it, and resolves as far as it can when a source can't answer. Admin only, for now.
 */
class ProxyProjectionIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ItemReadService reads;

    @Autowired
    private ProxyReceiver receiver;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private UserStore userStore;

    @Autowired
    private StubProxyResolver resolver;

    private NtrlocPrincipal admin;
    private String source;
    private String productType;
    private UUID productTypeId;
    private String shelfType;
    private String coverType;
    private UUID coverTypeId;
    private UUID productOrigin, coverOrigin;
    private static final String HOLDS = "holds";
    private static final String COVER = "cover";

    @BeforeEach
    void setUp() {
        var user = userStore.createUser("Projection Admin", "proxy-projection-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        source = "source-" + UUID.randomUUID();

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        productType = "Product-" + suffix;
        shelfType = "Shelf-" + suffix;
        productOrigin = UUID.randomUUID();
        coverOrigin = UUID.randomUUID();
        productTypeId = receiver.receiveLentType(new ForeignOrigin(source, productOrigin),
                new CreateItemDefinitionMutation(productType, "lent", List.of(
                        new CreatePropertyDefinitionMutation("name", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                        new CreatePropertyDefinitionMutation("sku", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                        null, false, null));
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(shelfType, "local", List.of(), null, false, null)));
        UUID shelfTypeId = schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(shelfType)).findFirst().orElseThrow().id();
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(shelfTypeId, HOLDS, "d", 0, null),
                new CreatePerspectiveDefinitionMutation(productTypeId, "heldOn", "d", 0, null)))));
        coverType = "Cover-" + suffix;
        coverTypeId = receiver.receiveLentType(new ForeignOrigin(source, coverOrigin),
                new CreateItemDefinitionMutation(coverType, "referenced", List.of(
                        new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                        null, false, null), LentKind.REFERENCED);
        receiver.receiveLentLinkType(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(productTypeId, COVER, "d", 0, null),
                new CreatePerspectiveDefinitionMutation(coverTypeId, "coverOf", "d", 0, null))));
    }

    @Test
    void aLentLink_isFollowedAtTheSource_andItsItemsMarkedReached() {
        UUID originId = UUID.randomUUID(), coverId = UUID.randomUUID(), linkId = UUID.randomUUID();
        UUID proxy = receiver.receive(new ForeignOrigin(source, originId), productTypeId, Map.of(), admin);
        resolver.answer(source, originId, new ProxyResolver.ResolvedItem(Map.of("name", "Widget"), "Widget", Map.of(COVER, List.of(
                new ProxyResolver.ResolvedLink(linkId, new ProxyResolver.ReachedItem(coverId, coverType, Map.of("title", "Widget cover"), "Widget cover"))))));
        UUID shelf = processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, shelfType, Map.of())), List.of()), admin)
                .items().getFirst().itemId();
        processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(new ExistingItemReference(shelf), HOLDS, new ExistingItemReference(proxy), Map.of()))), admin);

        ProjectedItem projected = reads.project(new ItemProjectionSpec(shelfType, shelf,
                Map.of(HOLDS, new LinkProjectionSpec(Map.of(COVER, new LinkProjectionSpec(null), "heldOn", new LinkProjectionSpec(null))))),
                "http://binary", admin).orElseThrow();

        assertThat(resolver.lastLinks(source)).containsExactly(COVER); // heldOn leads to a local type: projected here
        ProjectedItem product = projected.links().get(HOLDS).getFirst().item();
        assertThat(product.displayLabel()).isEqualTo("Widget");
        assertThat(product.links().get("heldOn")).extracting(link -> link.item().itemId()).containsExactly(shelf);
        assertThat(product.links().get(COVER)).singleElement().satisfies(link -> {
            assertThat(link.linkId()).isEqualTo(linkId);
            assertThat(link.item().itemId()).isEqualTo(coverId);
            assertThat(link.item().itemType()).isEqualTo(coverType);
            assertThat(link.item().properties()).containsEntry("title", "Widget cover");
            assertThat(link.item().proxy()).isEqualTo(ProjectedProxy.REACHED);
        });
    }

    @Test
    void anItemOfAReferencedType_readOnItsOwn_isAskedOfItsSource() {
        UUID coverId = UUID.randomUUID();
        resolver.reachable(source, new ProxyResolver.ReachedItem(coverId, coverType, Map.of("title", "Widget cover"), "Widget cover"));

        ProjectedItem cover = reads.project(new ItemProjectionSpec(coverType, coverId), "http://binary", admin).orElseThrow();

        assertThat(cover.itemId()).isEqualTo(coverId);
        assertThat(cover.properties()).containsEntry("title", "Widget cover");
        assertThat(cover.displayLabel()).isEqualTo("Widget cover");
        assertThat(cover.proxy()).isEqualTo(ProjectedProxy.REACHED);
    }

    @Test
    void proxiesAndReachedItems_carryTheDisplayBinaryTheirSourceSent() {
        var image = new org.ntrloc.graph.inventory.item.projection.lang.DisplayBinary("b1", "image/png", "/api/peering/binaries/x/b1");
        UUID originId = UUID.randomUUID(), coverId = UUID.randomUUID();
        UUID proxy = receiver.receive(new ForeignOrigin(source, originId), productTypeId, Map.of(), admin);
        resolver.answer(source, originId, new ProxyResolver.ResolvedItem(Map.of("name", "Widget"), "Widget", Map.of(COVER, List.of(
                new ProxyResolver.ResolvedLink(UUID.randomUUID(), new ProxyResolver.ReachedItem(coverId, coverType, Map.of(), "Cover", image)))),
                image));
        resolver.reachable(source, new ProxyResolver.ReachedItem(coverId, coverType, Map.of(), "Cover", image));

        ProjectedItem product = reads.project(new ItemProjectionSpec(productType, proxy, Map.of(COVER, new LinkProjectionSpec(null)), null, null, null, true),
                "http://binary", admin).orElseThrow();
        ProjectedItem cover = reads.project(new ItemProjectionSpec(coverType, coverId, null, null, null, null, true), "http://binary", admin).orElseThrow();

        assertThat(product.displayBinary()).isEqualTo(image);
        assertThat(product.links().get(COVER).getFirst().item().displayBinary()).isEqualTo(image);
        assertThat(cover.displayBinary()).isEqualTo(image);

        // Not asked for: none, theirs included.
        ProjectedItem unasked = reads.project(new ItemProjectionSpec(productType, proxy, Map.of(COVER, new LinkProjectionSpec(null))), "http://binary", admin)
                .orElseThrow();
        assertThat(unasked.displayBinary()).isNull();
        assertThat(unasked.links().get(COVER).getFirst().item().displayBinary()).isNull();
        assertThat(reads.project(new ItemProjectionSpec(coverType, coverId), "http://binary", admin).orElseThrow().displayBinary()).isNull();
    }

    @Test
    void anItemOfAReferencedType_theSourceDoesntReach_isNotFound() {
        assertThat(reads.project(new ItemProjectionSpec(coverType, UUID.randomUUID()), "http://binary", admin)).isEmpty();
    }

    @Test
    void anItemOfAReferencedType_whenTheSourceCantBeAsked_isUnavailable_notMissing() {
        UUID coverId = UUID.randomUUID();
        resolver.down(source);

        ProjectedItem cover = reads.project(new ItemProjectionSpec(coverType, coverId), "http://binary", admin).orElseThrow();

        assertThat(cover.proxy()).isEqualTo(ProjectedProxy.UNAVAILABLE);
        assertThat(cover.properties()).isEmpty();
    }

    @Test
    void noProxyIsEverHeldForAReferencedType() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), coverTypeId, Map.of(), admin))
                .hasMessageContaining("referenced");
    }

    @Test
    void aSearchOfAPlaceholderType_runsAtTheSource_aHeldProxyComingBackAsItself_anyOtherReached() {
        UUID sentId = UUID.randomUUID(), unsentId = UUID.randomUUID();
        UUID proxy = receiver.receive(new ForeignOrigin(source, sentId), productTypeId, Map.of(), admin);
        resolver.searchable(source, productOrigin, List.of(
                new ProxyResolver.ReachedItem(sentId, productType, Map.of("name", "Widget", "sku", "W-100"), "Widget"),
                new ProxyResolver.ReachedItem(unsentId, productType, Map.of("name", "Gadget", "sku", "G-200"), "Gadget")));
        var filter = new org.ntrloc.graph.inventory.lang.PropertyValuePredicate("sku", org.ntrloc.graph.inventory.lang.Operator.LIKE, "%-%");

        var result = reads.project(new CollectionProjectionSpec(productType, null, "name", "ASC", filter, null, null, null, 0, 10, null,
                List.of("name"), null, null), "http://binary", admin);

        assertThat(resolver.lastSearch(source).filter()).isEqualTo(filter);
        assertThat(resolver.lastSearch(source).sort()).containsExactly(new org.ntrloc.graph.inventory.item.projection.lang.SortSpec.ByProperty("name", "ASC"));
        assertThat(result.totalCount()).isEqualTo(2);
        assertThat(result.items()).extracting(ProjectedItem::itemId).containsExactly(proxy, unsentId);
        assertThat(result.items()).extracting(ProjectedItem::proxy).containsExactly(ProjectedProxy.RESOLVED, ProjectedProxy.REACHED);
        assertThat(result.items().getFirst().properties()).containsOnlyKeys("name"); // only what was asked for
    }

    @Test
    void aSearchOfAReferencedType_runsAtTheSource_itsItemsReached() {
        UUID coverId = UUID.randomUUID();
        resolver.searchable(source, coverOrigin, List.of(new ProxyResolver.ReachedItem(coverId, coverType, Map.of("title", "Widget cover"), "Widget cover")));

        var result = reads.project(new CollectionProjectionSpec(coverType, null, null, null, null, null, null, null, null, null, null), "http://binary", admin);

        assertThat(result.items()).singleElement().satisfies(item -> {
            assertThat(item.itemId()).isEqualTo(coverId);
            assertThat(item.properties()).containsEntry("title", "Widget cover");
            assertThat(item.proxy()).isEqualTo(ProjectedProxy.REACHED);
        });
    }

    @Test
    void aSearchTheSourceCantAnswer_findsNothing_withoutFailing() {
        resolver.down(source);

        var result = reads.project(new CollectionProjectionSpec(coverType, null, null, null, null, null, null, null, null, null, null), "http://binary", admin);

        assertThat(result.items()).isEmpty();
    }

    @Test
    void aSearchTheSourceRefusesAsAsked_isABadRequest_withItsReason() {
        resolver.refusing(source);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> reads.project(
                        new CollectionProjectionSpec(coverType, null, null, null, null, null, null, null, null, null, null), "http://binary", admin))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("refused the search");
    }

    @Test
    void aReachedItem_followsALentLinkBackAtTheSource_toTheProxyHeldHere() {
        UUID coverId = UUID.randomUUID(), sentId = UUID.randomUUID(), linkId = UUID.randomUUID();
        UUID proxy = receiver.receive(new ForeignOrigin(source, sentId), productTypeId, Map.of(), admin);
        resolver.reachable(source, new ProxyResolver.ReachedItem(coverId, coverType, Map.of("title", "Widget cover"), "Widget cover", null,
                Map.of("coverOf", List.of(new ProxyResolver.ResolvedLink(linkId,
                        new ProxyResolver.ReachedItem(sentId, productType, Map.of("name", "Widget"), "Widget"))))));

        ProjectedItem cover = reads.project(new ItemProjectionSpec(coverType, coverId, Map.of("coverOf", new LinkProjectionSpec(null))),
                "http://binary", admin).orElseThrow();

        assertThat(resolver.lastLinks(source)).containsExactly("coverOf");
        assertThat(cover.links().get("coverOf")).singleElement().satisfies(link -> {
            assertThat(link.linkId()).isEqualTo(linkId);
            assertThat(link.item().itemId()).isEqualTo(proxy);
            assertThat(link.item().displayLabel()).isEqualTo("Widget");
            assertThat(link.item().proxy()).isEqualTo(ProjectedProxy.RESOLVED);
        });
    }

    @Test
    void proxiesReachedThroughLinksAreResolvedToo_inOneCallPerSource() {
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        UUID firstProxy = receiver.receive(new ForeignOrigin(source, first), productTypeId, Map.of(), admin);
        UUID secondProxy = receiver.receive(new ForeignOrigin(source, second), productTypeId, Map.of(), admin);
        resolver.answer(source, first, new ProxyResolver.ResolvedItem(Map.of("name", "Widget"), "Widget"));
        resolver.answer(source, second, new ProxyResolver.ResolvedItem(Map.of("name", "Gadget"), "Gadget"));
        UUID shelf = processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, shelfType, Map.of())), List.of()), admin)
                .items().getFirst().itemId();
        processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(new ExistingItemReference(shelf), HOLDS, new ExistingItemReference(firstProxy), Map.of()),
                new ItemLinkCreateMutation(new ExistingItemReference(shelf), HOLDS, new ExistingItemReference(secondProxy), Map.of()))), admin);
        int callsBefore = resolver.calls(source);

        ProjectedItem projected = reads.project(new ItemProjectionSpec(shelfType, shelf, Map.of(HOLDS, new LinkProjectionSpec(null))),
                "http://binary", admin).orElseThrow();

        assertThat(projected.proxy()).isNull();
        assertThat(projected.links().get(HOLDS)).extracting(link -> link.item().displayLabel()).containsExactlyInAnyOrder("Widget", "Gadget");
        assertThat(projected.links().get(HOLDS)).extracting(link -> link.item().proxy()).containsOnly(ProjectedProxy.RESOLVED);
        assertThat(resolver.calls(source) - callsBefore).isEqualTo(1);
    }

    @Test
    void aSourceThatCantAnswer_leavesItsProxiesAsHeld_markedUnavailable_withoutFailingTheRead() {
        UUID proxy = receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), productTypeId, Map.of(), admin);
        resolver.down(source);

        ProjectedItem item = product(proxy);

        assertThat(item.itemId()).isEqualTo(proxy);
        assertThat(item.properties()).isEmpty();
        assertThat(item.displayLabel()).isEqualTo(proxy.toString());
        assertThat(item.proxy()).isEqualTo(ProjectedProxy.UNAVAILABLE);
    }

    @Test
    void anItemTheSourceDoesntAnswerFor_isUnavailable() {
        UUID proxy = receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), productTypeId, Map.of(), admin);

        assertThat(product(proxy).proxy()).isEqualTo(ProjectedProxy.UNAVAILABLE);
    }

    @Test
    void aCopy_isReadAsItsHeld_markedHeld_neverAskedOfItsSource_andSearchedHere() {
        String copies = "Copied-" + UUID.randomUUID().toString().substring(0, 8);
        UUID copiedTypeId = receiver.receiveLentType(new ForeignOrigin(source, UUID.randomUUID()),
                new CreateItemDefinitionMutation(copies, "materialized", List.of(
                        new CreatePropertyDefinitionMutation("name", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                        null, false, null), LentKind.MATERIALIZED);
        UUID name = schemaService.getAdminSchema().items().stream().filter(i -> i.id().equals(copiedTypeId)).findFirst().orElseThrow()
                .properties().getFirst().id();
        UUID copy = receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), copiedTypeId, Map.of(name, "Widget"), admin);

        ProjectedItem read = reads.project(new ItemProjectionSpec(copies, copy), "http://binary", admin).orElseThrow();
        var found = reads.project(new CollectionProjectionSpec(copies, null, null, null, null, null, null, null, null, null, null), "http://binary", admin);

        assertThat(read.properties()).containsEntry("name", "Widget");
        assertThat(read.proxy()).isEqualTo(ProjectedProxy.HELD);
        assertThat(found.items()).extracting(ProjectedItem::itemId).containsExactly(copy);
        assertThat(found.items()).extracting(ProjectedItem::proxy).containsExactly(ProjectedProxy.HELD);
        assertThat(resolver.calls(source)).isZero();
    }

    private ProjectedItem product(UUID proxy) {
        return reads.project(new ItemProjectionSpec(productType, proxy), "http://binary", admin).orElseThrow();
    }
}
