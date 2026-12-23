/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.ui.UiTestData.property;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.access.grant.GrantStoreReader;
import org.ntrloc.graph.configuration.access.grant.Permission;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.configuration.sandbox.SandboxParticipantRecord;
import org.ntrloc.graph.configuration.sandbox.SandboxService;
import org.ntrloc.graph.configuration.changeset.ChangesetApplyService;
import org.ntrloc.graph.configuration.changeset.ChangesetService;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.openqa.selenium.By;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The workspace, end to end, as an admin: from the header's two switches, work in a changeset (change a group in it,
 * apply or discard it, review what live did meanwhile) and, separately, in a sandbox (invite participants, search,
 * show a changeset). Every test discards the changesets and closes the sandboxes it leaves open, since only one
 * changeset may be open at a time.
 */
class WorkspaceUiTest extends AbstractUiIntegrationTest {

    private static final String WIDGET_TYPE = "UiDraftWidget";
    private static UUID widgetTypeId;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private org.ntrloc.graph.security.identity.user.UserService userService;

    @Autowired
    private GrantStoreReader grants;

    @Autowired
    private ChangesetService changesetService;

    @Autowired
    private ChangesetApplyService changesetApplyService;

    @Autowired
    private SandboxService sandboxService;

    @Autowired
    private InternalPrincipalResolver principals;

    private final String tag = UUID.randomUUID().toString().substring(0, 8);

    private WorkspaceSwitchPage drafts;

    @BeforeEach
    void signInAndOpenAccess() {
        createFixtureOnce();
        openAdminUiAs(admin(), "/access");
        drafts = WorkspaceSwitchPage.of(driver);
    }

    @AfterEach
    void discardOpenDrafts() {
        var adminPrincipal = principals.byId(admin().id()).orElseThrow();
        discardOpenChangesets(changesetService, changesetApplyService, adminPrincipal);
        sandboxService.openSandboxes(adminPrincipal).forEach(sb -> sandboxService.close(sb.id(), adminPrincipal));
    }

    private void createFixtureOnce() {
        if (widgetTypeId != null) return;
        var type = testData.createItemType(WIDGET_TYPE, "name", List.of(property("name", PropertyType.STRING)), List.of());
        widgetTypeId = type.id();
        testData.createItem(widgetTypeId, Map.of(UiTestData.propertyId(type, "name"), "Draft widget"));
    }

    // Groups made after the page loaded its lists only show after a reload.
    private void reload() {
        openAdminUiAs(admin(), "/access");
        drafts = WorkspaceSwitchPage.of(driver);
    }

    // Renames the group through its overview, in whatever mode the tab is in. (Grants aren't drafted any
    // more, docs/ntrloc-roles-plan.md A.4; a group change is what a draft holds.)
    private void rename(String groupName, String newName) {
        AccessPage access = AccessPage.of(driver).section("Groups").select(groupName);
        access.click("Edit").type("Name", newName).click("Save");
        access.await().until(d -> access.heading().equals(newName));
    }

    @Test
    void startingAChangeset_worksInIt_withNoSandbox_andChoosingLiveSwitchesBack() {
        assertThat(drafts.changeset()).isEqualTo("Live");
        assertThat(drafts.changesetActions()).containsExactly("New changeset");
        assertThat(drafts.changesetCount()).isEmpty();

        drafts.startChangeset("Switch " + tag);

        assertThat(drafts.headerMarked()).isTrue();
        assertThat(drafts.sandbox()).isEqualTo("No sandbox");
        assertThat(drafts.changesetChoices()).containsExactly("Live", "Switch " + tag);
        assertThat(drafts.changesetActions()).containsExactly("Apply changeset…", "Clone changeset…", "Discard changeset…", "New changeset");

        drafts.chooseChangeset("Live");
        assertThat(drafts.changeset()).isEqualTo("Live");
        assertThat(drafts.headerMarked()).isFalse();
        assertThat(drafts.changesetCount()).isEqualTo("1 unapplied changeset");

        drafts.chooseChangeset("Switch " + tag);
        assertThat(drafts.changeset()).isEqualTo("CHANGESET Switch " + tag);
    }

