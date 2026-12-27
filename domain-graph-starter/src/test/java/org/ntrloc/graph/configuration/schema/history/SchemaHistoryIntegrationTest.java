/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.history;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.changelog.ChangeEntries.Entry;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateControlledListMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The schema's history in the live changelog: each batch of schema changes makes one schema revision, and records one
 * entry per element it created, changed or deleted, with the element before and after.
 */
class SchemaHistoryIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private ChangeLog changeLog;

    @Autowired
    private CategoryStoreReader categories;

    @Autowired
    private org.springframework.jdbc.core.simple.JdbcClient jdbc;

    @Autowired
    private org.springframework.test.web.reactive.server.WebTestClient webTestClient;

    @Test
    void creatingAnItemType_recordsItAndEachOfItsProperties() {
        String name = "History " + UUID.randomUUID();
        long since = changeLog.latestPosition();

        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                new CreatePropertyDefinitionMutation("pages", "d", PropertyType.INTEGER, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false)),
                null, false, null)));

        AdminItemDefinitionView type = type(name);
        List<Entry> entries = changeLog.entriesAfter(since);
        assertThat(entries).extracting(Entry::kind, Entry::elementKey).containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple("item-type.created", "item-type:" + type.id()),
                org.assertj.core.groups.Tuple.tuple("property.created", "property:" + propertyId(type, "title")),
                org.assertj.core.groups.Tuple.tuple("property.created", "property:" + propertyId(type, "pages")),
                org.assertj.core.groups.Tuple.tuple("category.created", "category:" + defaultCategoryId(type)),
                org.assertj.core.groups.Tuple.tuple("pipeline.created", "pipeline:" + type.id()),
                org.assertj.core.groups.Tuple.tuple("structure.revised", "structure:" + type.id()));
        Entry pages = entries.stream().filter(e -> e.elementKey().equals("property:" + propertyId(type, "pages"))).findFirst().orElseThrow();
        assertThat(pages.before()).isNull();
        assertThat(pages.after()).containsEntry("name", "pages").containsEntry("usage", "REQUIRED").containsEntry("parent_item_id", type.id().toString());
        assertThat(pages.refs()).contains(propertyId(type, "pages"), type.id());
    }

    @Test
    void changingAProperty_recordsThatProperty_beforeAndAfter() {
        String name = "History " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        UUID title = propertyId(type(name), "title");
        long since = changeLog.latestPosition();

        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(title, "title", "d", PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false)));

        // Optional to required also makes the type's next structural revision (StructuralRevisionIntegrationTest).
        assertThat(changeLog.entriesAfter(since)).filteredOn(e -> e.elementKey().startsWith("property:")).singleElement().satisfies(e -> {
            assertThat(e.kind()).isEqualTo("property.updated");
            assertThat(e.elementKey()).isEqualTo("property:" + title);
            assertThat(e.before()).containsEntry("usage", "OPTIONAL");
            assertThat(e.after()).containsEntry("usage", "REQUIRED");
        });
    }

    // A removal is recorded as what it removed: the type, and its properties with it, each still there, marked.
    @Test
    void removingAnItemType_recordsItsPropertiesGoingWithIt() {
        String name = "History " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        AdminItemDefinitionView type = type(name);
        long since = changeLog.latestPosition();

        schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(type.id())));

        assertThat(changeLog.entriesAfter(since)).extracting(Entry::kind, Entry::elementKey).contains(
                org.assertj.core.groups.Tuple.tuple("item-type.removed", "item-type:" + type.id()),
                org.assertj.core.groups.Tuple.tuple("property.removed", "property:" + propertyId(type, "title")));
        Entry removed = changeLog.entriesAfter(since).stream().filter(e -> e.kind().equals("item-type.removed")).findFirst().orElseThrow();
        assertThat(removed.before()).containsEntry("name", name).containsEntry("removal_id", null);
        assertThat(removed.after()).containsEntry("name", name).doesNotContainEntry("removal_id", null);
    }

    @Test
    void aControlledList_isRecordedWithItsValues() {
        String name = "History list " + UUID.randomUUID();
        long since = changeLog.latestPosition();

        schemaService.applyMutations(List.of(new CreateControlledListMutation(null, name, PropertyType.STRING,
                List.of(new CreateControlledListMutation.Entry("red", "Red"), new CreateControlledListMutation.Entry("blue", "Blue")))));

        assertThat(changeLog.entriesAfter(since)).singleElement().satisfies(e -> {
            assertThat(e.kind()).isEqualTo("controlled-list.created");
            assertThat(e.after()).containsEntry("name", name)
                    .containsEntry("values", List.of(java.util.Map.of("value", "red", "label", "Red"), java.util.Map.of("value", "blue", "label", "Blue")));
        });
    }

    // The batch is one transaction: refused part-way, it changes nothing and records nothing.
    @Test
    void aRefusedBatch_recordsNothing() {
        String name = "History " + UUID.randomUUID();
        long since = changeLog.latestPosition();

        assertThatThrownBy(() -> schemaService.applyMutations(List.of(
                new CreateItemDefinitionMutation(name, "d", List.of(), null, false, null),
                new CreateItemDefinitionMutation(name, "d", List.of(), null, false, null))))
                .isInstanceOf(RuntimeException.class);

        assertThat(changeLog.entriesAfter(since)).isEmpty();
    }

    // --- The schema revision ---

    @Test
    void eachBatchThatChangesSomething_makesALaterRevision_andItsEntriesBelongToIt() {
        long before = schemaService.getAdminSchema().schemaRevision();
        long since = changeLog.latestPosition();

        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation("History " + UUID.randomUUID(), "d", List.of(), null, false, null)));
        long first = schemaService.getAdminSchema().schemaRevision();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation("History " + UUID.randomUUID(), "d", List.of(), null, false, null)));
        long second = schemaService.getAdminSchema().schemaRevision();

        assertThat(first).isGreaterThan(before);
        assertThat(second).isGreaterThan(first);
        assertThat(jdbc.sql("SELECT DISTINCT schema_revision FROM config_change_log WHERE seq > :since AND element_key LIKE 'item-type:%'")
                .param("since", since).query(Long.class).list()).containsExactlyInAnyOrder(first, second);
    }

    @Test
    void aBatchThatChangesNothing_makesNoRevision() {
        String name = "History " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        UUID title = propertyId(type(name), "title");
        long before = schemaService.getAdminSchema().schemaRevision();

        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(title, "title", "d", PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)));

        assertThat(schemaService.getAdminSchema().schemaRevision()).isEqualTo(before);
    }

    @Test
    @SuppressWarnings("unchecked")
    void bothSchemas_sayWhichRevisionTheyAreAt() {
        long revision = schemaService.getAdminSchema().schemaRevision();

        java.util.Map<String, Object> admin = webTestClient.get().uri("/api/admin/schema")
                .header(org.springframework.http.HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com")).exchange()
                .expectStatus().isOk().expectBody(java.util.Map.class).returnResult().getResponseBody();
        java.util.Map<String, Object> user = webTestClient.get().uri("/api/schema/projection")
                .header(org.springframework.http.HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com")).exchange()
                .expectStatus().isOk().expectBody(java.util.Map.class).returnResult().getResponseBody();

        assertThat(((Number) admin.get("schemaRevision")).longValue()).isEqualTo(revision);
        assertThat(((Number) user.get("schemaRevision")).longValue()).isEqualTo(revision);
    }

    private AdminItemDefinitionView type(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }

    private static UUID propertyId(AdminItemDefinitionView type, String name) {
        return type.properties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }

    private UUID defaultCategoryId(AdminItemDefinitionView type) {
        return categories.getAllCategories().stream().filter(c -> c.name().equals("Default " + type.name()))
                .map(CategoryStoreReader.CategoryRecord::id).findFirst().orElseThrow();
    }
}
