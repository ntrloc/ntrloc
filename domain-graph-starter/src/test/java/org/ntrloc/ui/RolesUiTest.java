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
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleLink;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleProperty;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateControlledListMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.NewControlledListReference;
import org.ntrloc.graph.db.partition.schema.definition.mutation.SetPropertyControlledListMutation;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The Roles tab, end to end: each kind of role shows every property and link of its item type with what it
 * grants, and an admin edits a role's name, description, categories and who it's assigned to. A Book (title, and a
 * required code; Tracked, a trait) may have one Cover; a Cover needs its Book. A Magazine has a headline, a
 * format from a labelled list (one value) and topics from another (a set), for available values. Both types and their categories are shared and never
 * changed; every test makes its own roles, groups and users.
 */
class RolesUiTest extends AbstractUiIntegrationTest {

    private static final String BOOK = "UiRoleBook";
    private static final String COVER = "UiRoleCover";
    private static final String TRACKED = "UiRoleTracked";
    private static final String MAGAZINE = "UiRoleMagazine";
    private static UUID magazineTypeId;
    private static UUID formatId;
    private static UUID topicsId;
    private static UUID issued; // Magazine's category
    private static UUID magazineCoverLink; // Magazine's "cover" link list
    private static UUID sideId; // its controlled-list property
    private static UUID bookTypeId;
    private static UUID coverTypeId;
    private static UUID titleId;
    private static UUID codeId;
    private static UUID bookCoverLink; // Book's "cover" link list
    private static UUID creditId; // its optional property
    private static UUID positionId; // its required one
    private static UUID published;
    private static UUID drafted;
    private static UUID approvedCover;
    private static UUID tracked; // a category of the Tracked trait, so Book's roles may use it too

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private AccessService accessService;

    @Autowired
    private RoleService roleService;

    @Autowired
    private org.ntrloc.graph.changeset.ChangesetService changesetService;

    @Autowired
    private org.ntrloc.graph.changeset.ChangesetApplyService changesetApplyService;

    @Autowired
    private org.ntrloc.graph.changeset.ChangesetRoleService changesetRoleService;

    @Autowired
    private org.ntrloc.graph.principal.InternalPrincipalResolver principals;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    private final String tag = UUID.randomUUID().toString().substring(0, 8);

    private RolesPage roles;