    // A sandbox needs no changeset: one started while live shows live, and is closed on its own.
    @Test
    void aSandbox_isStartedAndClosedOnItsOwn() {
        drafts.startSandbox("Alone " + tag, false);

        assertThat(drafts.changeset()).isEqualTo("No changeset");
        assertThat(drafts.headerMarked()).isTrue();
        assertThat(drafts.sandboxChoices()).containsExactly("No sandbox", "Alone " + tag);
        assertThat(drafts.sandboxActions()).containsExactly("Participants…", "Close sandbox", "New sandbox");
        assertThat(changesetService.openChangesets(principals.byId(admin().id()).orElseThrow())).isEmpty();

        drafts.closeSandbox();
        assertThat(drafts.sandboxChoices()).containsExactly("No sandbox");
        assertThat(drafts.headerMarked()).isFalse();
    }

    // A changeset attached to a sandbox is the sandbox's (docs/ntrloc-changesets-plan.md step 5.2): worked on there,
    // the only one there, applied only once the sandbox closes and it's back in live.
    @Test
    void aChangesetAttachedToASandbox_isWorkedOnThere_andBackInLiveWhenTheSandboxCloses() {
        drafts.startChangeset("Attached " + tag);
        drafts.startSandbox("Owner " + tag, true);
        var admin = principals.byId(admin().id()).orElseThrow();
        assertThat(sandboxService.openSandboxes(admin)).singleElement()
                .satisfies(sb -> assertThat(sb.changesetId()).isEqualTo(changesetService.openChangesets(admin).getFirst().id()));

        assertThat(drafts.changeset()).isEqualTo("CHANGESET Attached " + tag);
        assertThat(drafts.changesetChoices()).containsExactly("Attached " + tag);
        assertThat(drafts.changesetActions()).containsExactly("Clone changeset…", "Discard changeset…");

        drafts.closeSandbox();

        assertThat(drafts.changeset()).isEqualTo("CHANGESET Attached " + tag);
        assertThat(drafts.changesetChoices()).containsExactly("Live", "Attached " + tag);
        assertThat(drafts.changesetActions()).containsExactly("Apply changeset…", "Clone changeset…", "Discard changeset…", "New changeset");
        assertThat(changesetService.openChangesets(admin)).hasSize(1);
    }

    // From live, an attached changeset is worked on by going into its sandbox.
    @Test
    void inLive_choosingAnAttachedChangeset_entersItsSandbox() {
        drafts.startChangeset("Elsewhere " + tag);
        drafts.startSandbox("Holder " + tag, true);
        drafts.chooseSandbox("No sandbox");
        assertThat(drafts.changeset()).isEqualTo("Live");

        assertThat(drafts.changesetChoices()).containsExactly("Live", "Elsewhere " + tag + " (in sandbox “Holder " + tag + "”)");
        drafts.chooseChangeset("Elsewhere " + tag + " (in sandbox “Holder " + tag + "”)", "Elsewhere " + tag);

        assertThat(drafts.sandbox()).isEqualTo("SANDBOX Holder " + tag);
        assertThat(drafts.changeset()).isEqualTo("CHANGESET Elsewhere " + tag);
    }

    // In a sandbox started with none, the changeset started there is attached to it.
    @Test
    void inASandboxWithNoChangeset_theOneStartedThere_isAttachedToIt() {
        drafts.startSandbox("Empty " + tag, false);
        assertThat(drafts.changesetChoices()).containsExactly("No changeset");

        drafts.startChangeset("Born here " + tag);

        var admin = principals.byId(admin().id()).orElseThrow();
        assertThat(sandboxService.openSandboxes(admin)).singleElement()
                .satisfies(sb -> assertThat(sb.changesetId()).isEqualTo(changesetService.openChangesets(admin).getFirst().id()));
        assertThat(drafts.changesetChoices()).containsExactly("Born here " + tag);
    }

