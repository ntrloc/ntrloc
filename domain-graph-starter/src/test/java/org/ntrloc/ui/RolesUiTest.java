package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.ui.UiTestData.property;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.db.partition.authorization.AccessService;
import org.ntrloc.graph.db.partition.authorization.RoleService;
import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.Role.Kind;
import org.ntrloc.graph.db.partition.authorization.repository.Role.LinkCover;
import org.ntrloc.graph.db.partition.authorization.repository.Role.PropertyCover;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The Roles tab, end to end: each kind of role shows every property and link of its item type with what it
 * grants, and an admin changes who holds a role by choosing groups and users. A Book (title, and a required
 * code) may have one Cover; a Cover needs its Book. Both types and their categories are shared and never
 * changed; every test makes its own roles, groups and users.
 */
class RolesUiTest extends AbstractUiIntegrationTest {

    private static final String BOOK = "UiRoleBook";
    private static final String COVER = "UiRoleCover";
    private static UUID bookTypeId;
    private static UUID coverTypeId;
    private static UUID titleId;
    private static UUID bookCoverLink; // Book's "cover" link list
    private static UUID published;
    private static UUID drafted;
    private static UUID approvedCover;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private AccessService accessService;

    @Autowired
    private RoleService roleService;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    private final String tag = UUID.randomUUID().toString().substring(0, 8);

    private RolesPage roles;

