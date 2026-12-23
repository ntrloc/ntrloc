/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.ui.UiTestData.property;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.grant.GrantStoreReader;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.configuration.changeset.ChangesetApplyService;
import org.ntrloc.graph.configuration.changeset.ChangesetService;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.springframework.beans.factory.annotation.Autowired;
import org.ntrloc.ui.AccessPage.HeldRole;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * The Access view, end to end: an admin edits a user (details, admin rights, password, tokens, groups),
 * a group (name, parent, members), and grants, live and in a draft. Every test makes its own users
 * and groups; THING_TYPE and its category are shared and never changed.
 */
class AccessUiTest extends AbstractUiIntegrationTest {

    private static final String THING_TYPE = "UiAccessThing";
    private static UUID thingTypeId;
    private static UUID thingNameId;
    private static String thingCategory;
    private static UUID thingCategoryId;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private AccessService accessService;

    @Autowired
    private org.ntrloc.graph.TestRoles roles;

    @Autowired
    private GrantStoreReader grants;

    @Autowired
    private ChangesetService changesetService;

    @Autowired
    private ChangesetApplyService changesetApplyService;

    @Autowired
    private InternalPrincipalResolver principals;

    private final String tag = UUID.randomUUID().toString().substring(0, 8);

    private AccessPage access;

    @BeforeEach
    void signInAndOpenAccess() {
        createFixtureOnce();
        openAdminUiAs(admin(), "/access");
        access = AccessPage.of(driver);
    }

    @AfterEach
    void discardOpenDrafts() {
        var adminPrincipal = principals.byId(admin().id()).orElseThrow();
        discardOpenChangesets(changesetService, changesetApplyService, adminPrincipal);
    }

    private void createFixtureOnce() {
        if (thingTypeId != null) return;
        var type = testData.createItemType(THING_TYPE, null, List.of(property("name", PropertyType.STRING)), List.of());
        thingTypeId = type.id();
        thingNameId = UiTestData.propertyId(type, "name");
        thingCategory = "UI access category";
        thingCategoryId = accessService.createCategory(thingCategory, "", "ITEM_TYPE", thingTypeId).id();
    }

    private UserStore.UserRecord newUser(String name) {
        return userStore.createUser(name + " " + tag, "ui-access-" + UUID.randomUUID() + "@example.com", false);
    }

    private UUID newGroup(String name) {
        return userGroupStore.createUserGroup(name + " " + tag).id();
    }

    private void reload() {
        openAdminUiAs(admin(), "/access");
        access = AccessPage.of(driver);
    }

    // Groups and memberships change only in a changeset (docs/ntrloc-changesets-plan.md Phase 4): a test that changes
    // them reloads, works in one, and applies it to see the change in live.
    private WorkspaceSwitchPage inAChangeset(String name) {
        reload();
        var workspace = WorkspaceSwitchPage.of(driver);
        workspace.startChangeset(name + " " + tag);
        return workspace;
    }

    private void applyChangeset(WorkspaceSwitchPage workspace) {
        workspace.apply();
        workspace.done();
    }

    @Test
    void editingAUser_needsAName_andRenamesThemInTheList() {
        var user = newUser("Rename me");
        reload();
        access.select(user.displayName()).click("Edit");

        access.type("Display name", "");
        assertThat(access.messages()).contains("A user needs a name.");

        access.type("Display name", "Renamed " + tag).click("Save");

        access.await().until(d -> access.listed().contains("Renamed " + tag));
        assertThat(userStore.findUserById(user.id()).orElseThrow().displayName()).isEqualTo("Renamed " + tag);
    }

    @Test
    void makingAUserAnAdmin_asksFirst() {
        var user = newUser("Promote me");
        reload();
        access.select(user.displayName());

        access.click("Edit").toggleSwitch("Admin").click("Save").confirm(false);
        assertThat(userStore.findUserById(user.id()).orElseThrow().isAdmin()).isFalse();

        // Cancelling the question leaves the form open, unsaved.
        access.click("Save").confirm(true);
        access.await().until(d -> access.headerBadges().contains("Admin"));
        assertThat(userStore.findUserById(user.id()).orElseThrow().isAdmin()).isTrue();
    }