    // While a sandbox's changeset conflicts with live, the bar under the header says so on every screen, and what the
    // sandbox shows meanwhile (docs/ntrloc-changesets-plan.md step 5.5).
    @Test
    void aSandboxsChangesetInConflict_isShownUnderTheHeader() {
        UUID group = userGroupStore.createUserGroup("Conflicted " + tag).id();
        UUID target = userGroupStore.createUserGroup("Elsewhere " + tag).id();
        reload();
        drafts.startChangeset("Conflict " + tag);
        drafts.startSandbox("Testing " + tag, true);
        rename("Conflicted " + tag, "Renamed " + tag);

        userService.setParent(group, target);

        await().until(d -> drafts.noticeBar().contains("This sandbox's changeset conflicts with live: 1 change needs reconciling."
                + " Until then, the sandbox shows the changeset's side."));
    }

    // Discarded in its sandbox, a changeset leaves the sandbox showing live as it is.
    @Test
    void discardingInASandbox_leavesTheSandbox_withNoChangeset() {
        drafts.startChangeset("Thrown " + tag);
        drafts.startSandbox("Stays " + tag, true);

        drafts.discard();

        assertThat(drafts.sandbox()).isEqualTo("SANDBOX Stays " + tag);
        assertThat(drafts.changeset()).isEqualTo("No changeset");
        assertThat(changesetService.openChangesets(principals.byId(admin().id()).orElseThrow())).isEmpty();
    }

    @Test
    void applyingADraft_putsItsChangesInLive_andSaysWhatChanged() {
        UUID group = userGroupStore.createUserGroup("Apply " + tag).id();
        reload();
        drafts.startChangeset("Apply " + tag);
        rename("Apply " + tag, "Applied " + tag);
        assertThat(userGroupStore.findUserGroupById(group).orElseThrow().name()).isEqualTo("Apply " + tag);

        assertThat(drafts.apply()).containsExactly("1 group change made in live");
        assertThat(drafts.dialogText()).contains("is applied and closed");
        drafts.done();

        assertThat(drafts.changeset()).isEqualTo("Live");
        assertThat(userGroupStore.findUserGroupById(group).orElseThrow().name()).isEqualTo("Applied " + tag);
    }

    @Test
    void applyingADraftThatChangedNothing_saysSo() {
        drafts.startChangeset("Empty " + tag);

        assertThat(drafts.apply()).isEmpty();
        assertThat(drafts.dialogText()).contains("didn't change anything");
        drafts.done();
    }

    @Test
    void discardingADraft_leavesLiveAsItWas() {
        UUID group = userGroupStore.createUserGroup("Discard " + tag).id();
        reload();
        drafts.startChangeset("Discard " + tag);
        rename("Discard " + tag, "Discarded " + tag);

        drafts.discard();

        assertThat(drafts.changeset()).isEqualTo("Live");
        assertThat(userGroupStore.findUserGroupById(group).orElseThrow().name()).isEqualTo("Discard " + tag);
        assertThat(drafts.changesetChoices()).containsExactly("Live");
    }

    @Test
    void dotsLeadFromTheSidebarToEachChangedGroup_andGoWhenTheChangeIsUndone() {
        userGroupStore.createUserGroup("Dotted " + tag);
        reload();
        drafts.startChangeset("Dots " + tag);
        AccessPage access = AccessPage.of(driver);
        assertThat(access.modified()).isEmpty();

        rename("Dotted " + tag, "Redotted " + tag);
        access.await().until(d -> !access.modified().isEmpty());
        assertThat(access.modified()).contains("Access", "Groups", "Redotted " + tag);

        rename("Redotted " + tag, "Dotted " + tag);
        access.await().until(d -> access.modified().isEmpty());
    }

    // The other example behind notices (notes §13.6): nothing changed in the draft, and a group moves in live.
    @Test
    void aGroupMovedInLive_isAChangeToReview_inContextAndFromTheBar_untilAcknowledged() {
        UUID moving = userGroupStore.createUserGroup("Moving " + tag).id();
        UUID target = userGroupStore.createUserGroup("Target " + tag).id();
        reload();
        drafts.startChangeset("Notices " + tag);
        AccessPage access = AccessPage.of(driver).section("Groups").select("Moving " + tag);

        userService.setParent(moving, target);

        access.await().until(d -> drafts.noticeBar().contains("1 live change to review"));
        assertThat(access.changedInLive()).contains("Access", "Groups", "Moving " + tag, "Info / Members");
        assertThat(access.liveNotices()).contains("Moving " + tag + " was moved from everyone to Target " + tag)
                .contains("system");

        access.acknowledgeFirstNotice();

        access.await().until(d -> drafts.noticeBar().isEmpty());
        assertThat(access.changedInLive()).isEmpty();
        assertThat(access.liveNotices()).isEmpty();
    }

