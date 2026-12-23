/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.ValidationError;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.AddPropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Required on create (docs/ntrloc-schema-evolution-plan.md step 3.1): a create must supply it; once set, it can't be
// cleared (by the item's own revision, decision 18); existing items conform without it. Making it required closes
// the transition: a new revision, which items lacking it don't meet.
class RequiredOnCreateIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private StructuralRevisions revisions;

    @Autowired
    private ConformanceRegister conformance;

    @Autowired
    private UserStore userStore;

    private NtrlocPrincipal admin;
    private String typeName;
    private UUID typeId;
    private UUID region;

    @BeforeEach
    void aBookTypeWithAnOptionalRegion() {
        var user = userStore.createUser("Test User", "test-user-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        typeName = "Book " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                new CreatePropertyDefinitionMutation("region", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        typeId = typeIdOf(typeName);
        region = propertyId(typeId, "region");
    }

    @Test
    void aCreate_mustSupplyIt() {
        setRegion(PropertyUsage.REQUIRED_ON_CREATE);

        assertThatThrownBy(() -> create(Map.of("title", "No region")))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors())
                        .extracting(ValidationError::message).containsExactly("'region' is required"));
        assertThatThrownBy(() -> create(nullRegion()))
                .isInstanceOf(MutationValidationException.class);
        assertThat(revision(create(Map.of("region", "EU")))).isEqualTo(1);
    }

    // Nothing existing stops conforming, so no new revision is made, and an item without it stays at the latest.
    @Test
    void existingItemsWithoutIt_stillConform() {
        UUID item = create(Map.of("title", "Old"));

        setRegion(PropertyUsage.REQUIRED_ON_CREATE);

        assertThat(revisions.latest(typeId).orElseThrow().revision()).isEqualTo(1);
        assertThat(revision(item)).isEqualTo(1);
        update(item, Map.of("title", "Old, revised"));
        assertThat(revision(item)).isEqualTo(1);
    }

    @Test
    void onceSet_itCanBeChanged_butNotCleared() {
        UUID item = create(Map.of("region", "EU"));
        setRegion(PropertyUsage.REQUIRED_ON_CREATE);

        update(item, Map.of("region", "US"));

        assertThatThrownBy(() -> update(item, nullRegion()))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors()).singleElement().satisfies(error -> {
                    assertThat(error.path()).isEqualTo("items[0].properties.region");
                    assertThat(error.message()).isEqualTo("'region' can't be cleared once set");
                }));
    }

    // The item is still at revision 1 (it lacks "isbn", required from 2), where "region" is plain optional.
    @Test
    void anItemBehind_followsItsOwnRevision_andMayStillClearIt() {
        UUID item = create(Map.of("region", "EU"));
        addProperty("isbn", PropertyUsage.REQUIRED);
        setRegion(PropertyUsage.REQUIRED_ON_CREATE);

        update(item, nullRegion());

        assertThat(revision(item)).isEqualTo(1);
    }

    @Test
    void makingItRequired_closesTheTransition_withANewRevision_whichItemsWithoutItDontMeet() {
        UUID with = create(Map.of("region", "EU"));
        UUID without = create(Map.of("title", "No region"));
        setRegion(PropertyUsage.REQUIRED_ON_CREATE);

        setRegion(PropertyUsage.REQUIRED);

        assertThat(revisions.latest(typeId).orElseThrow().revision()).isEqualTo(2);
        assertThat(revisions.judge(typeId, 1, Map.of(region, "EU")).revision()).isEqualTo(2);
        assertThat(revisions.judge(typeId, 1, Map.of()).revision()).isEqualTo(1);
        update(with, Map.of("title", "Has a region"));
        assertThat(revision(with)).isEqualTo(2);
        assertThat(revision(without)).isEqualTo(1);
    }

    // Links have no revisions yet, so a link property's rules are its definition's as it is now.
    @Test
    void aLinkProperty_takesTheSameRules() {
        String authorType = "Author " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(authorType, "d", List.of(), null, false, null)));
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(
                new CreatePropertyDefinitionMutation("role", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED_ON_CREATE, false)),
                List.of(new CreatePerspectiveDefinitionMutation(typeId, "authors", "d", 0, null),
                        new CreatePerspectiveDefinitionMutation(typeIdOf(authorType), "books", "d", 0, null)), List.of())));
        UUID book = create(Map.of("title", "Linked"));
        UUID author = processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, authorType, Map.of())), List.of()), admin)
                .items().getFirst().itemId();

        assertThatThrownBy(() -> link(book, author, Map.of()))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors())
                        .extracting(ValidationError::message).containsExactly("'role' is required"));
        UUID linkId = link(book, author, Map.of("role", "author"));

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkUpdateMutation(linkId, Collections.singletonMap("role", null)))), admin))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors())
                        .extracting(ValidationError::message).containsExactly("'role' can't be cleared once set"));
    }

    // --- Helpers ---

    private void setRegion(PropertyUsage usage) {
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(region, "region", "d", PropertyCardinality.SINGLE, usage, false)));
    }

    private void addProperty(String name, PropertyUsage usage) {
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, typeId, name, "d", PropertyType.STRING,
                PropertyCardinality.SINGLE, usage, false, null)));
    }

    private static Map<String, Object> nullRegion() {
        return Collections.singletonMap("region", null);
    }

    private UUID create(Map<String, Object> properties) {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, properties)), List.of()), admin)
                .items().getFirst().itemId();
    }

    private void update(UUID item, Map<String, Object> properties) {
        processor.process(new MutationRequest(List.of(new ItemUpdateMutation(item, properties)), List.of()), admin);
    }

    private UUID link(UUID book, UUID author, Map<String, Object> properties) {
        return processor.process(new MutationRequest(List.of(), List.of(new ItemLinkCreateMutation(
                new ExistingItemReference(book), "authors", new ExistingItemReference(author), properties))), admin).itemLinks().getFirst().linkId();
    }

    private int revision(UUID item) {
        return conformance.current(item).orElseThrow().revision();
    }

    private UUID typeIdOf(String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow().id();
    }

    private UUID propertyId(UUID type, String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(type)).findFirst().orElseThrow()
                .properties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }
}