    @BeforeEach
    void createBooksAndCoversOnce() {
        if (bookTypeId != null) return;
        UUID trackedTrait = testData.createTrait(TRACKED, List.of()).id();
        var book = testData.createItemType(BOOK, null, List.of(
                property("title", PropertyType.STRING),
                property("code", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED)), List.of(),
                null, false, List.of(trackedTrait));
        bookTypeId = book.id();
        titleId = UiTestData.propertyId(book, "title");
        codeId = UiTestData.propertyId(book, "code");
        coverTypeId = testData.createItemType(COVER, null, List.of(property("caption", PropertyType.STRING)), List.of()).id();
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(
                property("credit", PropertyType.STRING),
                property("position", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED)), List.of(
                new CreatePerspectiveDefinitionMutation(bookTypeId, "cover", "d", 0, 1),
                new CreatePerspectiveDefinitionMutation(coverTypeId, "book", "d", 1, 1)))));
        var coverLink = testData.itemType(BOOK).links().get("cover").getFirst();
        bookCoverLink = coverLink.id();
        var linkProperties = schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(coverLink.linkId()))
                .findFirst().orElseThrow().properties();
        creditId = linkProperties.stream().filter(p -> p.name().equals("credit")).findFirst().orElseThrow().id();
        positionId = linkProperties.stream().filter(p -> p.name().equals("position")).findFirst().orElseThrow().id();
        published = accessService.createCategory("Published", "", "ITEM_TYPE", bookTypeId).id();
        drafted = accessService.createCategory("Drafted", "", "ITEM_TYPE", bookTypeId).id();
        approvedCover = accessService.createCategory("Approved", "", "ITEM_TYPE", coverTypeId).id();
        tracked = accessService.createCategory("Tracked", "", "TRAIT", trackedTrait).id();

        var magazine = testData.createItemType(MAGAZINE, null, List.of(
                property("headline", PropertyType.STRING),
                property("format", PropertyType.STRING),
                property("topics", PropertyType.STRING, PropertyCardinality.SET, PropertyUsage.OPTIONAL)), List.of());
        magazineTypeId = magazine.id();
        formatId = UiTestData.propertyId(magazine, "format");
        topicsId = UiTestData.propertyId(magazine, "topics");
        schemaService.applyMutations(List.of(
                new CreateControlledListMutation("formats", "UiRole formats", PropertyType.STRING, List.of(
                        new CreateControlledListMutation.Entry("PRINT", "Print"),
                        new CreateControlledListMutation.Entry("DIGITAL", "Digital"),
                        new CreateControlledListMutation.Entry("AUDIO", "Audio"))),
                new SetPropertyControlledListMutation(formatId, new NewControlledListReference("formats")),
                new CreateControlledListMutation("topics", "UiRole topics", PropertyType.STRING, List.of(
                        new CreateControlledListMutation.Entry("Science", null),
                        new CreateControlledListMutation.Entry("History", null),
                        new CreateControlledListMutation.Entry("Travel", null))),
                new SetPropertyControlledListMutation(topicsId, new NewControlledListReference("topics"))));
        issued = accessService.createCategory("Issued", "", "ITEM_TYPE", magazineTypeId).id();

        // Magazine's "cover" link, with a controlled-list link property.
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(property("side", PropertyType.STRING)), List.of(
                new CreatePerspectiveDefinitionMutation(magazineTypeId, "cover", "d", 0, 1),
                new CreatePerspectiveDefinitionMutation(coverTypeId, "magazine", "d", 0, 1)))));
        var magazineCover = testData.itemType(MAGAZINE).links().get("cover").getFirst();
        magazineCoverLink = magazineCover.id();
        sideId = schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(magazineCover.linkId())).findFirst()
                .orElseThrow().properties().getFirst().id();
        schemaService.applyMutations(List.of(
                new CreateControlledListMutation("sides", "UiRole sides", PropertyType.STRING, List.of(
                        new CreateControlledListMutation.Entry("FRONT", "Front"),
                        new CreateControlledListMutation.Entry("BACK", "Back"))),
                new SetPropertyControlledListMutation(sideId, new NewControlledListReference("sides"))));
    }

    // Roles change only through a changeset (docs/ntrloc-changesets-plan.md step 1.3): each test works in a sandbox
    // with its own, and reads what it saved there; none is left open after.
    @org.junit.jupiter.api.AfterEach
    void discardOpenChangesets() {
        var admin = principals.byId(admin().id()).orElseThrow();
        changesetService.openChangesets(admin).forEach(c -> changesetApplyService.discard(c.id(), admin));
    }

    // Opened after the test's roles exist: the tab loads them once. In a changeset, where its changes go.
    private RolesPage openRoles() {
        openAdminUiAs(admin(), "/access");
        WorkspaceSwitchPage.of(driver).startChangeset("Roles " + tag);
        roles = RolesPage.open(driver);
        return roles.itemType(BOOK);
    }

    // The roles as the open changeset has them: where the screen saves.
    private org.ntrloc.graph.changeset.ChangesetRoles saved() {
        var admin = principals.byId(admin().id()).orElseThrow();
        return changesetRoleService.roles(changesetService.openChangesets(admin).getFirst().id());
    }

    private java.util.Optional<Role> savedRole(UUID roleId) {
        return saved().find(roleId);
    }

    private UUID newGroup(String name) {
        return userGroupStore.createUserGroup(name + " " + tag).id();
    }

    private UserStore.UserRow newUser(String name) {
        return userStore.createUser(name + " " + tag, "ui-roles-" + UUID.randomUUID() + "@example.com", false);
    }

    private Role role(String name, Kind kind, boolean canDelete, Set<UUID> categories, List<RoleProperty> properties,
                      List<RoleLink> links, UUID... groups) {
        return roleOn(bookTypeId, name, kind, canDelete, categories, properties, links, groups);
    }

    private Role roleOn(UUID itemTypeId, String name, Kind kind, boolean canDelete, Set<UUID> categories,
                        List<RoleProperty> properties, List<RoleLink> links, UUID... groups) {
        Role role = roleService.createRole(new Role(null, itemTypeId, name + " " + tag, "A role for " + name, kind,
                canDelete, categories, properties, links, Set.of(), Set.of()));
        for (UUID group : groups) roleService.assign(role.id(), "USER_GROUP", group);
        return role;
    }

    private Set<UUID> assignees(Role role) {
        return Set.copyOf(saved().assignmentsOf(role.id()).stream().map(Role.Assignment::principalId).toList());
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
        assertThat(roles.assignees()).containsExactly("G Book setup " + tag, "U Feed " + tag);
        assertThat(roles.hasSection("Categories")).isFalse();
        assertThat(roles.columns("Properties")).containsExactly("Name", "Description", "Available", "Selected", "Granted");
        // A required property is always on for a creator: the schema needs it set.
        assertThat(roles.propertyGrants()).containsExactly(Map.entry("title", false), Map.entry("code", true));
        assertThat(roles.link("cover").switches()).containsExactly(Map.entry("Add", false));
        // A link not added brings none of its properties, required or not.
        assertThat(roles.linkProperties("cover", "Add")).containsExactly(Map.entry("credit", false), Map.entry("position", false));
        assertThat(roles.anySwitchEditable()).isFalse();
    }

    @Test
    void aCreatorRole_grantingALink_alwaysGrantsTheLinksRequiredProperties() {
        Role role = role("Book and cover setup", Kind.CREATOR, false, Set.of(), List.of(),
                List.of(RoleLink.of(bookCoverLink, Set.of(), List.of())), newGroup("Book and cover setup"));

        openRoles().kind("Creators").role(role.name());

        // A link created with the item carries its required properties: the schema needs them set.
        assertThat(roles.link("cover").switches()).containsExactly(Map.entry("Add", true));
        assertThat(roles.linkProperties("cover", "Add")).containsExactly(Map.entry("credit", false), Map.entry("position", true));
    }

    @Test
    void aViewerRole_showsItsCategories_andOnlyWhetherEachThingIsSeen() {
        Role role = role("Readers", Kind.VIEWER, false, Set.of(published), List.of(RoleProperty.property(titleId)),
                List.of(RoleLink.of(bookCoverLink, Set.of(), List.of())), newGroup("Readers"));

        openRoles().kind("Viewers").role(role.name());

        assertThat(roles.categories()).containsExactly("Published");
        assertThat(roles.columns("Properties")).containsExactly("Name", "Description", "Granted");
        // Nothing is implied for a viewer: a required property is seen only if granted.
        assertThat(roles.propertyGrants()).containsExactly(Map.entry("title", true), Map.entry("code", false));
        assertThat(roles.link("cover").switches()).containsExactly(Map.entry("View", true));
        assertThat(roles.linkProperties("cover", "View")).containsExactly(Map.entry("credit", false), Map.entry("position", false));
        assertThat(roles.hasSection("Delete")).isFalse();
    }

    @Test
    void anEditorRole_showsWhichLinksItAddsEditsOrRemoves_whereTo_andWhetherItDeletes() {
        Role role = role("Stewards", Kind.EDITOR, true, Set.of(published, drafted), List.of(RoleProperty.property(titleId)),
                List.of(new RoleLink(bookCoverLink, true, false, false, Set.of(approvedCover), List.of(), List.of())), newGroup("Stewards"));

        openRoles().kind("Editors").role(role.name());

        assertThat(roles.categories()).containsExactlyInAnyOrder("Published", "Drafted");
        var cover = roles.link("cover");
        assertThat(cover.categories()).containsExactly("Approved");
        assertThat(cover.switches()).containsExactly(Map.entry("Add", true), Map.entry("Edit", false), Map.entry("Remove", false));
        // A link property's switches: set when adding, changed by editing.
        assertThat(roles.linkColumns("cover")).containsExactly("Name", "Description", "Add", "Edit");
        // Adding a link always sets its required properties.
        assertThat(roles.linkProperties("cover", "Add")).containsExactly(Map.entry("credit", false), Map.entry("position", true));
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
    void choosingGroupsAndUsers_changesWhoTheRoleIsAssignedTo() {
        UUID before = newGroup("Old assignees");
        UUID after = newGroup("New assignees");
        var user = newUser("Assignee");
        Role role = role("Reassigned", Kind.EDITOR, false, Set.of(published), List.of(), List.of(), before);

        openRoles().kind("Editors").role(role.name()).edit()
                .toggleGroups("Old assignees " + tag, "New assignees " + tag)
                .toggleUsers(user.displayName());
        assertThat(roles.assignees()).containsExactly("G New assignees " + tag, "U Assignee " + tag);

        roles.save();

        roles.await().until(d -> assignees(role).equals(Set.of(after, user.id())));
        assertThat(roles.assignees()).containsExactly("G New assignees " + tag, "U Assignee " + tag);
    }

    @Test
    void cancellingAnEdit_keepsTheRolesAssignees() {
        UUID group = newGroup("Kept");
        Role role = role("Unchanged", Kind.EDITOR, false, Set.of(published), List.of(), List.of(), group);

        openRoles().kind("Editors").role(role.name()).edit().toggleGroups("Kept " + tag);
        assertThat(roles.assignees()).isEmpty();

        roles.cancel();

        assertThat(roles.editing()).isFalse();
        assertThat(roles.assignees()).containsExactly("G Kept " + tag);
        assertThat(assignees(role)).containsExactly(group);
    }

    @Test
    void theNameAndDescription_areFields_editableOnlyInEditMode() {
        Role role = role("Labelled", Kind.EDITOR, false, Set.of(published), List.of(), List.of(), newGroup("Labelled"));

        openRoles().kind("Editors").role(role.name());

        assertThat(roles.field("Description")).isEqualTo("A role for Labelled");
        assertThat(roles.fieldEditable("Name")).isFalse();
        assertThat(roles.fieldEditable("Description")).isFalse();
        roles.edit();
        assertThat(roles.fieldEditable("Name")).isTrue();
        assertThat(roles.fieldEditable("Description")).isTrue();
    }

    @Test
    void renamingARole_savesItsNameAndDescription_andKeepsEverythingElse() {
        UUID group = newGroup("Renamed");
        Role role = role("Before", Kind.EDITOR, true, Set.of(published), List.of(RoleProperty.property(titleId)), List.of(), group);

        openRoles().kind("Editors").role(role.name()).edit()
                .type("Name", "After " + tag).type("Description", "Renamed in the UI").save();

        assertThat(roles.roles()).contains("After " + tag).doesNotContain(role.name());
        Role saved = savedRole(role.id()).orElseThrow();
        assertThat(saved.name()).isEqualTo("After " + tag);
        assertThat(saved.description()).isEqualTo("Renamed in the UI");
        assertThat(saved.canDelete()).isTrue();
        assertThat(saved.categoryIds()).containsExactly(published);
        assertThat(saved.properties()).hasSize(1);
        assertThat(assignees(role)).containsExactly(group);
    }

    @Test
    void aRoleNeedsAName_andOneNoOtherRoleOfItsTypeHas() {
        Role taken = role("Taken", Kind.VIEWER, false, Set.of(published), List.of(), List.of(), newGroup("Taken"));
        Role role = role("Renaming", Kind.EDITOR, false, Set.of(published), List.of(), List.of(), newGroup("Renaming"));

        openRoles().kind("Editors").role(role.name()).edit().type("Name", " ");
        assertThat(roles.errors()).containsExactly("A role needs a name.");
        assertThat(roles.saveEnabled()).isFalse();

        // Names are unique per item type across kinds: a viewer role already has this one.
        roles.type("Name", taken.name()).saveRefused();
        assertThat(roles.errors()).containsExactly("this item type already has a role with that name");
        assertThat(roles.editing()).isTrue();
        assertThat(savedRole(role.id()).orElseThrow().name()).isEqualTo(role.name());
    }

    @Test
    void choosingCategories_offersTheTypesOwnAndItsTraits_andSavesThem() {
        UUID group = newGroup("Recategorised");
        Role role = role("Recategorised", Kind.VIEWER, false, Set.of(published), List.of(RoleProperty.property(titleId)), List.of(), group);

        openRoles().kind("Viewers").role(role.name()).edit();
        assertThat(roles.categoryOptions()).containsExactly("Drafted", "Published", "Tracked (" + TRACKED + ")");

        roles.toggleCategories("Published", "Drafted", "Tracked (" + TRACKED + ")");
        assertThat(roles.categories()).containsExactly("Drafted", "Tracked (" + TRACKED + ")");
        roles.save();

        roles.await().until(d -> savedRole(role.id()).orElseThrow().categoryIds().equals(Set.of(drafted, tracked)));
        assertThat(roles.categories()).containsExactly("Drafted", "Tracked (" + TRACKED + ")");
        assertThat(savedRole(role.id()).orElseThrow().properties()).hasSize(1);
        assertThat(assignees(role)).containsExactly(group);
    }

    @Test
    void aViewerOrEditorRole_needsAtLeastOneCategory() {
        Role role = role("Uncategorised", Kind.EDITOR, false, Set.of(published), List.of(), List.of(), newGroup("Uncategorised"));

        openRoles().kind("Editors").role(role.name()).edit().toggleCategories("Published");

        assertThat(roles.categories()).isEmpty();
        assertThat(roles.errors()).containsExactly("An editor role needs at least one category.");
        assertThat(roles.saveEnabled()).isFalse();
    }

    @Test
    void aCreatorRole_hasNoCategoriesToChoose() {
        Role role = role("No categories", Kind.CREATOR, false, Set.of(), List.of(), List.of(), newGroup("No categories"));

        openRoles().kind("Creators").role(role.name()).edit();

        assertThat(roles.hasSection("Categories")).isFalse();
    }

    // A creator role always sets what the schema requires, so a required property stays on; the rest are a choice.
    @Test
    void aCreatorRolesOptionalProperties_toggle_whileRequiredOnesStayOn() {
        Role role = role("Toggled creator", Kind.CREATOR, false, Set.of(), List.of(), List.of(), newGroup("Toggled creator"));

        openRoles().kind("Creators").role(role.name()).edit();
        assertThat(roles.propertyToggleable("code")).isFalse();
        assertThat(roles.propertyToggleable("title")).isTrue();

        roles.toggleProperty("title").save();

        assertThat(roles.propertyGrants()).containsExactly(Map.entry("title", true), Map.entry("code", true));
        assertThat(savedRole(role.id()).orElseThrow().properties())
                .extracting(RoleProperty::propertyId).containsExactly(titleId);
    }

    // Nothing is implied for an edit: an editor role grants a required property only if it says so.
    @Test
    void anEditorRolesProperties_allToggle_requiredOnesToo() {
        Role role = role("Toggled editor", Kind.EDITOR, false, Set.of(published), List.of(RoleProperty.property(titleId)),
                List.of(), newGroup("Toggled editor"));

        openRoles().kind("Editors").role(role.name()).edit();
        assertThat(roles.propertyToggleable("code")).isTrue();
        assertThat(roles.propertyToggleable("title")).isTrue();

        roles.toggleProperty("title").toggleProperty("code").save();

        assertThat(roles.propertyGrants()).containsExactly(Map.entry("title", false), Map.entry("code", true));
        assertThat(savedRole(role.id()).orElseThrow().properties())
                .extracting(RoleProperty::propertyId).containsExactly(codeId);
    }

    private RoleLink linkOf(Role role) {
        return savedRole(role.id()).orElseThrow().links().stream().filter(l -> l.perspectiveId().equals(bookCoverLink))
                .findFirst().orElse(null);
    }

    @Test
    void aViewerRole_grantsALinksProperties() {
        Role role = role("Link reader", Kind.VIEWER, false, Set.of(published),
                List.of(), List.of(RoleLink.of(bookCoverLink, Set.of(), List.of())), newGroup("Link reader"));

        openRoles().kind("Viewers").role(role.name()).edit().toggleLinkProperty("cover", "credit", "View").save();

        assertThat(roles.linkProperties("cover", "View")).containsExactly(Map.entry("credit", true), Map.entry("position", false));
        assertThat(linkOf(role).properties()).extracting(RoleProperty::propertyId).containsExactly(creditId);
    }

    @Test
    void anEditorRole_changesWhetherItAddsLinks_andWhetherItDeletes() {
        Role role = role("Link adder", Kind.EDITOR, false, Set.of(published), List.of(), List.of(), newGroup("Link adder"));

        openRoles().kind("Editors").role(role.name()).edit().toggleLink("cover", "Add").toggleCanDelete().save();

        RoleLink roleLink = linkOf(role);
        assertThat(roleLink.canAdd()).isTrue();
        assertThat(roleLink.canRemove()).isFalse();
        assertThat(savedRole(role.id()).orElseThrow().canDelete()).isTrue();
        assertThat(roles.canDelete()).isTrue();
    }

    // An editor's Add and Edit each grant their own link properties: those it sets when adding a link, and those
    // it changes on existing links.
    @Test
    void anEditorRole_grantsTheLinkPropertiesItSetsWhenAdding_apartFromThoseItEdits() {
        Role role = role("Link setter", Kind.EDITOR, false, Set.of(published), List.of(), List.of(), newGroup("Link setter"));

        openRoles().kind("Editors").role(role.name()).edit();
        // A property's switch waits for its link's.
        assertThat(roles.linkPropertyToggleable("cover", "credit", "Add")).isFalse();
        roles.toggleLink("cover", "Add");
        assertThat(roles.linkPropertyToggleable("cover", "credit", "Add")).isTrue();
        assertThat(roles.linkPropertyToggleable("cover", "position", "Add")).isFalse(); // required: always set

        roles.toggleLinkProperty("cover", "credit", "Add").toggleLink("cover", "Edit");
        // Editing needs something to change.
        assertThat(roles.errors()).containsExactly("cover: Edit is on, but none of its properties can be changed.");
        assertThat(roles.saveEnabled()).isFalse();
        roles.toggleLinkProperty("cover", "position", "Edit").save();

        RoleLink roleLink = linkOf(role);
        assertThat(roleLink.canAdd()).isTrue();
        assertThat(roleLink.canEdit()).isTrue();
        assertThat(roleLink.addProperties()).extracting(RoleProperty::propertyId).containsExactly(creditId);
        assertThat(roleLink.properties()).extracting(RoleProperty::propertyId).containsExactly(positionId);
        assertThat(roles.linkProperties("cover", "Add")).containsExactly(Map.entry("credit", true), Map.entry("position", true));
        assertThat(roles.linkProperties("cover", "Edit")).containsExactly(Map.entry("credit", false), Map.entry("position", true));
    }

    // A creator or editor names the categories the item at a link's other end must carry, and narrows a
    // controlled-list link property's values -- for an editor, separately for adding and for editing.
    @Test
    void aLinksCategoriesAndAvailableValues_areChosenPerLink() {
        Role role = roleOn(magazineTypeId, "Cover setter", Kind.EDITOR, false, Set.of(issued), List.of(),
                List.of(new RoleLink(magazineCoverLink, true, false, false, Set.of(), List.of(), List.of())), newGroup("Cover setter"));

        openMagazineRoles("Editors", role);
        assertThat(roles.link("cover").categories()).isEmpty(); // any
        roles.edit().toggleLinkCategories("cover", "Approved")
                .toggleLinkProperty("cover", "side", "Add").toggleLinkAvailable("cover", "side", "Add", "Front")
                .toggleLink("cover", "Edit").toggleLinkProperty("cover", "side", "Edit")
                .save();

        RoleLink roleLink = savedRole(role.id()).orElseThrow().links().getFirst();
        assertThat(roleLink.farCategoryIds()).containsExactly(approvedCover);
        assertThat(roleLink.addProperties()).extracting(RoleProperty::allowedValues).containsExactly(Set.of("FRONT"));
        assertThat(roleLink.properties()).extracting(RoleProperty::allowedValues).containsExactly(Set.of());
        assertThat(roles.link("cover").categories()).containsExactly("Approved");
        assertThat(roles.linkAvailable("cover", "side", "Add")).isEqualTo("Front");
        assertThat(roles.linkAvailable("cover", "side", "Edit")).isEqualTo("Any");
    }

    // The pre-fill as JSON with no spacing, however it was stored.
    private String prefill(Role role, UUID propertyId) {
        String json = savedRole(role.id()).orElseThrow().properties().stream()
                .filter(c -> propertyId.equals(c.propertyId())).findFirst().orElseThrow().prefillJson();
        return json == null ? null : tools.jackson.databind.json.JsonMapper.builder().build().readTree(json).toString();
    }

    // Selected pre-fills a creator's controlled-list property: one value or none for a single-value property,
    // several for a set.
    @Test
    void aCreatorsSelectedValues_areOneOrNone_orSeveralForASet() {
        Role role = roleOn(magazineTypeId, "Preset", Kind.CREATOR, false, Set.of(),
                List.of(RoleProperty.property(formatId), RoleProperty.property(topicsId)), List.of(), newGroup("Preset"));

        openMagazineRoles("Creators", role);
        assertThat(roles.selected("format")).isEmpty(); // nothing chosen shows nothing
        roles.edit().chooseSelected("format", "Digital").toggleSelected("topics", "Travel", "Science").save();

        assertThat(prefill(role, formatId)).isEqualTo("\"DIGITAL\"");
        assertThat(prefill(role, topicsId)).isEqualTo("[\"Science\",\"Travel\"]");
        assertThat(roles.selected("format")).isEqualTo("Digital");
        assertThat(roles.selected("topics")).isEqualTo("Science, Travel");

        roles.edit().chooseSelected("format", "None").save();
        assertThat(prefill(role, formatId)).isNull();
    }

    @Test
    void aCreatorsLinkProperty_isPrefilledToo() {
        Role role = roleOn(magazineTypeId, "Cover preset", Kind.CREATOR, false, Set.of(), List.of(),
                List.of(RoleLink.of(magazineCoverLink, Set.of(), List.of())), newGroup("Cover preset"));

        openMagazineRoles("Creators", role);
        assertThat(roles.linkColumns("cover")).containsExactly("Name", "Description", "Available", "Selected", "Add");
        roles.edit().toggleLinkProperty("cover", "side", "Add").chooseLinkSelected("cover", "side", "Back").save();

        assertThat(savedRole(role.id()).orElseThrow().links().getFirst().properties())
                .extracting(RoleProperty::prefillJson).containsExactly("\"BACK\"");
        assertThat(roles.linkAvailable("cover", "side", "Selected")).isEqualTo("Back");
    }

    @Test
    void ungrantingALink_takesItsPropertiesWithIt() {
        Role role = role("Link dropper", Kind.VIEWER, false, Set.of(published), List.of(),
                List.of(RoleLink.of(bookCoverLink, Set.of(), List.of(RoleProperty.property(creditId)))),
                newGroup("Link dropper"));

        openRoles().kind("Viewers").role(role.name()).edit().toggleLink("cover", "View");
        assertThat(roles.linkProperties("cover", "View")).containsExactly(Map.entry("credit", false), Map.entry("position", false));
        roles.save();

        assertThat(linkOf(role)).isNull();
    }

    private Role roleNamed(String name) {
        return saved().forItemType(bookTypeId).stream().filter(r -> r.name().equals(name)).findFirst().orElse(null);
    }

    // A new role starts empty and in edit mode, waits for what it needs (a viewer: a name and a category), and
    // once saved is selected in the list.
    @Test
    void aNewRole_isSetUpThenSaved() {
        UUID group = newGroup("New readers");
        String name = "New readers " + tag;

        openRoles().kind("Viewers").newRole();
        assertThat(roles.selectedRole()).isNull();
        assertThat(roles.errors()).containsExactly("A role needs a name.", "A viewer role needs at least one category.");
        assertThat(roles.saveEnabled()).isFalse();

        roles.type("Name", name).toggleCategories("Published").toggleProperty("title").toggleGroups("New readers " + tag).save();

        Role created = roleNamed(name);
        assertThat(created.kind()).isEqualTo(Kind.VIEWER);
        assertThat(created.categoryIds()).containsExactly(published);
        assertThat(created.properties()).extracting(RoleProperty::propertyId).containsExactly(titleId);
        assertThat(assignees(created)).containsExactly(group);
        assertThat(roles.selectedRole()).isEqualTo(name);
        assertThat(roles.heading()).isEqualTo(name);
    }

    @Test
    void cancellingANewRole_savesNothing() {
        Role existing = role("Kept", Kind.VIEWER, false, Set.of(published), List.of(), List.of(), newGroup("Kept"));

        openRoles().kind("Viewers").role(existing.name()).newRole().type("Name", "Never saved " + tag).cancel();

        assertThat(roleNamed("Never saved " + tag)).isNull();
        assertThat(roles.editing()).isFalse();
        assertThat(roles.selectedRole()).isEqualTo(existing.name());
    }

    // Live is read-only: starting an edit asks for a changeset first (with none open, a new one), then shows the roles
    // as it has them, to make the change there. No sandbox is involved.
    @Test
    void editingWhileLive_asksForAChangeset_thenEditsInIt() {
        Role role = role("Live", Kind.EDITOR, false, Set.of(published), List.of(), List.of());
        openAdminUiAs(admin(), "/access");
        roles = RolesPage.open(driver).itemType(BOOK).kind("Editors").role(role.name());
        var switcher = WorkspaceSwitchPage.of(driver);

        roles.pressEdit();
        assertThat(switcher.dialogTitle()).isEqualTo("New changeset");
        switcher.createInDialog("Live edit " + tag);

        assertThat(switcher.changeset()).isEqualTo("CHANGESET Live edit " + tag);
        assertThat(switcher.sandbox()).isEqualTo("No sandbox");
        // The screen reads the changeset's roles: once they're there, edit.
        roles = RolesPage.open(driver).itemType(BOOK).kind("Editors").role(role.name()).edit();
        assertThat(roles.editing()).isTrue();
    }

    // Someone else saving the role while it's being edited shows at once (pushed), and the edit can take their
    // changes rather than overwrite them (notes §51).
    @Test
    void aRoleSavedBySomeoneElse_whileItsBeingEdited_isFlaggedAtOnce() {
        Role role = role("Shared", Kind.EDITOR, false, Set.of(published), List.of(), List.of());
        openRoles().kind("Editors").role(role.name()).edit();

        var admin = principals.byId(admin().id()).orElseThrow();
        var changeset = changesetService.openChangesets(admin).getFirst();
        var scope = new org.ntrloc.graph.changeset.ChangesetScope(changeset, admin);
        var read = changesetRoleService.role(changeset.id(), role.id()).orElseThrow();
        changesetRoleService.save(scope, new Role(role.id(), role.itemTypeId(), role.name() + " (theirs)", role.description(), role.kind(),
                role.canDelete(), role.categoryIds(), role.properties(), role.links(), role.transitionIds(), role.stateMachineStartIds()),
                read.assignments(), read.version());

        roles.await().until(d -> roles.changedMeanwhile().contains("changed in the changeset since you started editing"));
        roles.takeTheirChanges();
        roles.await().until(d -> roles.changedMeanwhile().isEmpty());
        roles.save();
        assertThat(savedRole(role.id()).orElseThrow().name()).isEqualTo(role.name() + " (theirs)");
    }

    // Applying from the Roles screen goes back to live, which then shows the applied change (and no error from the
    // changeset just closed).
    @Test
    void applyingFromTheRolesScreen_showsLiveWithTheChange() {
        Role role = role("To apply", Kind.EDITOR, false, Set.of(published), List.of(), List.of());
        openRoles().kind("Editors").role(role.name()).edit().type("Name", role.name() + " applied").save();

        var switcher = WorkspaceSwitchPage.of(driver);
        switcher.apply();
        switcher.done();

        assertThat(switcher.changeset()).isEqualTo("Live");
        roles = RolesPage.open(driver).itemType(BOOK).kind("Editors");
        roles.await().until(d -> roles.roles().contains(role.name() + " applied"));
        assertThat(driver.findElements(org.openqa.selenium.By.cssSelector(".access-view-error"))).isEmpty();
        assertThat(roleService.getRole(role.id()).orElseThrow().name()).isEqualTo(role.name() + " applied");
    }

    // Deleting asks first, saying who loses the role; cancelling keeps it.
    @Test
    void aRole_isDeletedOnceConfirmed() {
        Role role = role("Doomed", Kind.EDITOR, false, Set.of(published), List.of(), List.of(), newGroup("Doomed"));

        openRoles().kind("Editors").role(role.name()).delete();
        assertThat(roles.deleteMessage()).startsWith("Doomed " + tag + " will lose what it grants");
        roles.cancelDelete();
        assertThat(savedRole(role.id())).isPresent();

        roles.delete().confirmDelete();
        roles.await().until(d -> !roles.roles().contains(role.name()));
        assertThat(savedRole(role.id())).isEmpty();
    }

    private RolesPage openMagazineRoles(String kind, Role role) {
        openRoles();
        return roles.itemType(MAGAZINE).kind(kind).role(role.name());
    }

    private Set<String> allowedValues(Role role, UUID propertyId) {
        return savedRole(role.id()).orElseThrow().properties().stream()
                .filter(c -> propertyId.equals(c.propertyId())).findFirst().orElseThrow().allowedValues();
    }

    // Available narrows which of a controlled list's values the role may choose: one value or a set alike.
    @Test
    void availableValues_narrowWhichListValuesTheRoleMayChoose_forOneValueOrASet() {
        Role role = roleOn(magazineTypeId, "Limited", Kind.EDITOR, false, Set.of(issued),
                List.of(RoleProperty.property(formatId), RoleProperty.property(topicsId)), List.of(), newGroup("Limited"));

        openMagazineRoles("Editors", role);
        assertThat(roles.available("format")).isEqualTo("Any");
        roles.edit();
        assertThat(roles.hasAvailable("headline")).isFalse(); // not a controlled-list property

        roles.toggleAvailable("format", "Digital").toggleAvailable("topics", "Travel", "Science").save();

        assertThat(allowedValues(role, formatId)).containsExactly("DIGITAL");
        assertThat(allowedValues(role, topicsId)).containsExactlyInAnyOrder("Science", "Travel");
        // By label, in the list's own order.
        assertThat(roles.available("format")).isEqualTo("Digital");
        assertThat(roles.available("topics")).isEqualTo("Science, Travel");
    }

    @Test
    void aCreatorsSelectedValue_mustBeOneOfTheAvailableValues() {
        Role role = roleOn(magazineTypeId, "Prefilled", Kind.CREATOR, false, Set.of(),
                List.of(new RoleProperty(formatId, null, Set.of(), "\"PRINT\"")), List.of(), newGroup("Prefilled"));

        openMagazineRoles("Creators", role).edit().toggleAvailable("format", "Digital");

        assertThat(roles.errors()).containsExactly("format's selected value, PRINT, isn't one of its available values.");
        assertThat(roles.saveEnabled()).isFalse();

        roles.toggleAvailable("format", "Print");
        assertThat(roles.errors()).isEmpty();
        roles.save();
        assertThat(allowedValues(role, formatId)).containsExactlyInAnyOrder("PRINT", "DIGITAL");
    }
}
