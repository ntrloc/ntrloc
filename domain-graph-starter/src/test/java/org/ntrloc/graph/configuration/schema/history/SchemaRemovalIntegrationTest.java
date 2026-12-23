/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.history;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.role.RoleService;
import org.ntrloc.graph.configuration.access.role.RoleValidator.InvalidRoleException;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.AddPropertyGroupDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateStateMachineMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateStateMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateTransitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeletePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateView;
import org.ntrloc.graph.configuration.schema.type.SchemaElementStatusStore;
import org.ntrloc.graph.configuration.schema.type.SchemaElementStatusStore.Entry;
import org.ntrloc.graph.configuration.schema.type.SchemaElementStatusStore.Status;
import org.ntrloc.graph.configuration.schema.revision.SchemaRevisionStore;
import org.ntrloc.graph.inventory.item.RegisterStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Removal marks (docs/ntrloc-schema-evolution-plan.md step 5.1, decisions 44, 47, 48): nothing removed from the schema is
// deleted. It leaves every view, everything that goes with it is marked by the same removal, and each element gets a
// status entry.
class SchemaRemovalIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private SchemaElementStatusStore statuses;

    @Autowired
    private SchemaRevisionStore schemaRevisions;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private RoleService roleService;

    @Autowired
    private TestRoles roles;

    @Autowired
    private UserStore userStore;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void aRemovedProperty_staysMarked_withAStatusEntry() {
        AdminItemDefinitionView type = createType("Removal " + UUID.randomUUID(), "region");
        UUID region = propertyId(type, "region");

        schemaService.applyMutations(List.of(new DeletePropertyDefinitionMutation(region)));

        assertThat(type(type.name()).properties()).isEmpty();
        assertThat(removalOf("schema_property", region)).isNotNull();
        assertThat(statuses.history(region)).singleElement().satisfies(e -> {
            assertThat(e.kind()).isEqualTo("property");
            assertThat(e.status()).isEqualTo(Status.REMOVED);
            assertThat(e.removalId()).isEqualTo(removalOf("schema_property", region));
            assertThat(e.schemaRevision()).isEqualTo(schemaRevisions.current());
        });
    }

    // An item type takes its properties, groups, state machines (states, transitions) and links along: one removal.
    @Test
    void removingAnItemType_marksEverythingThatGoesWithIt_asOneRemoval() {
        AdminItemDefinitionView type = createType("Removal " + UUID.randomUUID(), "title");
        AdminItemDefinitionView other = createType("Removal " + UUID.randomUUID(), "name");
        schemaService.applyMutations(List.of(
                new AddPropertyGroupDefinitionMutation(PropertyContainerKind.ITEM, type.id(), "details", "d", List.of(), List.of()),
                new CreateStateMachineMutation(type.id(), "Approval", null),
                new CreateLinkDefinitionMutation(List.of(), List.of(
                        new CreatePerspectiveDefinitionMutation(type.id(), "others", "d", 0, null),
                        new CreatePerspectiveDefinitionMutation(other.id(), "owners", "d", 0, null)), List.of())));
        UUID machine = type(type.name()).stateMachines().getFirst().id();
        schemaService.applyMutations(List.of(new CreateStateMutation(machine, "Draft", null, null, null, null)));
        UUID draft = state(type.name(), "Draft").id();
        schemaService.applyMutations(List.of(new CreateTransitionMutation(state(type.name(), "START").id(), draft, "begin", null, null, null, null,
                null, null)));
        AdminItemDefinitionView full = type(type.name());
        var others = full.links().get("others").getFirst();
        List<UUID> along = List.of(propertyId(full, "title"), full.groups().getFirst().id(), machine, draft,
                state(type.name(), "START").transitions().getFirst().id(), others.linkId(), others.id(),
                type(other.name()).links().get("owners").getFirst().id());

        schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(type.id())));

        UUID removal = removalOf("schema_item", type.id());
        assertThat(along).allSatisfy(id -> assertThat(statuses.history(id)).extracting(Entry::removalId).containsExactly(removal));
        assertThat(type(other.name()).links()).isNull();
        assertThat(schemaService.getAdminSchema().items()).extracting(AdminItemDefinitionView::id).doesNotContain(type.id());
    }

    @Test
    void aRemovedName_canBeTakenAgain() {
        String name = "Removal " + UUID.randomUUID();
        AdminItemDefinitionView first = createType(name, "title");
        String traitName = "Removal trait " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateTraitDefinitionMutation(traitName, "d", List.of(), List.of(), null)));
        UUID trait = schemaService.getAdminSchema().traits().stream().filter(t -> t.name().equals(traitName)).findFirst().orElseThrow().id();

        schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(first.id()), new DeleteTraitDefinitionMutation(trait)));
        AdminItemDefinitionView second = createType(name, "title");
        schemaService.applyMutations(List.of(new CreateTraitDefinitionMutation(traitName, "d", List.of(), List.of(), null)));

        assertThat(second.id()).isNotEqualTo(first.id());
        assertThat(schemaService.getAdminSchema().traits()).filteredOn(t -> t.name().equals(traitName)).singleElement()
                .satisfies(t -> assertThat(t.id()).isNotEqualTo(trait));
    }

    // Decision 30: nothing may use a removed element, though its row is still there.
    @Test
    void aRoleCantNameARemovedProperty() {
        AdminItemDefinitionView type = createType("Removal " + UUID.randomUUID(), "region");
        UUID region = propertyId(type, "region");
        schemaService.applyMutations(List.of(new DeletePropertyDefinitionMutation(region)));

        assertThatThrownBy(() -> roles.editor(type.id()).categories(roles.category(type.id())).properties(region).create())
                .isInstanceOf(InvalidRoleException.class);
    }

    // A removed type's roles go with it, dormant: out of sight, and granting nothing.
    @Test
    void aRemovedItemTypesRoles_areDormant() {
        AdminItemDefinitionView type = createType("Removal " + UUID.randomUUID(), "region");
        UUID reader = userStore.createUser("Reader", "removal-" + UUID.randomUUID() + "@example.com", false).id();
        Role viewer = roles.viewer(type.id()).categories(roles.category(type.id())).properties(propertyId(type, "region")).grantToUser(reader);
        assertThat(grantsOf(viewer.id())).isPositive();

        schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(type.id())));

        assertThat(roleService.getRole(viewer.id())).isEmpty();
        assertThat(grantsOf(viewer.id())).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM authorization_role WHERE id = :id").param("id", viewer.id()).query(Integer.class).single())
                .isOne();
    }

    // Decision 30: a link type goes at once, links or not; its links and their values stay in the register, out of sight.
    @Test
    void removingALinkTypeWithLinks_keepsTheLinksAndTheirValues() {
        String product = "Product" + UUID.randomUUID().toString().replace("-", "");
        String contributor = "Contributor" + UUID.randomUUID().toString().replace("-", "");
        createType(product, "title");
        createType(contributor, "name");
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(
                new CreatePropertyDefinitionMutation("role", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                List.of(new CreatePerspectiveDefinitionMutation(type(product).id(), "contributors", "d", 0, null),
                        new CreatePerspectiveDefinitionMutation(type(contributor).id(), "products", "d", 0, null)), List.of())));
        UUID linkType = type(product).links().get("contributors").getFirst().linkId();
        UUID aProduct = create(product);
        UUID link = processor.process(new MutationRequest(List.of(), List.of(new ItemLinkCreateMutation(
                new ExistingItemReference(aProduct), "contributors", new ExistingItemReference(create(contributor)), Map.of("role", "author")))), admin())
                .itemLinks().getFirst().linkId();

        schemaService.applyMutations(List.of(new DeleteLinkDefinitionMutation(linkType)));

        assertThat(type(product).links()).isNull();
        assertThat(jdbc.sql("""
                        SELECT lp.properties ->> (SELECT id::text FROM schema_property WHERE parent_link_id = :type)
                        FROM register_item_item_link rl JOIN %s lp ON lp.register_link_id = rl.id
                        WHERE rl.link_id = :link AND rl.state = 'COMMITTED'""".formatted(RegisterStore.linkTableNameFor(linkType)))
                .param("type", linkType).param("link", link).query(String.class).single()).isEqualTo("author");

        processor.process(new MutationRequest(List.of(new ItemDeleteMutation(aProduct)), List.of()), admin());
    }

    // --- Helpers ---

    private AdminItemDefinitionView createType(String name, String property) {
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(
                new CreatePropertyDefinitionMutation(property, "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        return type(name);
    }

    private AdminItemDefinitionView type(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }

    private AdminStateView state(String typeName, String name) {
        return type(typeName).stateMachines().getFirst().states().stream().filter(s -> s.name().equals(name) || s.kind().equals(name))
                .findFirst().orElseThrow();
    }

    private static UUID propertyId(AdminItemDefinitionView type, String name) {
        return type.properties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }

    private UUID removalOf(String table, UUID id) {
        return jdbc.sql("SELECT removal_id FROM " + table + " WHERE id = :id").param("id", id).query(UUID.class).single();
    }

    private int grantsOf(UUID roleId) {
        return jdbc.sql("SELECT count(*) FROM category_grant WHERE role_id = :id").param("id", roleId).query(Integer.class).single();
    }

    private UUID create(String typeName) {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), admin())
                .items().getFirst().itemId();
    }

    private NtrlocPrincipal admin() {
        var root = userStore.findUserByEmail("root@example.com").orElseThrow();
        return TestPrincipals.of(root.id(), root.displayName(), root.email(), Set.of(), true);
    }
}
