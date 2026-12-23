/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.state.TransitionKind;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Transition progress (docs/ntrloc-schema-evolution-plan.md step 3.4, decision 19): a property set required on create
// or deprecated opens a transition; per item type, the items still in its way are counted, a sample is kept each
// day for the trend, and it's flagged stalled when nothing has moved for long, or ready to close at zero.
class TransitionProgressIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private TransitionProgress progress;

    @Autowired
    private TransitionSampler sampler;

    @Autowired
    private UserStore userStore;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private WebTestClient webTestClient;

    private NtrlocPrincipal admin;
    private String typeName;
    private UUID typeId;
    private UUID region;

    @BeforeEach
    void aBookWithARegion() {
        var user = userStore.createUser("Test User", "test-user-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        typeName = "Book " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                new CreatePropertyDefinitionMutation("region", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        typeId = schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(typeName)).findFirst().orElseThrow().id();
        region = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst().orElseThrow()
                .properties().stream().filter(p -> p.name().equals("region")).findFirst().orElseThrow().id();
    }

    @Test
    void requiredOnCreate_countsTheItemsLackingIt_untilNoneDo() {
        create(Map.of("region", "EU"));
        UUID first = create(Map.of("title", "No region"));
        UUID second = create(Map.of("title", "No region either"));

        setRegion(PropertyUsage.REQUIRED_ON_CREATE);

        assertThat(progress.forType(typeId)).singleElement().satisfies(p -> {
            assertThat(p.subject()).isEqualTo("region");
            assertThat(p.kind()).isEqualTo(TransitionKind.REQUIRED_ON_CREATE);
            assertThat(p.unit()).isEqualTo(TransitionProgress.Unit.ITEMS);
            assertThat(p.remaining()).isEqualTo(2);
            assertThat(p.of()).isEqualTo(3);
            assertThat(p.readyToClose()).isFalse();
        });

        update(first, Map.of("region", "US"));
        update(second, Map.of("region", "APAC"));
        assertThat(progress.forType(typeId)).singleElement().satisfies(p -> {
            assertThat(p.remaining()).isZero();
            assertThat(p.readyToClose()).isTrue();
        });
    }

    @Test
    void deprecated_countsTheItemsStillHoldingIt_andEndsWhenTheUsageDoes() {
        create(Map.of("region", "EU"));
        create(Map.of("title", "No region"));

        setRegion(PropertyUsage.DEPRECATED);
        assertThat(progress.forType(typeId)).singleElement().satisfies(p -> {
            assertThat(p.kind()).isEqualTo(TransitionKind.DEPRECATED);
            assertThat(p.remaining()).isEqualTo(1);
        });

        setRegion(PropertyUsage.OPTIONAL);
        assertThat(progress.forType(typeId)).isEmpty();
    }

    @Test
    void eachDay_keepsOneCount_forTheTrend() {
        create(Map.of("title", "No region"));
        setRegion(PropertyUsage.REQUIRED_ON_CREATE);

        while (sampler.workOneBatch()) {
            // until today's counts are all taken
        }
        create(Map.of("region", "EU"));
        sampler.workOneBatch();

        assertThat(progress.forType(typeId)).singleElement().satisfies(p ->
                assertThat(p.trend()).extracting(TransitionSampleStore.Sample::remaining).containsExactly(1L));
        assertThat(sampler.due()).isZero();
    }

    // Open 100 days; 95 days ago as many items lacked it as now, so it's stalled; had more lacked it then, it isn't.
    // That history is written directly: it can't be waited for.
    @Test
    void aTransitionWithNoProgressForLong_isStalled() {
        create(Map.of("title", "No region"));
        setRegion(PropertyUsage.REQUIRED_ON_CREATE);
        jdbc.sql("UPDATE schema_transition SET opened_at = now() - interval '100 days' WHERE property_id = :id").param("id", region).update();
        jdbc.sql("""
                INSERT INTO transition_sample (transition_id, scope_id, sampled_on, remaining)
                SELECT id, :type, (now() AT TIME ZONE 'UTC')::date - 95, 1 FROM schema_transition WHERE property_id = :property
                """).param("property", region).param("type", typeId).update();

        assertThat(progress.forType(typeId)).singleElement().satisfies(p -> assertThat(p.stalled()).isTrue());

        jdbc.sql("UPDATE transition_sample SET remaining = 2 WHERE scope_id = :type").param("type", typeId).update();
        assertThat(progress.forType(typeId)).singleElement().satisfies(p -> assertThat(p.stalled()).isFalse());
    }

    @Test
    @SuppressWarnings("unchecked")
    void admins_readItOverHttp() {
        create(Map.of("title", "No region"));
        setRegion(PropertyUsage.REQUIRED_ON_CREATE);

        List<Map<String, Object>> transitions = webTestClient.get().uri("/api/admin/schema/item-types/{id}/transitions", typeId)
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com")).exchange()
                .expectStatus().isOk().expectBodyList(Map.class).returnResult().getResponseBody().stream()
                .map(m -> (Map<String, Object>) m).toList();

        assertThat(transitions).singleElement().satisfies(t -> assertThat(t)
                .containsEntry("subject", "region").containsEntry("kind", "REQUIRED_ON_CREATE").containsEntry("unit", "ITEMS")
                .containsEntry("remaining", 1));
    }

    // --- Helpers ---

    private void setRegion(PropertyUsage usage) {
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(region, "region", "d", PropertyCardinality.SINGLE, usage, false)));
    }

    private UUID create(Map<String, Object> properties) {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, properties)), List.of()), admin)
                .items().getFirst().itemId();
    }

    private void update(UUID item, Map<String, Object> properties) {
        processor.process(new MutationRequest(List.of(new ItemUpdateMutation(item, properties)), List.of()), admin);
    }
}
