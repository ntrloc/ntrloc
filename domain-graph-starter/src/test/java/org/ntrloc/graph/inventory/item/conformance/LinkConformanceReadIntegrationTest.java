/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.ntrloc.graph.inventory.item.projection.ItemReadService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.runtime.background.BackgroundWorker;
import org.ntrloc.graph.configuration.access.group.DefaultUserGroupInitializer;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.LinkProjectionSpec;
import org.ntrloc.graph.configuration.schema.revision.StructuralDefinitions.Kind;
import org.ntrloc.graph.inventory.item.projection.lang.ItemEdit;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedConformance;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedConformance.PerspectiveStanding;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedLink;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// Behind, in reads, for links (docs/ntrloc-schema-evolution-plan.md step 4.6, decisions 11, 22, 23): a single-item
// projection says on which perspectives the item's link count is behind, and what the latest asks; each of its links
// that's behind its link type's latest carries its own gaps. Only what the reader may see: perspectives onto item
// types it may read, link properties it may read. A collection projection says nothing of revisions. Admins see each
// perspective's and link type's revisions with counts. Products take 0-5 contributors; a link may carry a role and a fee.
class LinkConformanceReadIntegrationTest extends AbstractIntegrationTest {

    private static final String ROOT = "root@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private ItemReadService itemReadService;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private BackgroundWorker worker;

    @Autowired
    private LinkConformancePromotions linkPromotions;

    @Autowired
    private CardinalityPromotions cardinalityPromotions;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private ManualCategoryAssignmentService categoryAssignment;

    @Autowired
    private TestRoles roles;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private DefaultUserGroupInitializer defaultUserGroups;

    private String product;
    private String contributor;
    private UUID role;
    private UUID fee;