    @Test
    void resettingAPassword_needsTwelveCharactersTypedTwice() {
        var user = newUser("Password");
        userStore.createLocalCredentials(user.id(), "{bcrypt}" + new BCryptPasswordEncoder().encode(UUID.randomUUID().toString()));
        String before = userStore.findCredentialsByUserId(user.id()).orElseThrow().passwordHash();
        reload();
        access.select(user.displayName()).click("Reset password");

        access.type("New password", "short");
        assertThat(access.dialogText()).contains("At least 12 characters.");
        access.type("New password", "a-long-enough-password").type("Repeat it", "something-else-entirely");
        assertThat(access.dialogText()).contains("The two passwords don't match.");
        assertThat(access.dialogButtonEnabled("Reset password")).isFalse();

        access.type("Repeat it", "a-long-enough-password").dialogButton("Reset password").awaitDialogClosed();

        assertThat(userStore.findCredentialsByUserId(user.id()).orElseThrow().passwordHash()).isNotEqualTo(before);
    }

    @Test
    void aTokenIsShownOnceWhenCreated_andCanBeRevoked() {
        var user = newUser("Tokens");
        reload();
        access.select(user.displayName()).click("New token");

        access.type("Name", "ci").dialogChoose("Expires after", "Never").dialogButton("Create token");
        access.await().until(d -> access.dialogText().contains("Token created"));
        assertThat(access.dialogText()).contains("this is the only time");
        access.dialogButton("Done").awaitDialogClosed();

        assertThat(access.rows()).containsExactly("ci");
        assertThat(userStore.listTokensForUser(user.id())).singleElement().satisfies(t -> assertThat(t.expiresAt()).isNull());

        access.rowAction("Revoke ci").confirm(true);
        access.await().until(d -> access.rows().isEmpty());
        assertThat(userStore.listTokensForUser(user.id())).isEmpty();
    }

    @Test
    void tickingAGroup_addsTheUserToIt_andUntickingRemovesThem() {
        var user = newUser("Member");
        UUID group = newGroup("Joinable");
        var workspace = inAChangeset("Ticking");
        access.select(user.displayName()).detailTab("Group membership");

        access.tick("Joinable " + tag);
        access.await().until(d -> access.ticked("Joinable " + tag));
        assertThat(userGroupStore.getUserGroupIdsForUser(user.id())).doesNotContain(group);
        applyChangeset(workspace);
        assertThat(userGroupStore.getUserGroupIdsForUser(user.id())).contains(group);

        workspace = inAChangeset("Unticking");
        access.select(user.displayName()).detailTab("Group membership");
        access.tick("Joinable " + tag);
        access.await().until(d -> !access.ticked("Joinable " + tag));
        applyChangeset(workspace);
        assertThat(userGroupStore.getUserGroupIdsForUser(user.id())).doesNotContain(group);
    }

    @Test
    void aGroupCanBeRenamedAndMoved_andGainAndLoseMembers() {
        UUID group = newGroup("Movable");
        UUID parent = newGroup("Parent");
        var user = newUser("Joiner");
        var workspace = inAChangeset("Moving");
        access.section("Groups").select("Movable " + tag);

        access.click("Edit").type("Name", "Moved " + tag).chooseParent("Parent " + tag).click("Save");
        access.await().until(d -> access.heading().equals("Moved " + tag));
        access.choose("Add member", user.displayName());
        access.await().until(d -> access.rows().contains(user.displayName()));
        assertThat(userGroupStore.findUserGroupById(group).orElseThrow().name()).isEqualTo("Movable " + tag);

        applyChangeset(workspace);
        assertThat(userGroupStore.findUserGroupById(group).orElseThrow().name()).isEqualTo("Moved " + tag);
        assertThat(userGroupStore.findUserGroupById(group).orElseThrow().parentId()).isEqualTo(parent);
        assertThat(userGroupStore.getUserGroupIdsForUser(user.id())).contains(group);

        workspace = inAChangeset("Leaving");
        access.section("Groups").select("Moved " + tag);
        access.rowAction("Remove " + user.displayName());
        access.await().until(d -> !access.rows().contains(user.displayName()));
        applyChangeset(workspace);
        assertThat(userGroupStore.getUserGroupIdsForUser(user.id())).doesNotContain(group);
    }

    @Test
    void aGroupIsAddedUnderTheSelectedGroup_andThenSelected() {
        UUID parent = newGroup("Container");
        var workspace = inAChangeset("Adding");
        access.section("Groups").select("Container " + tag).click("Add group");
        assertThat(access.dialogText()).contains("New group in Container " + tag);

        access.type("Name", "Added " + tag).dialogButton("Create").awaitDialogClosed();

        access.await().until(d -> access.heading().equals("Added " + tag));
        applyChangeset(workspace);
        assertThat(userGroupStore.findUserGroupByName("Added " + tag).orElseThrow().parentId()).isEqualTo(parent);
    }

