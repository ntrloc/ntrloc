/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.ImplementTraitMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisionStore.Revision;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Cardinality revisions (docs/ntrloc-schema-evolution-plan.md step 4.3, decision 23): each perspective's link-count
// limits have revisions. A raised minimum or a lowered maximum makes a new one; loosening updates the latest in place.
// A perspective inherited from a trait is the same perspective on every type. A new perspective with a minimum, on
// types that already have items, starts at a revision every one of them meets.
class CardinalityRevisionIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private CardinalityRevisions revisions;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private UserStore userStore;

    private String product;
    private String contributor;

    @BeforeEach
    void productsAndContributors() {
        product = "Product " + UUID.randomUUID();
        contributor = "Contributor " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(product, "d", List.of(), null, false, null),
                new CreateItemDefinitionMutation(contributor, "d", List.of(), null, false, null)));
    }

    @Test
    void aNewPerspective_startsAtRevision1_withItsLimits() {
        link(0, 5, 1, null);

        assertThat(revisions.from(contributors().id(), 1)).containsExactly(new Revision(1, 0, 5));
        assertThat(revisions.from(products().id(), 1)).containsExactly(new Revision(1, 1, null));
    }

    @Test
    void raisingTheMinimum_orLoweringTheMaximum_makesANewRevision() {
        link(0, 5, 0, null);

        setLimits(contributors(), "contributors", 0, 3);
        setLimits(products(), "products", 1, null);

        assertThat(revisions.from(contributors().id(), 1)).containsExactly(new Revision(1, 0, 5), new Revision(2, 0, 3));
        assertThat(revisions.from(products().id(), 1)).containsExactly(new Revision(1, 0, null), new Revision(2, 1, null));
    }

    // No link count allowed before is refused now, so the latest is just brought up to date.
    @Test
    void loosening_updatesTheLatestInPlace() {
        link(1, 3, 0, null);

        setLimits(contributors(), "contributors", 0, 5);

        assertThat(revisions.from(contributors().id(), 1)).containsExactly(new Revision(1, 0, 5));
    }

    @Test
    void aMaximumWhereThereWasNone_isALoweredMaximum() {
        link(0, null, 0, null);

        setLimits(contributors(), "contributors", 0, 10);

        assertThat(revisions.from(contributors().id(), 1)).containsExactly(new Revision(1, 0, null), new Revision(2, 0, 10));
    }

    // Products already exist: none of them has a contributor, so the first revision has no minimum.
    @Test
    void aNewPerspectiveWithAMinimum_onTypesWithItems_startsWithoutTheMinimum() {
        var user = userStore.createUser("Test User", "test-user-" + UUID.randomUUID() + "@example.com", true);
        processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, product, Map.of())), List.of()),
                TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true));

        link(1, 5, 0, null);

        assertThat(revisions.from(contributors().id(), 1)).containsExactly(new Revision(1, 0, 5), new Revision(2, 1, 5));
        assertThat(revisions.from(products().id(), 1)).containsExactly(new Revision(1, 0, null));
    }

    // Both types implement the trait, and so have its one perspective: one set of revisions.
    @Test
    void aPerspectiveDeclaredOnATrait_hasOneSetOfRevisions_sharedByItsTypes() {
        String traitName = "Credited " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateTraitDefinitionMutation(traitName, "d", List.of(), List.of(), null)));
        UUID trait = schemaService.getAdminSchema().traits().stream().filter(t -> t.name().equals(traitName)).findFirst().orElseThrow().id();
        String book = "Book " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(book, "d", List.of(), null, false, null)));
        schemaService.applyMutations(List.of(new ImplementTraitMutation(typeId(product), trait), new ImplementTraitMutation(typeId(book), trait)));
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(trait, "credits", "d", 0, 5),
                new CreatePerspectiveDefinitionMutation(typeId(contributor), "credited", "d", 0, null)), List.of())));
        AdminItemLinkPerspectiveView onProduct = perspective(product, "credits");

        assertThat(perspective(book, "credits").id()).isEqualTo(onProduct.id());
        setLimits(onProduct, "credits", 0, 3);
        assertThat(revisions.from(onProduct.id(), 1)).containsExactly(new Revision(1, 0, 5), new Revision(2, 0, 3));
    }

    // --- Helpers ---

    private void link(int contributorsMin, Integer contributorsMax, int productsMin, Integer productsMax) {
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(typeId(product), "contributors", "d", contributorsMin, contributorsMax),
                new CreatePerspectiveDefinitionMutation(typeId(contributor), "products", "d", productsMin, productsMax)), List.of())));
    }

    private void setLimits(AdminItemLinkPerspectiveView perspective, String name, int min, Integer max) {
        schemaService.applyMutations(List.of(new UpdatePerspectiveDefinitionMutation(perspective.id(), name, perspective.description(), min, max)));
    }

    private AdminItemLinkPerspectiveView contributors() {
        return perspective(product, "contributors");
    }

    private AdminItemLinkPerspectiveView products() {
        return perspective(contributor, "products");
    }

    private AdminItemLinkPerspectiveView perspective(String typeName, String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(typeName)).findFirst().orElseThrow()
                .links().get(name).getFirst();
    }

    private UUID typeId(String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow().id();
    }
}