    @BeforeEach
    void productsAndContributors() {
        product = "Product" + UUID.randomUUID().toString().replace("-", "");
        contributor = "Contributor" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(product, "d", List.of(), null, false, null),
                new CreateItemDefinitionMutation(contributor, "d", List.of(), null, false, null)));
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(
                new CreatePropertyDefinitionMutation("role", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                new CreatePropertyDefinitionMutation("fee", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                List.of(new CreatePerspectiveDefinitionMutation(typeId(product), "contributors", "d", 0, 5),
                        new CreatePerspectiveDefinitionMutation(typeId(contributor), "products", "d", 0, null)), List.of())));
        var properties = schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(contributors().linkId())).findFirst()
                .orElseThrow().properties();
        role = properties.stream().filter(p -> p.name().equals("role")).findFirst().orElseThrow().id();
        fee = properties.stream().filter(p -> p.name().equals("fee")).findFirst().orElseThrow().id();
    }

    @AfterEach
    void workerRunning() {
        worker.start();
    }

    @Test
    void aProductOverALoweredMaximum_saysWhatTheLatestAllows() {
        UUID aProduct = create(product);
        linkContributors(aProduct, 4, Map.of());

        setMaximum(3);

        var read = read(aProduct, admin());
        assertThat(read.conformance().perspectives()).containsExactly(new PerspectiveStanding("contributors", 1, 2));
        assertThat(read.edit().toMeet()).containsExactly(ItemEdit.ToMeet.linkCount("contributors", 2, new ProjectedConformance.Limits(0, 3),
                ProjectedConformance.Limit.MAX));
    }

    // Promotion hasn't reached it yet; it already has no more than 3, so nothing stands in its way.
    @Test
    void aProductThatAlreadyMeetsTheLatest_isBehindWithNothingInItsWay() {
        UUID aProduct = create(product);
        linkContributors(aProduct, 2, Map.of());
        worker.stop();

        setMaximum(3);

        var read = read(aProduct, admin());
        assertThat(read.conformance().perspectives()).containsExactly(new PerspectiveStanding("contributors", 1, 2));
        assertThat(read.edit().toMeet()).containsExactly(ItemEdit.ToMeet.linkCount("contributors", 2, new ProjectedConformance.Limits(0, 3), null));
    }

    @Test
    void aReaderWhoCantReadTheFarEnd_isntToldAboutThePerspective() {
        UUID aProduct = create(product);
        linkContributors(aProduct, 4, Map.of());
        setMaximum(3);
        var user = reader();
        UUID category = categorize(aProduct, product);
        roles.viewer(typeId(product)).categories(category).grantToUser(user.id());

        assertThat(read(aProduct, user).conformance().perspectives()).isEmpty();

        roles.typeVisibleTo(typeId(contributor), "USER", user.id());
        assertThat(read(aProduct, user).conformance().perspectives()).extracting(PerspectiveStanding::perspective).containsExactly("contributors");
    }

    @Test
    void aLinkBehind_carriesItsGaps_andALinkAtTheLatestCarriesNothing() {
        UUID aProduct = create(product);
        UUID withRole = linkContributors(aProduct, 1, Map.of("role", "author")).getFirst();
        UUID withoutRole = linkContributors(aProduct, 1, Map.of()).getFirst();

        require(role, "role");
        awaitPasses();

        Map<UUID, ProjectedLink> links = links(read(aProduct, admin()));
        assertThat(links.get(withRole).conformance()).isNull();
        assertThat(links.get(withoutRole).conformance()).isEqualTo(new ProjectedConformance(1, 2));
        assertThat(links.get(withoutRole).edit().toMeet()).containsExactly(ItemEdit.ToMeet.structure(ItemEdit.Axis.LINK_TYPE, 2, List.of(
                new ProjectedConformance.Gap("role", Kind.MISSING,
                        new ProjectedConformance.Requirement(PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED), null)),
                List.of(new ItemEdit.Property("role", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, 2, null, true))));
        assertThat(links.get(withRole).edit().toMeet()).isEmpty();
    }

    // "fee" stands in the link's way too, but this reader may not read it.
    @Test
    void aLinksGaps_nameOnlyLinkPropertiesTheReaderMayRead() {
        UUID aProduct = create(product);
        UUID aContributor = create(contributor);
        UUID link = link(aProduct, aContributor, Map.of());
        require(role, "role");
        require(fee, "fee");
        var user = reader();
        roles.viewer(typeId(product)).categories(categorize(aProduct, product)).link(contributors().id(), false, false, role).grantToUser(user.id());
        roles.viewer(typeId(contributor)).categories(categorize(aContributor, contributor)).grantToUser(user.id());

        ProjectedLink read = links(read(aProduct, user)).get(link);

        assertThat(read.conformance().latest()).isEqualTo(3);
        assertThat(read.edit().toMeet()).flatExtracting(ItemEdit.ToMeet::gaps).extracting(ProjectedConformance.Gap::property)
                .containsExactly("role", "role");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aCollection_saysNothingOfLinkRevisions() {
        UUID aProduct = create(product);
        linkContributors(aProduct, 1, Map.of());
        require(role, "role");

        Map<String, Object> collection = post("/api/projection/collection", Map.of("itemTypeName", product,
                "links", Map.of("contributors", Map.of())));

        Map<String, Object> item = ((List<Map<String, Object>>) collection.get("items")).getFirst();
        assertThat(item).doesNotContainKey("conformance");
        assertThat(((Map<String, List<Map<String, Object>>>) item.get("links")).get("contributors"))
                .singleElement().satisfies(link -> assertThat(link).doesNotContainKey("conformance"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void admins_seeEachPerspectivesAndLinkTypesRevisions_withCounts() {
        linkContributors(create(product), 4, Map.of());
        linkContributors(create(product), 1, Map.of("role", "author"));
        setMaximum(3);
        require(role, "role");
        awaitPasses();

        Map<String, Object> revisions = webTestClient.get().uri("/api/admin/schema/item-types/{id}/revisions", typeId(product))
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ROOT)).exchange()
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();

        assertThat((List<Map<String, Object>>) revisions.get("perspectives")).singleElement().satisfies(p -> {
            assertThat(p).containsEntry("perspective", "contributors").containsEntry("latest", 2).containsEntry("itemsBehind", 1);
            assertThat((List<Map<String, Object>>) p.get("revisions")).extracting(r -> r.get("revision") + ":" + r.get("max") + ":" + r.get("items"))
                    .containsExactly("2:3:1", "1:5:1");
        });
        assertThat((List<Map<String, Object>>) revisions.get("linkTypes")).singleElement().satisfies(l -> {
            assertThat(l).containsEntry("perspective", "contributors").containsEntry("latest", 2).containsEntry("linksBehind", 4);
            assertThat((List<Map<String, Object>>) l.get("revisions")).containsExactly(Map.of("revision", 2, "items", 1),
                    Map.of("revision", 1, "items", 4));
        });
    }

    // --- Helpers ---

    // Until the promotion passes have moved up everything that already meets the latest.
    private void awaitPasses() {
        await().atMost(Duration.ofSeconds(30)).until(() -> linkPromotions.passes().isEmpty() && cardinalityPromotions.passes().isEmpty());
    }

    private void setMaximum(int max) {
        AdminItemLinkPerspectiveView p = contributors();
        schemaService.applyMutations(List.of(new UpdatePerspectiveDefinitionMutation(p.id(), "contributors", p.description(), 0, max)));
    }

    private void require(UUID property, String name) {
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(property, name, "d", PropertyCardinality.SINGLE,
                PropertyUsage.REQUIRED, false)));
    }

    private UUID create(String typeName) {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), admin())
                .items().getFirst().itemId();
    }

    private List<UUID> linkContributors(UUID aProduct, int count, Map<String, Object> properties) {
        List<ItemLinkMutation> links = new ArrayList<>();
        for (int i = 0; i < count; i++) links.add(linkOf(aProduct, create(contributor), properties));
        return processor.process(new MutationRequest(List.of(), links), admin()).itemLinks().stream().map(l -> l.linkId()).toList();
    }

    private UUID link(UUID aProduct, UUID aContributor, Map<String, Object> properties) {
        return processor.process(new MutationRequest(List.of(), List.of(linkOf(aProduct, aContributor, properties))), admin()).itemLinks().getFirst().linkId();
    }

    private static ItemLinkCreateMutation linkOf(UUID aProduct, UUID aContributor, Map<String, Object> properties) {
        return new ItemLinkCreateMutation(new ExistingItemReference(aProduct), "contributors", new ExistingItemReference(aContributor), properties);
    }

    private ProjectedItem read(UUID item, NtrlocPrincipal principal) {
        return itemReadService.project(new ItemProjectionSpec(product, item, Map.of("contributors", new LinkProjectionSpec(null)),
                null, false, false), "http://binary", principal).orElseThrow();
    }

    private static Map<UUID, ProjectedLink> links(ProjectedItem item) {
        Map<UUID, ProjectedLink> byId = new HashMap<>();
        item.links().values().forEach(list -> list.forEach(l -> byId.put(l.linkId(), l)));
        return byId;
    }

    private NtrlocPrincipal reader() {
        var user = userStore.createUser("Reader", "link-conformance-" + UUID.randomUUID() + "@example.com", false);
        UUID everyone = defaultUserGroups.getDefaultUserGroupId();
        userGroupStore.addUserToUserGroup(user.id(), everyone);
        return TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(everyone), false);
    }

    private UUID categorize(UUID item, String typeName) {
        UUID category = categoryStore.createCategory("link-conformance-" + UUID.randomUUID(), "test fixture", "ITEM_TYPE", typeId(typeName)).id();
        categoryAssignment.addItemCategory(item, category, admin(), "test reason");
        return category;
    }

    private NtrlocPrincipal admin() {
        var root = userStore.findUserByEmail(ROOT).orElseThrow();
        return TestPrincipals.of(root.id(), root.displayName(), root.email(), Set.of(), true);
    }

    private AdminItemLinkPerspectiveView contributors() {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(product)).findFirst().orElseThrow()
                .links().get("contributors").getFirst();
    }

    private UUID typeId(String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow().id();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> post(String uri, Map<String, Object> body) {
        return webTestClient.post().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ROOT)).bodyValue(body).exchange()
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
    }
}