    @Test
    void deletingAGroup_saysWhichSubgroupsGoWithIt_andDeletesThemAndTheirGrants() {
        UUID parent = newGroup("Doomed");
        UUID child = userGroupStore.createUserGroup("Doomed child " + tag, parent).id();
        roles.creator(thingTypeId).grantToGroup(child);
        var workspace = inAChangeset("Deleting subgroups");
        access.section("Groups").select("Doomed " + tag).click("Delete");

        assertThat(access.dialogText()).contains("Its subgroup is deleted too").contains("Doomed child " + tag);
        access.dialogButton("Delete").awaitDialogClosed();
        applyChangeset(workspace);

        access.await().until(d -> !access.listed().contains("Doomed " + tag) && !access.listed().contains("Doomed child " + tag));
        assertThat(userGroupStore.findUserGroupById(child)).isEmpty();
        assertThat(grants.getPermissions("USER_GROUP", child)).isEmpty();
    }

    // Live is read-only: changing a group there asks for a changeset first.
    @Test
    void inLive_changingAGroup_asksForAChangeset() {
        newGroup("Asked");
        reload();
        access.section("Groups").select("Asked " + tag).click("Edit");

        assertThat(WorkspaceSwitchPage.of(driver).dialogTitle()).isEqualTo("New changeset");
    }

    @Test
    void everyoneCantBeDeleted_liveOrInADraft() {
        newGroup("Kept");
        reload();
        access.section("Groups").select("everyone");
        assertThat(access.hasButton("Delete")).isFalse();

        WorkspaceSwitchPage.of(driver).startChangeset("Deleting " + tag);
        access.section("Groups").select("everyone");
        assertThat(access.hasButton("Delete")).isFalse();
        access.select("Kept " + tag);
        assertThat(access.hasButton("Delete")).isTrue();
        assertThat(access.hasButton("Add group")).isTrue();
    }

    // Read-only (docs/ntrloc-roles-plan.md A.4): what a group's roles compile to shows on the group, and on its
    // members as through the group.
    // A group's roles show on its own Roles tab as held directly, and on its members' as through it; a role's
    // name opens it in the Roles tab.
    @Test
    void aGroupsRoles_areSeenOnItsMembers_asThroughTheGroup() {
        UUID group = newGroup("Granted");
        var user = newUser("Inherits");
        userGroupStore.addUserToUserGroup(user.id(), group);
        Role creator = roles.creator(thingTypeId).grantToGroup(group);
        Role editor = roles.editor(thingTypeId).categories(thingCategoryId).properties(thingNameId).grantToGroup(group);
        Role viewer = roles.viewer(thingTypeId).categories(thingCategoryId).grantToUser(user.id());
        reload();

        // Only this test's item type: other tests may give everyone roles on theirs.
        access.section("Groups").select("Granted " + tag).detailTab("Roles");
        assertThat(heldRolesOnTheThing()).containsExactly(
                new HeldRole(THING_TYPE, creator.name(), "Creator", "Directly"),
                new HeldRole(THING_TYPE, editor.name(), "Editor", "Directly"));

        access.section("Users").select(user.displayName()).detailTab("Roles");
        assertThat(heldRolesOnTheThing()).containsExactly(
                new HeldRole(THING_TYPE, creator.name(), "Creator", "Through Granted " + tag),
                new HeldRole(THING_TYPE, viewer.name(), "Viewer", "Directly"),
                new HeldRole(THING_TYPE, editor.name(), "Editor", "Through Granted " + tag));

        access.openHeldRole(viewer.name());
        assertThat(RolesPage.open(driver).heading()).isEqualTo(viewer.name());
    }

    private List<HeldRole> heldRolesOnTheThing() {
        return access.heldRoles().stream().filter(r -> r.itemType().equals(THING_TYPE)).toList();
    }

    @Test
    void inADraft_usersStayLive_butMembershipAndGroupsAreDrafted() {
        var user = newUser("Drafted");
        UUID group = newGroup("Drafted group");
        reload();
        WorkspaceSwitchPage.of(driver).startChangeset("Access draft " + tag);

        access.select(user.displayName());
        assertThat(access.draftNote()).contains("read-only here");
        assertThat(access.hasButton("Edit")).isFalse();
        assertThat(access.hasButton("New token")).isFalse();
        access.detailTab("Group membership").tick("Drafted group " + tag);
        access.await().until(d -> access.ticked("Drafted group " + tag));
        assertThat(userGroupStore.getUserGroupIdsForUser(user.id())).doesNotContain(group);

        access.section("Groups").select("Drafted group " + tag);
        assertThat(access.draftNote()).isEmpty();
        assertThat(access.hasButton("Edit")).isTrue();
    }
}