    @BeforeEach
    void createBooksAndCoversOnce() {
        if (bookTypeId != null) return;
        var book = testData.createItemType(BOOK, null, List.of(
                property("title", PropertyType.STRING),
                property("code", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED)), List.of());
        bookTypeId = book.id();
        titleId = UiTestData.propertyId(book, "title");
        coverTypeId = testData.createItemType(COVER, null, List.of(property("caption", PropertyType.STRING)), List.of()).id();
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(bookTypeId, "cover", "d", 0, 1),
                new CreatePerspectiveDefinitionMutation(coverTypeId, "book", "d", 1, 1)))));
        bookCoverLink = testData.itemType(BOOK).links().get("cover").getFirst().id();
        published = accessService.createCategory("Published", "", "ITEM_TYPE", bookTypeId).id();
        drafted = accessService.createCategory("Drafted", "", "ITEM_TYPE", bookTypeId).id();
        approvedCover = accessService.createCategory("Approved", "", "ITEM_TYPE", coverTypeId).id();
    }

    // Opened after the test's roles exist: the tab loads them once.
    private RolesPage openRoles() {
        openAdminUiAs(admin(), "/access");
        roles = RolesPage.open(driver);
        return roles.itemType(BOOK);
    }

    private UUID newGroup(String name) {
        return userGroupStore.createUserGroup(name + " " + tag).id();
    }

    private UserStore.UserRow newUser(String name) {
        return userStore.createUser(name + " " + tag, "ui-roles-" + UUID.randomUUID() + "@example.com", false);
    }

    private Role role(String name, Kind kind, boolean canDelete, Set<UUID> categories, List<PropertyCover> properties,
                      List<LinkCover> links, UUID... groups) {
        Role role = roleService.createRole(new Role(null, bookTypeId, name + " " + tag, "A role for " + name, kind,
                canDelete, categories, properties, links, Set.of(), Set.of()));
        for (UUID group : groups) roleService.assign(role.id(), "USER_GROUP", group);
        return role;
    }

    private Set<UUID> holders(Role role) {
        return Set.copyOf(roleService.getAssignments(role.id()).stream().map(Role.Assignment::principalId).toList());
    }

    @Test
    void aCreatorRole_showsEveryPropertyAndLink_onWhereItGrantsThem() {
        UUID group = newGroup("Book setup");
        var user = newUser("Feed");
        Role role = role("Book setup", Kind.CREATOR, false, Set.of(), List.of(), List.of());
        roleService.assign(role.id(), "USER", user.id());
        roleService.assign(role.id(), "USER_GROUP", group);

        openRoles().kind("Creators").role(role.name());

        // Groups before users, whichever was assigned first.
        assertThat(roles.holders()).containsExactly("G Book setup " + tag, "U Feed " + tag);
        assertThat(roles.hasSection("Categories")).isFalse();
        assertThat(roles.columns("Properties")).containsExactly("Name", "Description", "Limit", "Select", "Granted");
        // A required property is always on for a creator: the schema needs it set.
        assertThat(roles.propertyGrants()).containsExactly(Map.entry("title", false), Map.entry("code", true));
        assertThat(roles.link("cover").switches()).containsExactly(Map.entry("Granted", false));
        assertThat(roles.anySwitchEditable()).isFalse();
    }

    @Test
    void aViewerRole_showsItsCategories_andOnlyWhetherEachThingIsSeen() {
        Role role = role("Readers", Kind.VIEWER, false, Set.of(published), List.of(PropertyCover.property(titleId)),
                List.of(new LinkCover(bookCoverLink, false, false, Set.of(), List.of())), newGroup("Readers"));

        openRoles().kind("Viewers").role(role.name());

        assertThat(roles.categories()).containsExactly("Published");
        assertThat(roles.columns("Properties")).containsExactly("Name", "Description", "Granted");
        // Nothing is implied for a viewer: a required property is seen only if granted.
        assertThat(roles.propertyGrants()).containsExactly(Map.entry("title", true), Map.entry("code", false));
        assertThat(roles.link("cover").switches()).containsExactly(Map.entry("Granted", true));
        assertThat(roles.hasSection("Delete")).isFalse();
    }

    @Test
    void anEditorRole_showsWhichLinksItAddsOrRemoves_whereTo_andWhetherItDeletes() {
        Role role = role("Stewards", Kind.EDITOR, true, Set.of(published, drafted), List.of(PropertyCover.property(titleId)),
                List.of(new LinkCover(bookCoverLink, true, false, Set.of(approvedCover), List.of())), newGroup("Stewards"));

        openRoles().kind("Editors").role(role.name());

        assertThat(roles.categories()).containsExactlyInAnyOrder("Published", "Drafted");
        assertThat(roles.columns("Links")).containsExactly("Name", "Description", "Limit", "Add", "Remove", "Granted");
        var cover = roles.link("cover");
        assertThat(cover.limit()).containsExactly("Approved");
        assertThat(cover.switches()).containsExactly(Map.entry("Add", true), Map.entry("Remove", false), Map.entry("Granted", true));
        assertThat(roles.canDelete()).isTrue();
    }

    @Test
    void eachKindTab_countsItsRoles() {
        Role editor = role("Counted", Kind.EDITOR, false, Set.of(published), List.of(), List.of(), newGroup("Counted"));

        openRoles();

        assertThat(roles.kindTabs()).anyMatch(t -> t.startsWith("Editors ("));
        roles.kind("Editors");
        assertThat(roles.roles()).contains(editor.name());
        assertThat(roles.kindTabs()).contains("Editors (" + roles.roles().size() + ")");
    }

    @Test
    void choosingGroupsAndUsers_changesWhoHoldsTheRole() {
        UUID before = newGroup("Old holders");
        UUID after = newGroup("New holders");
        var user = newUser("Holder");
        Role role = role("Reassigned", Kind.EDITOR, false, Set.of(published), List.of(), List.of(), before);

        openRoles().kind("Editors").role(role.name()).edit()
                .toggleGroups("Old holders " + tag, "New holders " + tag)
                .toggleUsers(user.displayName());
        assertThat(roles.holders()).containsExactly("G New holders " + tag, "U Holder " + tag);

        roles.save();

        roles.await().until(d -> holders(role).equals(Set.of(after, user.id())));
        assertThat(roles.holders()).containsExactly("G New holders " + tag, "U Holder " + tag);
    }

    @Test
    void cancellingAnEdit_keepsWhoHoldsTheRole() {
        UUID group = newGroup("Kept");
        Role role = role("Unchanged", Kind.EDITOR, false, Set.of(published), List.of(), List.of(), group);

        openRoles().kind("Editors").role(role.name()).edit().toggleGroups("Kept " + tag);
        assertThat(roles.holders()).isEmpty();

        roles.cancel();

        assertThat(roles.editing()).isFalse();
        assertThat(roles.holders()).containsExactly("G Kept " + tag);
        assertThat(holders(role)).containsExactly(group);
    }
}
