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
    private static UUID bookTypeId;
    private static UUID coverTypeId;
    private static UUID titleId;
    private static UUID codeId;
    private static UUID bookCoverLink; // Book's "cover" link list
    private static UUID creditId; // its optional property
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
        creditId = schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(coverLink.linkId())).findFirst()
                .orElseThrow().properties().stream().filter(p -> p.name().equals("credit")).findFirst().orElseThrow().id();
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
        return roleOn(bookTypeId, name, kind, canDelete, categories, properties, links, groups);
    }

    private Role roleOn(UUID itemTypeId, String name, Kind kind, boolean canDelete, Set<UUID> categories,
                        List<PropertyCover> properties, List<LinkCover> links, UUID... groups) {
        Role role = roleService.createRole(new Role(null, itemTypeId, name + " " + tag, "A role for " + name, kind,
                canDelete, categories, properties, links, Set.of(), Set.of()));
        for (UUID group : groups) roleService.assign(role.id(), "USER_GROUP", group);
        return role;
    }

    private Set<UUID> assignees(Role role) {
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
        assertThat(roles.assignees()).containsExactly("G Book setup " + tag, "U Feed " + tag);
        assertThat(roles.hasSection("Categories")).isFalse();
        assertThat(roles.columns("Properties")).containsExactly("Name", "Description", "Available", "Selected", "Granted");
        // A required property is always on for a creator: the schema needs it set.
        assertThat(roles.propertyGrants()).containsExactly(Map.entry("title", false), Map.entry("code", true));
        assertThat(roles.link("cover").switches()).containsExactly(Map.entry("Granted", false));
        // A link not granted brings none of its properties, required or not.
        assertThat(roles.linkPropertyGrants("cover")).containsExactly(Map.entry("credit", false), Map.entry("position", false));
        assertThat(roles.anySwitchEditable()).isFalse();
    }

    @Test
    void aCreatorRole_grantingALink_alwaysGrantsTheLinksRequiredProperties() {
        Role role = role("Book and cover setup", Kind.CREATOR, false, Set.of(), List.of(),
                List.of(new LinkCover(bookCoverLink, false, false, Set.of(), List.of())), newGroup("Book and cover setup"));

        openRoles().kind("Creators").role(role.name());

        // A link created with the item carries its required properties: the schema needs them set.
        assertThat(roles.link("cover").switches()).containsExactly(Map.entry("Granted", true));
        assertThat(roles.linkPropertyGrants("cover")).containsExactly(Map.entry("credit", false), Map.entry("position", true));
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
        assertThat(roles.linkPropertyGrants("cover")).containsExactly(Map.entry("credit", false), Map.entry("position", false));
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
        Role role = role("Before", Kind.EDITOR, true, Set.of(published), List.of(PropertyCover.property(titleId)), List.of(), group);

        openRoles().kind("Editors").role(role.name()).edit()
                .type("Name", "After " + tag).type("Description", "Renamed in the UI").save();

        assertThat(roles.roles()).contains("After " + tag).doesNotContain(role.name());
        Role saved = roleService.getRole(role.id()).orElseThrow();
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
        assertThat(roleService.getRole(role.id()).orElseThrow().name()).isEqualTo(role.name());
    }

    @Test
    void choosingCategories_offersTheTypesOwnAndItsTraits_andSavesThem() {
        UUID group = newGroup("Recategorised");
        Role role = role("Recategorised", Kind.VIEWER, false, Set.of(published), List.of(PropertyCover.property(titleId)), List.of(), group);

        openRoles().kind("Viewers").role(role.name()).edit();
        assertThat(roles.categoryOptions()).containsExactly("Drafted", "Published", "Tracked (" + TRACKED + ")");

        roles.toggleCategories("Published", "Drafted", "Tracked (" + TRACKED + ")");
        assertThat(roles.categories()).containsExactly("Drafted", "Tracked (" + TRACKED + ")");
        roles.save();

        roles.await().until(d -> roleService.getRole(role.id()).orElseThrow().categoryIds().equals(Set.of(drafted, tracked)));
        assertThat(roles.categories()).containsExactly("Drafted", "Tracked (" + TRACKED + ")");
        assertThat(roleService.getRole(role.id()).orElseThrow().properties()).hasSize(1);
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
        assertThat(roleService.getRole(role.id()).orElseThrow().properties())
                .extracting(PropertyCover::propertyId).containsExactly(titleId);
    }

    // Nothing is implied for an edit: an editor role grants a required property only if it says so.
    @Test
    void anEditorRolesProperties_allToggle_requiredOnesToo() {
        Role role = role("Toggled editor", Kind.EDITOR, false, Set.of(published), List.of(PropertyCover.property(titleId)),
                List.of(), newGroup("Toggled editor"));

        openRoles().kind("Editors").role(role.name()).edit();
        assertThat(roles.propertyToggleable("code")).isTrue();
        assertThat(roles.propertyToggleable("title")).isTrue();

        roles.toggleProperty("title").toggleProperty("code").save();

        assertThat(roles.propertyGrants()).containsExactly(Map.entry("title", false), Map.entry("code", true));
        assertThat(roleService.getRole(role.id()).orElseThrow().properties())
                .extracting(PropertyCover::propertyId).containsExactly(codeId);
    }

    private LinkCover linkCover(Role role) {
        return roleService.getRole(role.id()).orElseThrow().links().stream().filter(l -> l.perspectiveId().equals(bookCoverLink))
                .findFirst().orElse(null);
    }

    @Test
    void aViewerRole_grantsALinksProperties() {
        Role role = role("Link reader", Kind.VIEWER, false, Set.of(published),
                List.of(), List.of(new LinkCover(bookCoverLink, false, false, Set.of(), List.of())), newGroup("Link reader"));

        openRoles().kind("Viewers").role(role.name()).edit().toggleLinkProperty("cover", "credit").save();

        assertThat(roles.linkPropertyGrants("cover")).containsExactly(Map.entry("credit", true), Map.entry("position", false));
        assertThat(linkCover(role).properties()).extracting(PropertyCover::propertyId).containsExactly(creditId);
    }

    @Test
    void anEditorRole_changesWhetherItAddsLinks_andWhetherItDeletes() {
        Role role = role("Link adder", Kind.EDITOR, false, Set.of(published), List.of(), List.of(), newGroup("Link adder"));

        openRoles().kind("Editors").role(role.name()).edit();
        // Adding links needs the link list granted, so turning on Add grants it too.
        roles.toggleLink("cover", "Add");
        assertThat(roles.link("cover").switches()).containsExactly(
                Map.entry("Add", true), Map.entry("Remove", false), Map.entry("Granted", true));
        roles.toggleCanDelete().save();

        LinkCover cover = linkCover(role);
        assertThat(cover.canAdd()).isTrue();
        assertThat(cover.canRemove()).isFalse();
        assertThat(roleService.getRole(role.id()).orElseThrow().canDelete()).isTrue();
        assertThat(roles.canDelete()).isTrue();
    }

    @Test
    void ungrantingALink_takesItsPropertiesWithIt() {
        Role role = role("Link dropper", Kind.VIEWER, false, Set.of(published), List.of(),
                List.of(new LinkCover(bookCoverLink, false, false, Set.of(), List.of(PropertyCover.property(creditId)))),
                newGroup("Link dropper"));

        openRoles().kind("Viewers").role(role.name()).edit().toggleLink("cover", "Granted");
        assertThat(roles.linkPropertyGrants("cover")).containsExactly(Map.entry("credit", false), Map.entry("position", false));
        roles.save();

        assertThat(linkCover(role)).isNull();
    }

    private RolesPage openMagazineRoles(String kind, Role role) {
        openRoles();
        return roles.itemType(MAGAZINE).kind(kind).role(role.name());
    }

    private Set<String> allowedValues(Role role, UUID propertyId) {
        return roleService.getRole(role.id()).orElseThrow().properties().stream()
                .filter(c -> propertyId.equals(c.propertyId())).findFirst().orElseThrow().allowedValues();
    }

    // Available narrows which of a controlled list's values the role may choose: one value or a set alike.
    @Test
    void availableValues_narrowWhichListValuesTheRoleMayChoose_forOneValueOrASet() {
        Role role = roleOn(magazineTypeId, "Limited", Kind.EDITOR, false, Set.of(issued),
                List.of(PropertyCover.property(formatId), PropertyCover.property(topicsId)), List.of(), newGroup("Limited"));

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
                List.of(new PropertyCover(formatId, null, Set.of(), "\"PRINT\"")), List.of(), newGroup("Prefilled"));

        openMagazineRoles("Creators", role).edit().toggleAvailable("format", "Digital");

        assertThat(roles.errors()).containsExactly("format's selected value, PRINT, isn't one of its available values.");
        assertThat(roles.saveEnabled()).isFalse();

        roles.toggleAvailable("format", "Print");
        assertThat(roles.errors()).isEmpty();
        roles.save();
        assertThat(allowedValues(role, formatId)).containsExactlyInAnyOrder("PRINT", "DIGITAL");
    }
}
