package org.ntrloc.graph.db.partition.authorization;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.coordinator.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.Role.Kind;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleLink;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleProperty;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.PropertyContainerKind;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.mutation.AddPropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePropertyGroupDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.security.UserService;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Roles compile to grants (docs/ntrloc-roles-plan.md A.3): what a holder may do follows the role, and
// changes whenever the role, who holds it, or the schema changes.
class RoleCompilationIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private RoleService roleService;

    @Autowired
    private AccessService accessService;

    @Autowired
    private GrantStoreReader grants;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private RoleCompiler compiler;

    @Autowired
    private org.ntrloc.graph.db.partition.authorization.repository.RoleStoreReader roleReader;

    @Autowired
    private UserService userService;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    private UUID category(UUID typeId) {
        return accessService.createCategory("rc-" + UUID.randomUUID(), "d", "ITEM_TYPE", typeId).id();
    }

    private UUID createUser() {
        return userStore.createUser("User", "rc-" + UUID.randomUUID() + "@example.com", false).id();
    }

    private Role viewer(UUID category, List<RoleProperty> properties) {
        return roleService.createRole(new Role(null, fixture.productTypeId(), "Viewer " + UUID.randomUUID(), null, Kind.VIEWER, false,
                Set.of(category), properties, List.of(), Set.of(), Set.of()));
    }

    @Test
    void aViewer_readsItsCategoriesAndProperties_andWritesNothing() {
        UUID category = category(fixture.productTypeId());
        Role role = viewer(category, List.of(RoleProperty.property(fixture.namePropertyId())));
        UUID user = createUser();

        roleService.assign(role.id(), "USER", user);

        assertThat(grants.getGrantedItemReadCategoryIds(user, Set.of())).contains(category);
        assertThat(grants.getPropertyReadGrantsByCategory(user, Set.of()).get(category)).containsExactly(fixture.namePropertyId());
        assertThat(grants.getPropertyWriteGrantsByCategory(user, Set.of())).doesNotContainKey(category);
        assertThat(grants.getGrantedItemDeleteCategoryIds(user, Set.of())).doesNotContain(category);
    }

    @Test
    void anEditor_readsAndWrites_deletesIfItMay_andAddsLinksAsItSays() {
        UUID category = category(fixture.productTypeId());
        Role role = roleService.createRole(new Role(null, fixture.productTypeId(), "Editor " + UUID.randomUUID(), null, Kind.EDITOR, true,
                Set.of(category), List.of(RoleProperty.property(fixture.namePropertyId())),
                List.of(new RoleLink(fixture.productPerspectiveId(), true, true, false, Set.of(),
                        List.of(RoleProperty.property(fixture.rolePropertyId())), List.of())),
                Set.of(), Set.of()));
        UUID user = createUser();

        roleService.assign(role.id(), "USER", user);

        assertThat(grants.getPropertyReadGrantsByCategory(user, Set.of()).get(category)).contains(fixture.namePropertyId());
        assertThat(grants.getPropertyWriteGrantsByCategory(user, Set.of()).get(category)).contains(fixture.namePropertyId());
        assertThat(grants.getGrantedItemDeleteCategoryIds(user, Set.of())).contains(category);
        assertThat(grants.getLinkPerspectiveCreateGrantsByCategory(user, Set.of()).get(category)).contains(fixture.productPerspectiveId());
        assertThat(grants.getLinkPerspectiveDeleteGrantsByCategory(user, Set.of())).doesNotContainKey(category);
        assertThat(grants.getLinkPropertyWriteGrantsByCategory(user, Set.of()).get(category)).contains(fixture.rolePropertyId());
    }

    // Link properties an editor only sets when adding a link it can read, but not change on existing links.
    @Test
    void anEditor_writesTheLinkPropertiesItEdits_notThoseItOnlySetsWhenAdding() {
        UUID category = category(fixture.productTypeId());
        Role role = roleService.createRole(new Role(null, fixture.productTypeId(), "Editor " + UUID.randomUUID(), null, Kind.EDITOR,
                false, Set.of(category), List.of(),
                List.of(new RoleLink(fixture.productPerspectiveId(), true, false, false, Set.of(), List.of(),
                        List.of(RoleProperty.property(fixture.rolePropertyId())))),
                Set.of(), Set.of()));
        UUID user = createUser();

        roleService.assign(role.id(), "USER", user);

        assertThat(grants.getLinkPerspectiveCreateGrantsByCategory(user, Set.of()).get(category)).contains(fixture.productPerspectiveId());
        assertThat(grants.getLinkPropertyWriteGrantsByCategory(user, Set.of()).getOrDefault(category, Set.of()))
                .doesNotContain(fixture.rolePropertyId());
    }

    // A changeset's roles are compiled in memory, never stored (docs/ntrloc-changesets-plan.md step 5.3): given live's
    // roles, that gives exactly the grants live stores for them.
    @Test
    void compiledInMemory_liveRolesGiveTheGrantsLiveStores() {
        UUID category = category(fixture.productTypeId());
        UUID user = createUser();
        UUID group = userGroupStore.createUserGroup("rc-" + UUID.randomUUID()).id();
        Role editor = roleService.createRole(new Role(null, fixture.productTypeId(), "Editor " + UUID.randomUUID(), null, Kind.EDITOR, true,
                Set.of(category), List.of(RoleProperty.property(fixture.namePropertyId())),
                List.of(new RoleLink(fixture.productPerspectiveId(), true, true, false, Set.of(),
                        List.of(RoleProperty.property(fixture.rolePropertyId())), List.of())),
                Set.of(), Set.of()));
        Role creator = roleService.createRole(new Role(null, fixture.productTypeId(), "Creator " + UUID.randomUUID(), null, Kind.CREATOR,
                false, Set.of(), List.of(RoleProperty.property(fixture.namePropertyId())), List.of(), Set.of(), Set.of()));
        roleService.assign(editor.id(), "USER", user);
        roleService.assign(editor.id(), "USER_GROUP", group);
        roleService.assign(creator.id(), "USER_GROUP", group);

        var stored = grants.getGrantsView().rows();
        var compiled = compiler.grantsView(roleReader.getAllRoles(), roleReader.getAllAssignments(), schemaService.getAdminSchema()).rows();

        assertThat(compiled.itemTypeGrants()).containsExactlyInAnyOrderElementsOf(stored.itemTypeGrants());
        assertThat(compiled.categoryGrants()).containsExactlyInAnyOrderElementsOf(stored.categoryGrants());
        assertThat(compiled.propertyGrants()).containsExactlyInAnyOrderElementsOf(stored.propertyGrants());
        assertThat(compiled.linkPropertyGrants()).containsExactlyInAnyOrderElementsOf(stored.linkPropertyGrants());
        assertThat(compiled.linkPerspectiveGrants()).containsExactlyInAnyOrderElementsOf(stored.linkPerspectiveGrants());
        assertThat(compiled.transitionGrants()).containsExactlyInAnyOrderElementsOf(stored.transitionGrants());
        assertThat(compiled.stateMachineStartGrants()).containsExactlyInAnyOrderElementsOf(stored.stateMachineStartGrants());
        assertThat(compiled.categoryGrants()).isNotEmpty();
    }

    @Test
    void aCreator_compilesToNoCategoryGrants() {
        Role role = roleService.createRole(new Role(null, fixture.productTypeId(), "Creator " + UUID.randomUUID(), null, Kind.CREATOR,
                false, Set.of(), List.of(RoleProperty.property(fixture.namePropertyId())), List.of(), Set.of(), Set.of()));
        UUID user = createUser();

        roleService.assign(role.id(), "USER", user);

        assertThat(grants.getGrantedItemReadCategoryIds(user, Set.of())).isEmpty();
        assertThat(grants.getPropertyReadGrantsByCategory(user, Set.of())).isEmpty();
    }

    @Test
    void aGroupsMembers_holdWhatTheGroupHolds() {
        UUID category = category(fixture.productTypeId());
        Role role = viewer(category, List.of());
        UUID group = userGroupStore.createUserGroup("rc-" + UUID.randomUUID()).id();

        roleService.assign(role.id(), "USER_GROUP", group);

        assertThat(grants.getGrantedItemReadCategoryIds(createUser(), Set.of(group))).contains(category);
    }

    @Test
    void unassigning_orDeletingTheRole_takesItsGrantsAway() {
        UUID category = category(fixture.productTypeId());
        Role role = viewer(category, List.of());
        UUID user = createUser();
        UUID other = createUser();
        roleService.assign(role.id(), "USER", user);
        roleService.assign(role.id(), "USER", other);

        roleService.unassign(role.id(), "USER", user);
        assertThat(grants.getGrantedItemReadCategoryIds(user, Set.of())).doesNotContain(category);
        assertThat(grants.getGrantedItemReadCategoryIds(other, Set.of())).contains(category);

        roleService.deleteRole(role.id());
        assertThat(grants.getGrantedItemReadCategoryIds(other, Set.of())).doesNotContain(category);
    }

    @Test
    void updatingARole_recompilesItsGrants() {
        UUID first = category(fixture.productTypeId());
        UUID second = category(fixture.productTypeId());
        Role role = viewer(first, List.of());
        UUID user = createUser();
        roleService.assign(role.id(), "USER", user);

        roleService.updateRole(new Role(role.id(), role.itemTypeId(), role.name(), null, Kind.VIEWER, false, Set.of(second),
                List.of(), List.of(), Set.of(), Set.of()));

        assertThat(grants.getGrantedItemReadCategoryIds(user, Set.of())).contains(second).doesNotContain(first);
    }

    @Test
    void deletingAHolder_removesTheirAssignment() {
        Role role = viewer(category(fixture.productTypeId()), List.of());
        UUID user = createUser();
        roleService.assign(role.id(), "USER", user);

        userService.deleteUser(user);

        assertThat(roleService.getAssignments(role.id())).isEmpty();
    }

    // A role including a property group includes what's added to the group later: applying the schema change
    // compiles every role again.
    @Test
    void aPropertyGroup_includesPropertiesAddedToItLater() {
        String name = "RoleCompilationType" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(), null, false, null, List.of(),
                List.of(new CreatePropertyGroupDefinitionMutation("trade", "d",
                        List.of(new CreatePropertyDefinitionMutation("territory", "d", PropertyType.STRING, PropertyCardinality.SINGLE,
                                PropertyUsage.OPTIONAL, false)), List.of())), null)));
        AdminItemDefinitionView type = findType(name);
        UUID groupId = type.groups().getFirst().id();
        UUID category = category(type.id());
        Role role = roleService.createRole(new Role(null, type.id(), "Trade viewer", null, Kind.VIEWER, false, Set.of(category),
                List.of(RoleProperty.group(groupId)), List.of(), Set.of(), Set.of()));
        UUID user = createUser();
        roleService.assign(role.id(), "USER", user);
        assertThat(grants.getPropertyReadGrantsByCategory(user, Set.of()).get(category)).hasSize(1);

        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.GROUP, groupId, "discount", "d",
                PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false, null)));

        UUID discount = findType(name).groups().getFirst().properties().stream()
                .filter(p -> p.name().equals("discount")).findFirst().orElseThrow().id();
        assertThat(grants.getPropertyReadGrantsByCategory(user, Set.of()).get(category)).hasSize(2).contains(discount);
    }

    private AdminItemDefinitionView findType(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }
}
