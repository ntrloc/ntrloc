package org.ntrloc.graph.mutation;

import org.ntrloc.graph.projection.ProjectionEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.UpdatePerspectiveDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.TargetEntityView;
import org.ntrloc.graph.db.partition.authorization.UserSchemaService;
import org.ntrloc.graph.db.partition.schema.definition.view.user.UserItemTypeView;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.ntrloc.graph.principal.TestPrincipals;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Covers the family-tree scenario that motivated dropping schema_entity_link_perspective's old
// UNIQUE(entity_id, link_definition_id): Alice is the mother of Bob and Charlie (a self-link with two
// differently-named perspectives on Person), and Bob and Charlie are siblings of each other (a
// symmetric self-link: one perspective on Person, which both siblings share). Also covers
// SchemaMutationValidation.requirePerspectiveNameAvailable: a perspective name appears once per item
// type, so a link's two sides can't share one -- that's a symmetric link.
class SelfLinkIntegrationTest extends AbstractIntegrationTest {

    // Not static/final: needs a real, backed security_user row now that ledger_entry.created_by
    // (Part E) has a NOT NULL FK to security_user.id -- created fresh per test in setUp() via the
    // already-autowired userStore, which a static initializer can't reach.
    private NtrlocPrincipal SOME_PRINCIPAL;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired

    private ProjectionEngine projectionEngine;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private SelfLinkTestDomainInitializer fixture;

    @Autowired
    private UserSchemaService userSchemaService;

    @Autowired
    private UserStore userStore;

    @BeforeEach
    void setUpSomePrincipal() {
        var user = userStore.createUser("Test User", "sli-test-user-" + UUID.randomUUID() + "@example.com", true);
        SOME_PRINCIPAL = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
    }

    private UUID createPerson() {
        MutationResponse response = processor.process(
                new MutationRequest(List.of(new ItemCreateMutation(null, "SelfLinkPerson", Map.of())), List.of()),
                SOME_PRINCIPAL);
        return response.items().get(0).itemId();
    }

    private List<UUID> linkedItemIds(UUID personId, String perspectiveName) {
        var projected = projectionEngine.projectOne(fixture.personTypeId(), personId, "http://binary").orElseThrow();
        return projected.links().getOrDefault(perspectiveName, List.of()).stream()
                .map(link -> link.item().itemId())
                .toList();
    }

    @Test
    void familyTree_asymmetricMotherChildrenAndSymmetricSiblingSelfLinks_resolveFromBothSides() {
        UUID alice = createPerson();
        UUID bob = createPerson();
        UUID charlie = createPerson();

        processor.process(new MutationRequest(List.of(), List.of(
                new LinkCreateMutation(
                        new LinkEndpointReference("children", new ExistingItemReference(alice)),
                        new LinkEndpointReference("mother", new ExistingItemReference(bob)),
                        Map.of()),
                new LinkCreateMutation(
                        new LinkEndpointReference("children", new ExistingItemReference(alice)),
                        new LinkEndpointReference("mother", new ExistingItemReference(charlie)),
                        Map.of()),
                new LinkCreateMutation(
                        new LinkEndpointReference("sibling", new ExistingItemReference(bob)),
                        new LinkEndpointReference("sibling", new ExistingItemReference(charlie)),
                        Map.of()))), SOME_PRINCIPAL);

        assertThat(linkedItemIds(alice, "children")).containsExactlyInAnyOrder(bob, charlie);
        assertThat(linkedItemIds(bob, "mother")).containsExactly(alice);
        assertThat(linkedItemIds(charlie, "mother")).containsExactly(alice);
        assertThat(linkedItemIds(bob, "sibling")).containsExactly(charlie);
        assertThat(linkedItemIds(charlie, "sibling")).containsExactly(bob);
    }

    @Test
    void aSymmetricLink_hasOnePerspective_sharedByBothSides_andItsOwnTypeAsTarget() {
        var sibling = person().links().get("sibling");

        assertThat(sibling).hasSize(1);
        assertThat(sibling.getFirst().symmetric()).isTrue();
        assertThat(sibling.getFirst().targets()).extracting(TargetEntityView::name).containsExactly("SelfLinkPerson");
        assertThat(person().links().get("mother").getFirst().symmetric()).isFalse();

        // What a user sees: the far side calls it the same.
        UserItemTypeView person = userSchemaService.getSchema(SOME_PRINCIPAL).items().stream()
                .filter(t -> t.name().equals("SelfLinkPerson")).findFirst().orElseThrow();
        assertThat(person.links().get("sibling").reverse()).isEqualTo("sibling");
        assertThat(person.links().get("mother").reverse()).isEqualTo("children");
    }

    @Test
    void twoPerspectivesWithOneNameOnOneType_areRefused_thatsASymmetricLink() {
        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(fixture.personTypeId(), "cousin", "d", 0, null),
                new CreatePerspectiveDefinitionMutation(fixture.personTypeId(), "cousin", "d", 0, null))))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Both sides of this link call it 'cousin'");
        assertThat(person().links()).doesNotContainKey("cousin");
    }

    @Test
    void renamingOneSideToTheOthersName_isRefused() {
        UUID children = person().links().get("children").getFirst().id();

        assertThatThrownBy(() -> schemaService.applyMutations(List.of(
                new UpdatePerspectiveDefinitionMutation(children, "mother", "d", 0, null))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is already a link perspective");
    }

    private AdminItemDefinitionView person() {
        return schemaService.getAdminSchema().items().stream()
                .filter(i -> i.id().equals(fixture.personTypeId())).findFirst().orElseThrow();
    }

    @Test
    void perspectiveName_usedTwiceOnTheSameItemTypeByDifferentLinks_throws() {
        UUID otherTypeId = createOtherItemType();

        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(fixture.personTypeId(), "mother", "d", 0, 1),
                new CreatePerspectiveDefinitionMutation(otherTypeId, "child", "d", 0, null))))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is already a link perspective");
    }

    private UUID createOtherItemType() {
        String name = "SelfLinkOther-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(), null, false, null)));
        return schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(name)).findFirst().orElseThrow().id();
    }
}
