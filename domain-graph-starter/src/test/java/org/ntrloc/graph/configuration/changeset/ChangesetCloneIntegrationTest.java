/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.Condition;
import org.ntrloc.graph.configuration.access.lang.End;
import org.ntrloc.graph.configuration.access.lang.Gate;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.Route;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.Start;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Cloning a changeset (docs/ntrloc-changesets-plan.md step 5.8): the copy has the same changes and bases, starts
// detached in live, and gives what the original creates new ids, with everything naming them following. From then on
// the two are separate changesets, open side by side.
class ChangesetCloneIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private AccessService accessService;

    @Autowired
    private CategoryStoreReader liveCategories;

    @Autowired
    private UserStore userStore;

    @BeforeEach
    @AfterEach
    @SuppressWarnings("unchecked")
    void noSandboxesOrChangesetsOpen() {
        for (var open : (List<Map<String, Object>>) (List<?>) list("/api/sandbox")) post("/api/sandbox/" + open.get("id") + "/close", Map.of());
        for (var open : (List<Map<String, Object>>) (List<?>) list("/api/changesets")) post("/api/changesets/" + open.get("id") + "/discard", Map.of());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aClone_hasTheOriginalsChanges_andNewIdsForWhatItCreates() {
        String original = start("Original");
        UUID user = userStore.createUser("Clone Member", "clone-" + UUID.randomUUID() + "@example.com", false).id();
        String groupName = "Team " + UUID.randomUUID();
        UUID group = id(post("/api/changesets/" + original + "/admin/user-groups", Map.of("name", groupName, "parentUserGroupId", anyLiveGroup(original))));
        post("/api/changesets/" + original + "/admin/user-groups/" + group + "/members", Map.of("userId", user, "version", groupVersion(original, group)));
        String categoryName = "Made here " + UUID.randomUUID();
        UUID category = id(post("/api/changesets/" + original + "/categories",
                Map.of("name", categoryName, "scopeKind", "ITEM_TYPE", "scopeId", fixture.productTypeId())));
        String roleName = "Readers " + UUID.randomUUID();
        UUID role = id(post("/api/changesets/" + original + "/roles", Map.of("itemTypeId", fixture.productTypeId(), "name", roleName, "kind", "VIEWER",
                "categoryIds", List.of(category), "assignments", List.of(Map.of("principalType", "USER_GROUP", "principalId", group)))));
        savePipeline(original, colorIs("red", category));

        Map<String, Object> clone = post("/api/changesets/" + original + "/clone", Map.of("name", "Clone"));

        String copy = (String) clone.get("id");
        assertThat(clone).containsEntry("name", "Clone").containsEntry("sandbox", null);
        assertThat(list("/api/changesets")).extracting(c -> c.get("id")).contains(original, copy);

        Map<String, Object> copiedGroup = list("/api/changesets/" + copy + "/admin/user-groups").stream()
                .filter(g -> groupName.equals(g.get("name"))).findFirst().orElseThrow();
        UUID newGroup = UUID.fromString((String) copiedGroup.get("id"));
        assertThat(newGroup).isNotEqualTo(group);
        assertThat(list("/api/changesets/" + copy + "/admin/user-groups/" + newGroup + "/members")).extracting(m -> m.get("id"))
                .containsExactly(user.toString());

        Map<String, Object> copiedCategory = list("/api/changesets/" + copy + "/categories").stream()
                .filter(c -> categoryName.equals(c.get("name"))).findFirst().orElseThrow();
        String newCategory = (String) copiedCategory.get("id");
        assertThat(newCategory).isNotEqualTo(category.toString());

        Map<String, Object> copiedRole = list("/api/changesets/" + copy + "/roles").stream()
                .filter(r -> roleName.equals(r.get("name"))).findFirst().orElseThrow();
        assertThat(copiedRole.get("id")).isNotEqualTo(role.toString());
        assertThat((List<String>) copiedRole.get("categoryIds")).containsExactly(newCategory);
        assertThat((List<Map<String, Object>>) copiedRole.get("assignments"))
                .containsExactly(Map.of("principalType", "USER_GROUP", "principalId", newGroup.toString()));

        Map<String, Object> pipeline = (Map<String, Object>) get("/api/changesets/" + copy + "/pipelines/by-item-type/" + fixture.productTypeId())
                .get("pipeline");
        assertThat((List<Map<String, Object>>) pipeline.get("carrierBlocks")).singleElement()
                .satisfies(block -> assertThat((List<String>) block.get("categoryIds")).containsExactly(newCategory));

        assertThat(list("/api/changesets/" + original + "/roles").stream().filter(r -> roleName.equals(r.get("name"))).findFirst().orElseThrow())
                .containsEntry("id", role.toString());
    }

    // The plan's checkpoint: clone, change both, apply one, the other reconciles.
    @Test
    void appliedOne_leavesTheOtherToReconcile() {
        UUID category = accessService.createCategory("Shared " + UUID.randomUUID(), null, "ITEM_TYPE", fixture.productTypeId()).id();
        String original = start("Original");
        String copy = (String) post("/api/changesets/" + original + "/clone", Map.of("name", "Clone")).get("id");
        String a = "A " + UUID.randomUUID();
        String b = "B " + UUID.randomUUID();
        rename(original, category, a);
        rename(copy, category, b);

        post("/api/changesets/" + original + "/apply", Map.of());
        assertThat(liveName(category)).isEqualTo(a);

        send(HttpMethod.POST, "/api/changesets/" + copy + "/apply", Map.of()).expectStatus().isEqualTo(409);
        post("/api/changesets/" + copy + "/reconcile-override",
                Map.of("categoryId", category, "resolution", "KEEP", "version", categoryVersion(copy, category)));
        post("/api/changesets/" + copy + "/apply", Map.of());
        assertThat(liveName(category)).isEqualTo(b);
    }

    @Test
    void aChangesetAttachedToASandbox_isClonedThere_notFromLive() {
        String changeset = start("In a sandbox");
        String sandbox = id(post("/api/sandbox", Map.of("name", "Clone test", "changesetId", changeset))).toString();

        send(HttpMethod.POST, "/api/changesets/" + changeset + "/clone", Map.of("name", "From live")).expectStatus().isEqualTo(409);
        Map<String, Object> clone = post("/api/sandbox/" + sandbox + "/changeset/clone", Map.of("name", "From the sandbox"));

        assertThat(clone).containsEntry("sandbox", null);
    }

    // --- Helpers ---

    private String start(String name) {
        return (String) post("/api/changesets", Map.of("name", name)).get("id");
    }

    private void rename(String changeset, UUID category, String name) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("description", null);
        body.put("version", categoryVersion(changeset, category));
        send(HttpMethod.PUT, "/api/changesets/" + changeset + "/categories/" + category, body).expectStatus().isOk();
    }

    private String categoryVersion(String changeset, UUID category) {
        return (String) get("/api/changesets/" + changeset + "/categories/" + category).get("version");
    }

    private String liveName(UUID category) {
        return liveCategories.getAllCategories().stream().filter(c -> c.id().equals(category)).findFirst().orElseThrow().name();
    }

    private void savePipeline(String changeset, Pipeline pipeline) {
        String uri = "/api/changesets/" + changeset + "/pipelines/by-item-type/" + fixture.productTypeId();
        send(HttpMethod.PUT, uri, Map.of("pipeline", pipeline, "version", get(uri).get("version"))).expectStatus().isOk();
    }

    private UUID anyLiveGroup(String changeset) {
        return UUID.fromString((String) list("/api/changesets/" + changeset + "/admin/user-groups").getFirst().get("id"));
    }

    private String groupVersion(String changeset, UUID group) {
        return (String) list("/api/changesets/" + changeset + "/admin/user-groups").stream()
                .filter(g -> group.toString().equals(g.get("id"))).findFirst().orElseThrow().get("version");
    }

    // Start -> Add(categoryId, when color is value) -> End.
    private Pipeline colorIs(String value, UUID categoryId) {
        Condition gate = new Condition(UUID.randomUUID(), new StepToProperty(fixture.colorPropertyId(), false, new Self()),
                new StringEqualsPredicate(null, value));
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(gate.id()), List.of(categoryId));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(UUID.randomUUID(), List.of(gate), List.of(add), start, end, List.of(
                new Route(start.id(), List.of(add.id())), new Route(add.id(), List.of(end.id()))));
    }

    private static UUID id(Map<String, Object> view) {
        return UUID.fromString((String) view.get("id"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> get(String uri) {
        return send(HttpMethod.GET, uri, null).expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> list(String uri) {
        return (List<Map<String, Object>>) (List<?>) send(HttpMethod.GET, uri, null).expectStatus().isOk().expectBodyList(Map.class)
                .returnResult().getResponseBody();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> post(String uri, Object body) {
        return send(HttpMethod.POST, uri, body).expectStatus().is2xxSuccessful().expectBody(Map.class).returnResult().getResponseBody();
    }

    private WebTestClient.ResponseSpec send(HttpMethod method, String uri, Object body) {
        var request = webTestClient.method(method).uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN));
        return body == null ? request.exchange() : request.bodyValue(body).exchange();
    }
}
