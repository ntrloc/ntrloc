package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.ui.UiTestData.property;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.Permission;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.ntrloc.graph.draft.DraftParticipantRecord;
import org.ntrloc.graph.draft.DraftService;
import org.ntrloc.graph.principal.InternalPrincipalResolver;
import org.openqa.selenium.By;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Draft mode, end to end, as an admin: start a draft from the header's switch, change a grant in it,
 * apply or discard it, invite participants, and search while in it. Every test discards whatever
 * drafts it leaves open, since only one may be open at a time.
 */
class DraftModeUiTest extends AbstractUiIntegrationTest {

    private static final String WIDGET_TYPE = "UiDraftWidget";
    private static UUID widgetTypeId;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private org.ntrloc.graph.db.partition.security.UserService userService;

    @Autowired
    private GrantStoreReader grants;

    @Autowired
    private DraftService draftService;

    @Autowired
    private InternalPrincipalResolver principals;

    private final String tag = UUID.randomUUID().toString().substring(0, 8);

    private DraftSwitchPage drafts;

    @BeforeEach
    void signInAndOpenAccess() {
        createFixtureOnce();
        openAdminUiAs(admin(), "/access");
        drafts = DraftSwitchPage.of(driver);
    }

    @AfterEach
    void discardOpenDrafts() {
        var adminPrincipal = principals.byId(admin().id()).orElseThrow();
        draftService.openDrafts(adminPrincipal).forEach(d -> draftService.discard(d.id(), adminPrincipal));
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
        drafts = DraftSwitchPage.of(driver);
    }

    // Renames the group through its overview, in whatever mode the tab is in. (Grants aren't drafted any
    // more, docs/ntrloc-roles-plan.md A.4; a group change is what a draft holds.)
    private void rename(String groupName, String newName) {
        AccessPage access = AccessPage.of(driver).section("Groups").select(groupName);
        access.click("Edit").type("Name", newName).click("Save");
        access.await().until(d -> access.heading().equals(newName));
    }

    @Test
    void startingADraft_switchesTheTabIntoIt_andChoosingLiveSwitchesBack() {
        assertThat(drafts.current()).isEqualTo("Live");
        assertThat(drafts.menuActions()).containsExactly("New draft");

        drafts.startDraft("Switch " + tag);

        assertThat(drafts.headerMarkedAsDraft()).isTrue();
        assertThat(drafts.choices()).containsExactly("Live", "Switch " + tag);
        assertThat(drafts.menuActions()).containsExactly("Participants…", "Apply draft…", "Discard draft…", "New draft");

        drafts.choose("Live");
        assertThat(drafts.current()).isEqualTo("Live");
        assertThat(drafts.headerMarkedAsDraft()).isFalse();

        drafts.choose("Switch " + tag);
        assertThat(drafts.current()).isEqualTo("DRAFT Switch " + tag);
    }

    @Test
    void applyingADraft_putsItsChangesInLive_andSaysWhatChanged() {
        UUID group = userGroupStore.createUserGroup("Apply " + tag).id();
        reload();
        drafts.startDraft("Apply " + tag);
        rename("Apply " + tag, "Applied " + tag);
        assertThat(userGroupStore.findUserGroupById(group).orElseThrow().name()).isEqualTo("Apply " + tag);

        assertThat(drafts.apply()).containsExactly("1 group change made in live");
        assertThat(drafts.dialogText()).contains("is applied and closed");
        drafts.done();

        assertThat(drafts.current()).isEqualTo("Live");
        assertThat(userGroupStore.findUserGroupById(group).orElseThrow().name()).isEqualTo("Applied " + tag);
    }

    @Test
    void applyingADraftThatChangedNothing_saysSo() {
        drafts.startDraft("Empty " + tag);

        assertThat(drafts.apply()).isEmpty();
        assertThat(drafts.dialogText()).contains("didn't change anything");
        drafts.done();
    }

    @Test
    void discardingADraft_leavesLiveAsItWas() {
        UUID group = userGroupStore.createUserGroup("Discard " + tag).id();
        reload();
        drafts.startDraft("Discard " + tag);
        rename("Discard " + tag, "Discarded " + tag);

        drafts.discard();

        assertThat(drafts.current()).isEqualTo("Live");
        assertThat(userGroupStore.findUserGroupById(group).orElseThrow().name()).isEqualTo("Discard " + tag);
        assertThat(drafts.choices()).containsExactly("Live");
    }

    @Test
    void dotsLeadFromTheSidebarToEachChangedGroup_andGoWhenTheChangeIsUndone() {
        userGroupStore.createUserGroup("Dotted " + tag);
        reload();
        drafts.startDraft("Dots " + tag);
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
        drafts.startDraft("Notices " + tag);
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
        drafts.startDraft("Review " + tag);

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
        drafts.startDraft("Participants " + tag).openParticipants();
        assertThat(drafts.dialogText()).contains("No one is invited.");

        drafts.invite(user.displayName());
        assertThat(drafts.participants()).containsExactly(user.displayName());
        UUID draftId = draftService.openDrafts(principals.byId(admin().id()).orElseThrow()).getFirst().id();
        assertThat(draftService.participants(draftId, principals.byId(admin().id()).orElseThrow()))
                .extracting(DraftParticipantRecord::userId).containsExactly(user.id());

        drafts.remove(user.displayName());
        assertThat(drafts.dialogText()).contains("No one is invited.");
        drafts.done();
    }

    @Test
    void inADraft_searchReadsItems_butOffersNoWayToChangeThem() {
        drafts.startDraft("Search " + tag);
        openAdminUiAs(admin(), "/search");
        // The draft mode is held in memory, so a page load returns the tab to live: switch back in.
        DraftSwitchPage.of(driver).choose("Search " + tag);

        SearchPanePage pane = SearchPanePage.openNew(driver).selectItemType(WIDGET_TYPE).search();
        assertThat(pane.resultLabels()).containsExactly("Draft widget");
        assertThat(driver.findElements(By.cssSelector(".search-result-item-delete-btn"))).isEmpty();

        driver.findElement(By.cssSelector(".search-result-item-open-btn")).click();
        new org.openqa.selenium.support.ui.WebDriverWait(driver, java.time.Duration.ofSeconds(15))
                .until(d -> !d.findElements(By.cssSelector("item-pane-view item-pane-actions")).isEmpty());
        assertThat(driver.findElements(By.cssSelector("item-pane-actions button"))).isEmpty();

        DraftSwitchPage.of(driver).choose("Live");
        new org.openqa.selenium.support.ui.WebDriverWait(driver, java.time.Duration.ofSeconds(15))
                .until(d -> !d.findElements(By.cssSelector("item-pane-actions button")).isEmpty());
    }
}
