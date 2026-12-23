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
import org.ntrloc.graph.inventory.item.projection.ItemReadService;
import org.ntrloc.graph.configuration.schema.view.UserSchemaService;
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
import org.ntrloc.graph.configuration.schema.view.user.CreatePropertyView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionPropertyView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Deprecated (docs/ntrloc-schema-evolution-plan.md step 3.2): a create can't set it; an update can't set, change or
// clear it (by the item's own revision, decision 18); its values stay readable. Deprecating makes no revision.
class DeprecatedPropertyIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private StructuralRevisions revisions;

    @Autowired
    private ConformanceRegister conformance;

    @Autowired
    private ItemReadService itemReadService;

    @Autowired
    private UserSchemaService userSchemaService;

    @Autowired
    private UserStore userStore;

    private NtrlocPrincipal admin;
    private String typeName;
    private UUID typeId;
    private UUID embargoed;

    @BeforeEach
    void aBookWithAnEmbargoedFlag() {
        var user = userStore.createUser("Test User", "test-user-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        typeName = "Book " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                new CreatePropertyDefinitionMutation("embargoed", "d", PropertyType.BOOLEAN, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        typeId = typeIdOf(typeName);
        embargoed = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst().orElseThrow()
                .properties().stream().filter(p -> p.name().equals("embargoed")).findFirst().orElseThrow().id();
    }

    @Test
    void aCreate_cantSetIt() {
        deprecate();

        assertThatThrownBy(() -> create(Map.of("title", "New", "embargoed", true)))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors()).singleElement().satisfies(error -> {
                    assertThat(error.path()).isEqualTo("items[0].properties.embargoed");
                    assertThat(error.message()).isEqualTo("'embargoed' is deprecated and can't be set");
                }));
        create(Map.of("title", "New"));
    }

    // Nothing existing stops conforming, so no new revision is made; the value is still there to read.
    @Test
    void deprecating_makesNoRevision_andValuesStayReadable() {
        UUID item = create(Map.of("title", "Old", "embargoed", true));

        deprecate();

        assertThat(revisions.latest(typeId).orElseThrow().revision()).isEqualTo(1);
        assertThat(conformance.current(item).orElseThrow().revision()).isEqualTo(1);
        assertThat(itemReadService.project(new ItemProjectionSpec(typeName, item, null, null, false, false), "http://binary", admin)
                .orElseThrow().properties()).containsEntry("embargoed", true);
    }

    @Test
    void anUpdate_cantSetChangeOrClearIt_butOtherEditsGoOn() {
        UUID held = create(Map.of("embargoed", true));
        UUID unset = create(Map.of("title", "Unset"));
        deprecate();

        update(held, Map.of("title", "Still editable"));

        assertFrozen(() -> update(held, Map.of("embargoed", false)));
        assertFrozen(() -> update(held, Collections.singletonMap("embargoed", null)));
        assertFrozen(() -> update(unset, Map.of("embargoed", true)));
    }

    // The item is still at revision 1 (it lacks "isbn", required from 2), where "embargoed" is plain optional.
    @Test
    void anItemBehind_followsItsOwnRevision_andMayStillChangeIt() {
        UUID item = create(Map.of("embargoed", true));
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, typeId, "isbn", "d", PropertyType.STRING,
                PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false, null)));
        deprecate();

        update(item, Map.of("embargoed", false));

        assertThat(conformance.current(item).orElseThrow().revision()).isEqualTo(1);
    }

    @Test
    void neitherSchema_offersIt_whileNoItemHoldsIt() {
        deprecate();

        assertThat(userSchemaService.getProjectionSchema(admin).items().stream().filter(t -> t.name().equals(typeName)).findFirst()
                .orElseThrow().properties()).extracting(ProjectionPropertyView::name).doesNotContain("embargoed");
        assertThat(userSchemaService.getCreateSchema(admin).items().stream().filter(t -> t.name().equals(typeName)).findFirst().orElseThrow()
                .properties()).extracting(CreatePropertyView::name).doesNotContain("embargoed");
    }

    // Links have no revisions yet, so a link property's rules are its definition's as it is now.
    @Test
    void aLinkProperty_takesTheSameRules() {
        String authorType = "Author " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(authorType, "d", List.of(), null, false, null)));
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(
                new CreatePropertyDefinitionMutation("role", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                List.of(new CreatePerspectiveDefinitionMutation(typeId, "authors", "d", 0, null),
                        new CreatePerspectiveDefinitionMutation(typeIdOf(authorType), "books", "d", 0, null)), List.of())));
        UUID book = create(Map.of("title", "Linked"));
        UUID author = processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, authorType, Map.of())), List.of()), admin)
                .items().getFirst().itemId();
        UUID linkId = link(book, author, Map.of("role", "author"));
        // This link's own "role": the seeded test domain has another link property by that name.
        UUID linkType = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst().orElseThrow()
                .links().get("authors").getFirst().linkId();
        UUID role = schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(linkType)).findFirst().orElseThrow()
                .properties().stream().filter(p -> p.name().equals("role")).findFirst().orElseThrow().id();
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(role, "role", "d", PropertyCardinality.SINGLE,
                PropertyUsage.DEPRECATED, false)));

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkUpdateMutation(linkId, Map.of("role", "editor")))), admin))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors())
                        .extracting(ValidationError::message).containsExactly("'role' is deprecated and can't be changed"));
    }

    // --- Helpers ---

    private void deprecate() {
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(embargoed, "embargoed", "d", PropertyCardinality.SINGLE,
                PropertyUsage.DEPRECATED, false)));
    }

    private static void assertFrozen(org.assertj.core.api.ThrowableAssert.ThrowingCallable write) {
        assertThatThrownBy(write).isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors())
                .extracting(ValidationError::message).containsExactly("'embargoed' is deprecated and can't be changed"));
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

    private UUID typeIdOf(String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow().id();
    }
}