    // The same live change, from the draft menu's Review dialog: listed with who made it, Show goes to the
    // group it's about, and Acknowledge settles it there too.
    @Test
    void theReviewDialog_listsALiveChange_showsWhereItIs_andAcknowledgesIt() {
        UUID moving = userGroupStore.createUserGroup("Reviewed " + tag).id();
        UUID target = userGroupStore.createUserGroup("Destination " + tag).id();
        reload();
        drafts.startChangeset("Review " + tag);

        userService.setParent(moving, target);
        await().until(d -> drafts.noticeBar().contains("1 live change to review"));

        drafts.openReview();
        assertThat(drafts.reviewHeadings()).containsExactly("Needs reconciling (0)", "Changed in live (1)");
        assertThat(drafts.dialogText()).contains("Nothing needs reconciling.");
        assertThat(drafts.reviewRows()).singleElement().asString()
                .contains("Reviewed " + tag + " was moved from everyone to Destination " + tag).contains("system");

        drafts.resolveFirst("Show");
        AccessPage access = AccessPage.of(driver);
        access.await().until(d -> access.heading().equals("Reviewed " + tag));

        drafts.openReview().resolveFirst("Acknowledge");
        await().until(d -> drafts.reviewHeadings().contains("Changed in live (0)"));
        assertThat(drafts.dialogText()).contains("Nothing to review.");
        drafts.done();
        assertThat(drafts.noticeBar()).isEmpty();
    }

    @Test
    void anAdminInvitesAndRemovesParticipants() {
        var user = userStore.createUser("Participant " + tag, "ui-draft-" + UUID.randomUUID() + "@example.com", false);
        drafts.startSandbox("Participants " + tag, false).openParticipants();
        assertThat(drafts.dialogText()).contains("No one is invited.");

        drafts.invite(user.displayName());
        assertThat(drafts.participants()).containsExactly(user.displayName());
        UUID sandboxId = sandboxService.openSandboxes(principals.byId(admin().id()).orElseThrow()).getFirst().id();
        assertThat(sandboxService.participants(sandboxId, principals.byId(admin().id()).orElseThrow()))
                .extracting(SandboxParticipantRecord::userId).containsExactly(user.id());

        drafts.remove(user.displayName());
        assertThat(drafts.dialogText()).contains("No one is invited.");
        drafts.done();
    }

    @Test
    void inASandbox_searchReadsItems_butOffersNoWayToChangeThem() {
        drafts.startSandbox("Search " + tag, false);
        openAdminUiAs(admin(), "/search");
        // Where the tab works is held in memory, so a page load returns it to live: switch back in.
        WorkspaceSwitchPage.of(driver).chooseSandbox("Search " + tag);

        SearchPanePage pane = SearchPanePage.openNew(driver).selectItemType(WIDGET_TYPE).search();
        assertThat(pane.resultLabels()).containsExactly("Draft widget");
        assertThat(driver.findElements(By.cssSelector(".search-result-item-delete-btn"))).isEmpty();

        driver.findElement(By.cssSelector(".search-result-item-open-btn")).click();
        new org.openqa.selenium.support.ui.WebDriverWait(driver, java.time.Duration.ofSeconds(15))
                .until(d -> !d.findElements(By.cssSelector("item-pane-view item-pane-actions")).isEmpty());
        assertThat(driver.findElements(By.cssSelector("item-pane-actions button"))).isEmpty();

        WorkspaceSwitchPage.of(driver).chooseSandbox("No sandbox");
        new org.openqa.selenium.support.ui.WebDriverWait(driver, java.time.Duration.ofSeconds(15))
                .until(d -> !d.findElements(By.cssSelector("item-pane-actions button")).isEmpty());
    }
}
