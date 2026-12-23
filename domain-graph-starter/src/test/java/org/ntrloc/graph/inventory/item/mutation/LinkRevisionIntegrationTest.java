/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ValidationError;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.conformance.LinkConformanceRegister;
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

// Link revisions (docs/ntrloc-schema-evolution-plan.md step 4.1, decisions 22 and 24): a link type's property
// definitions have revisions as an item type's do, and each link records the newest one its values meet. A link's
// writes are judged by its own revision, as an item's are (decision 12): edits in place are lenient, setting what its
// revision lacks is a move, and a write that completes it moves it up. Product and Contributor, linked; a role
// becomes required.
class LinkRevisionIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private StructuralRevisions revisions;

    @Autowired
    private LinkConformanceRegister linkConformance;

    @Autowired
    private UserStore userStore;

    private NtrlocPrincipal admin;
    private String product;
    private String contributor;
    private UUID linkType;
    private UUID role;
    private UUID note;

    @BeforeEach
    void productsAndContributors_linkedWithAnOptionalRoleAndNote() {
        var user = userStore.createUser("Test User", "test-user-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        product = "Product " + UUID.randomUUID();
        contributor = "Contributor " + UUID.randomUUID();
        schemaService.applyMutations(List.of(
                new CreateItemDefinitionMutation(product, "d", List.of(), null, false, null),
                new CreateItemDefinitionMutation(contributor, "d", List.of(), null, false, null)));
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(
                new CreatePropertyDefinitionMutation("role", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                new CreatePropertyDefinitionMutation("note", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                List.of(new CreatePerspectiveDefinitionMutation(typeId(product), "contributors", "d", 0, 5),
                        new CreatePerspectiveDefinitionMutation(typeId(contributor), "products", "d", 1, null)), List.of())));
        // This link type's own: other link types may have properties by these names.
        linkType = schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(product)).findFirst().orElseThrow()
                .links().get("contributors").getFirst().linkId();
        var link = schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(linkType)).findFirst().orElseThrow();
        role = link.properties().stream().filter(p -> p.name().equals("role")).findFirst().orElseThrow().id();
        note = link.properties().stream().filter(p -> p.name().equals("note")).findFirst().orElseThrow().id();
    }

    @Test
    void aLinkTypeHasRevisions_andOnlyATighteningMakesANewOne() {
        assertThat(latest()).isEqualTo(1);

        addLinkProperty("credit", PropertyUsage.OPTIONAL);
        assertThat(latest()).isEqualTo(1);

        requireRole();
        assertThat(latest()).isEqualTo(2);
    }

    // Deleting the contributor takes its link with it (the link alone can't go: a contributor needs a product).
    @Test
    void aNewLink_isAtItsTypesLatest_andGoesWhenItsDeleted() {
        requireRole();
        MutationResponse linked = linked(Map.of("role", "author"));
        UUID link = linked.itemLinks().getFirst().linkId();

        assertThat(revision(link)).isEqualTo(2);

        processor.process(new MutationRequest(List.of(new ItemDeleteMutation(linked.items().get(1).itemId())), List.of()), admin);
        assertThat(linkConformance.current(link)).isEmpty();
    }

    // The link lacks the role its type now requires; editing its note leaves it where it is.
    @Test
    void aLinkBehind_canBeEditedInPlace_andStaysThere() {
        UUID link = link(Map.of("note", "first edition"));
        requireRole();

        update(link, Map.of("note", "second edition"));

        assertThat(revision(link)).isEqualTo(1);
    }

    @Test
    void aWriteThatCompletesIt_movesItUp() {
        UUID link = link(Map.of());
        requireRole();

        update(link, Map.of("role", "editor"));

        assertThat(revision(link)).isEqualTo(2);
    }

    // "credit" belongs to revision 2, which this link doesn't otherwise meet: no partial conformance.
    @Test
    void aPropertyItsRevisionDoesntHave_isRefused_namingWhatTheLinkLacks() {
        UUID link = link(Map.of());
        requireRole();
        addLinkProperty("credit", PropertyUsage.OPTIONAL);

        assertThatThrownBy(() -> update(link, Map.of("credit", "cover art")))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors()).singleElement().satisfies(error -> {
                    assertThat(error.path()).isEqualTo("itemLinks[0].properties.credit");
                    assertThat(error.message()).isEqualTo("'credit' isn't part of this link's revision 1; it can be set once the link meets"
                            + " revision 2, which needs: 'role' is required");
                }));

        update(link, Map.of("credit", "cover art", "role", "illustrator"));
        assertThat(revision(link)).isEqualTo(2);
    }

    // A note made required on create can't be cleared from a link at the latest; a link still at revision 1, where it
    // was plain optional, may clear it (decision 18, for links).
    @Test
    void writeRules_comeFromTheLinksOwnRevision() {
        UUID current = link(Map.of("note", "kept"));
        UUID behind = link(Map.of("note", "cleared"));
        requireRole();
        update(current, Map.of("role", "author"));
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(note, "note", "d", PropertyCardinality.SINGLE,
                PropertyUsage.REQUIRED_ON_CREATE, false)));

        update(behind, Collections.singletonMap("note", null));
        assertThatThrownBy(() -> update(current, Collections.singletonMap("note", null)))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors())
                        .extracting(ValidationError::message).containsExactly("'note' can't be cleared once set"));
    }

    // --- Helpers ---

    private void requireRole() {
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(role, "role", "d", PropertyCardinality.SINGLE,
                PropertyUsage.REQUIRED, false)));
    }

    private void addLinkProperty(String name, PropertyUsage usage) {
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM_LINK, linkType, name, "d", PropertyType.STRING,
                PropertyCardinality.SINGLE, usage, false, null)));
    }

    private UUID link(Map<String, Object> properties) {
        return linked(properties).itemLinks().getFirst().linkId();
    }

    // A new product and contributor, linked.
    private MutationResponse linked(Map<String, Object> properties) {
        return processor.process(new MutationRequest(List.of(
                new ItemCreateMutation("p", product, Map.of()), new ItemCreateMutation("c", contributor, Map.of())), List.of(
                new ItemLinkCreateMutation(new NewItemReference("p"), "contributors", new NewItemReference("c"), properties))), admin);
    }

    private void update(UUID link, Map<String, Object> properties) {
        processor.process(new MutationRequest(List.of(), List.of(new ItemLinkUpdateMutation(link, properties))), admin);
    }

    private int revision(UUID link) {
        return linkConformance.current(link).orElseThrow().revision();
    }

    private int latest() {
        return revisions.latest(linkType).orElseThrow().revision();
    }

    private UUID typeId(String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow().id();
    }
}
