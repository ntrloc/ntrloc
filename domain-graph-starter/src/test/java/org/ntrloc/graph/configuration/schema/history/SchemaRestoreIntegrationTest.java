/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.history;

import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.role.RoleService;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.AddPropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateStateMachineMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeletePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.RestoreDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.type.SchemaElementStatusStore;
import org.ntrloc.graph.configuration.schema.type.SchemaElementStatusStore.Entry;
import org.ntrloc.graph.configuration.schema.type.SchemaElementStatusStore.Status;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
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

// Restore (docs/ntrloc-schema-evolution-plan.md step 5.2, decisions 31, 43, 45, 46): a removed element comes back as it
// was, with its id and everything its removal took along, as if added: its revisions follow decision 6.
class SchemaRestoreIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private SchemaRemovals removals;

    @Autowired
    private SchemaElementStatusStore statuses;

    @Autowired
    private StructuralRevisions revisions;

    @Autowired
    private RegisterStoreReader register;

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
    void aRestoredProperty_comesBackWithItsIdAndItsValues() {
        String name = uniqueName("Restore");
        AdminItemDefinitionView type = createType(name, "region", PropertyUsage.OPTIONAL);
        UUID region = propertyId(type, "region");
        UUID item = create(name, Map.of("region", "north"));
        schemaService.applyMutations(List.of(new DeletePropertyDefinitionMutation(region)));

        restore(region);

        assertThat(propertyId(type(name), "region")).isEqualTo(region);
        assertThat(register.committedValues(type.id(), List.of(item)).get(item)).containsEntry(region, "north");
        assertThat(statuses.history(region)).extracting(Entry::status).containsExactly(Status.REMOVED, Status.RESTORED);
        assertThat(statuses.history(region)).extracting(Entry::removalId).doesNotContainNull().containsOnly(statuses.history(region).getFirst().removalId());
        assertThat(removals.all()).noneMatch(r -> r.element().id().equals(region));
    }

    // Decision 43: an optional property joins the latest revision; a required one makes a new revision. Items created
    // while it was removed still meet the revisions they're at.
    @Test
    void aRestoredProperty_isAddedAsAnyNewPropertyIs() {
        String name = uniqueName("Restore");
        AdminItemDefinitionView type = createType(name, "region", PropertyUsage.OPTIONAL);
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, type.id(), "code", "d",
                PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false, null)));
        UUID code = propertyId(type(name), "code");
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, type.id(), "sku", "d",
                PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false, null)));
        UUID sku = propertyId(type(name), "sku");
        int before = revisions.latest(type.id()).orElseThrow().revision();
        schemaService.applyMutations(List.of(new DeletePropertyDefinitionMutation(code), new DeletePropertyDefinitionMutation(sku)));

        restore(code);
        assertThat(revisions.latest(type.id()).orElseThrow().revision()).isEqualTo(before);

        restore(sku);
        assertThat(revisions.latest(type.id()).orElseThrow().revision()).isEqualTo(before + 1);
        assertThat(revisions.judge(type.id(), before, Map.of()).refused()).isFalse();
        assertThat(revisions.judge(type.id(), before, Map.of()).revision()).isEqualTo(before);
    }

    @Test
    void aTakenName_needsANewOne() {
        String name = uniqueName("Restore");
        AdminItemDefinitionView type = createType(name, "region", PropertyUsage.OPTIONAL);
        UUID region = propertyId(type, "region");
        schemaService.applyMutations(List.of(new DeletePropertyDefinitionMutation(region)));
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, type.id(), "region", "d",
                PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false, null)));

        assertThatThrownBy(() -> restore(region)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'region'").hasMessageContaining("restore it under another name");

        schemaService.applyMutations(List.of(new RestoreDefinitionMutation(region, Map.of(region, "old region"))));
        assertThat(propertyId(type(name), "old region")).isEqualTo(region);
        assertThat(type(name).properties()).extracting(AdminPropertyDefinitionView::name).contains("region", "old region");
    }

    // Decision 46: a child waits for its parent.
    @Test
    void aPropertyOfARemovedType_comesBackOnlyAfterItsType() {
        String name = uniqueName("Restore");
        AdminItemDefinitionView type = createType(name, "region", PropertyUsage.OPTIONAL);
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, type.id(), "code", "d",
                PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false, null)));
        UUID region = propertyId(type, "region");
        UUID code = propertyId(type(name), "code");
        schemaService.applyMutations(List.of(new DeletePropertyDefinitionMutation(region)));
        schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(type.id())));

        assertThatThrownBy(() -> restore(region)).hasMessageContaining("item type '" + name + "' is removed");
        assertThatThrownBy(() -> restore(code)).hasMessageContaining("item type '" + name + "' is removed");

        restore(type.id());
        assertThat(type(name).properties()).extracting(AdminPropertyDefinitionView::id).containsExactly(code);
        restore(region);
        assertThat(type(name).properties()).extracting(AdminPropertyDefinitionView::id).containsExactlyInAnyOrder(code, region);
    }

    @Test
    void aLinkType_comesBackWithItsLinks() {
        String product = uniqueName("Product");
        String contributor = uniqueName("Contributor");
        createType(product, "title", PropertyUsage.OPTIONAL);
        createType(contributor, "name", PropertyUsage.OPTIONAL);
        UUID linkType = createLink(product, "contributors", contributor, "products");
        UUID aProduct = create(product, Map.of());
        link(aProduct, create(contributor, Map.of()));
        schemaService.applyMutations(List.of(new DeleteLinkDefinitionMutation(linkType)));

        restore(linkType);

        var contributors = type(product).links().get("contributors").getFirst();
        assertThat(contributors.linkId()).isEqualTo(linkType);
        assertThat(register.countLinksForPerspective(aProduct, contributors.id())).isOne();
        assertThat(type(contributor).links()).containsKey("products");
    }

    // Decisions 46, 48: the type's links, state machines and roles come back with it.
    @Test
    void anItemType_comesBackWithEverythingItsRemovalTook() {
        String product = uniqueName("Product");
        String contributor = uniqueName("Contributor");
        AdminItemDefinitionView type = createType(product, "title", PropertyUsage.OPTIONAL);
        createType(contributor, "name", PropertyUsage.OPTIONAL);
        createLink(product, "contributors", contributor, "products");
        schemaService.applyMutations(List.of(new CreateStateMachineMutation(type.id(), "Approval", null)));
        UUID reader = userStore.createUser("Reader", "restore-" + UUID.randomUUID() + "@example.com", false).id();
        Role viewer = roles.viewer(type.id()).categories(roles.category(type.id())).properties(propertyId(type, "title")).grantToUser(reader);
        schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(type.id())));
        assertThat(grantsOf(viewer.id())).isZero();

        restore(type.id());

        AdminItemDefinitionView back = type(product);
        assertThat(back.id()).isEqualTo(type.id());
        assertThat(back.links()).containsKey("contributors");
        assertThat(type(contributor).links()).containsKey("products");
        assertThat(back.stateMachines()).extracting(m -> m.name()).containsExactly("Approval");
        assertThat(roleService.getRole(viewer.id())).isPresent();
        assertThat(grantsOf(viewer.id())).isPositive();
    }

    @Test
    void aTypeWhoseLinksOtherEndIsRemoved_waitsForThatEnd() {
        String product = uniqueName("Product");
        String contributor = uniqueName("Contributor");
        AdminItemDefinitionView first = createType(product, "title", PropertyUsage.OPTIONAL);
        AdminItemDefinitionView second = createType(contributor, "name", PropertyUsage.OPTIONAL);
        createLink(product, "contributors", contributor, "products");
        schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(first.id())));
        schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(second.id())));

        assertThatThrownBy(() -> restore(first.id())).hasMessageContaining("item type '" + contributor + "' is removed");

        restore(second.id());
        restore(first.id());
        assertThat(type(product).links()).containsKey("contributors");
    }

    // Decision 25: admins see each removal, what it took along, and the element's history.
    @Test
    void removals_listWhatEachTookAlong() {
        String name = uniqueName("Restore");
        AdminItemDefinitionView type = createType(name, "region", PropertyUsage.OPTIONAL);
        schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(type.id())));

        assertThat(removals.all()).filteredOn(r -> r.element().id().equals(type.id())).singleElement().satisfies(r -> {
            assertThat(r.element().kind()).isEqualTo("item-type");
            assertThat(r.restorable()).isTrue();
            assertThat(r.alsoRemoved()).extracting(SchemaRemovals.Element::name).containsExactly("region");
            assertThat(r.history()).extracting(Entry::status).containsExactly(Status.REMOVED);
        });
    }

    // --- Helpers ---

    private void restore(UUID id) {
        schemaService.applyMutations(List.of(new RestoreDefinitionMutation(id, null)));
    }

    private static String uniqueName(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "");
    }

    private AdminItemDefinitionView createType(String name, String property, PropertyUsage usage) {
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(
                new CreatePropertyDefinitionMutation(property, "d", PropertyType.STRING, PropertyCardinality.SINGLE, usage, false)),
                null, false, null)));
        return type(name);
    }

    private UUID createLink(String from, String fromName, String to, String toName) {
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(type(from).id(), fromName, "d", 0, null),
                new CreatePerspectiveDefinitionMutation(type(to).id(), toName, "d", 0, null)), List.of())));
        return type(from).links().get(fromName).getFirst().linkId();
    }

    private AdminItemDefinitionView type(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }

    private static UUID propertyId(AdminItemDefinitionView type, String name) {
        return type.properties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }

    private int grantsOf(UUID roleId) {
        return jdbc.sql("SELECT count(*) FROM category_grant WHERE role_id = :id").param("id", roleId).query(Integer.class).single();
    }

    private UUID create(String typeName, Map<String, Object> values) {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, values)), List.of()), admin())
                .items().getFirst().itemId();
    }

    private void link(UUID product, UUID contributor) {
        processor.process(new MutationRequest(List.of(), List.of(new ItemLinkCreateMutation(
                new ExistingItemReference(product), "contributors", new ExistingItemReference(contributor), Map.of()))), admin());
    }

    private NtrlocPrincipal admin() {
        var root = userStore.findUserByEmail("root@example.com").orElseThrow();
        return TestPrincipals.of(root.id(), root.displayName(), root.email(), Set.of(), true);
    }
}
