package org.ntrloc.graph.db.partition.authorization;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.partition.authorization.RoleValidator.Problem;
import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.Role.Kind;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleBinaryLink;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleProperty;
import org.ntrloc.graph.db.partition.authorization.repository.UserGrantsView;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateBinaryLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DeleteBinaryLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Roles include binary links as they include item links (docs/ntrloc-binary-space-plan.md §5.3), and compile them to
// grants of their own: a viewer sees a binary link and the link properties it lists; an editor attaches, detaches and
// changes link properties as it says.
class BinaryLinkRoleIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private RoleService roleService;

    @Autowired
    private RoleValidator validator;

    @Autowired
    private AccessService accessService;

    @Autowired
    private GrantStoreReader grants;

    @Autowired
    private UserStore userStore;

    @Autowired
    private RoleWarnings roleWarnings;

    @Autowired
    private AccessFacts accessFacts;

    private String bookName;
    private UUID bookId;
    private UUID category;
    private AdminBinaryLinkPerspectiveView cover;
    private UUID caption;

    @BeforeEach
    void createBooksWithCovers() {
        bookName = "Book" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(bookName, "d", List.of(), null, false, null)));
        bookId = book().id();
        schemaService.applyMutations(List.of(new CreateBinaryLinkDefinitionMutation(
                new CreateBinaryLinkPerspectiveDefinitionMutation(bookId, null, "cover", "d", 0, 1, "image"),
                List.of(new CreatePropertyDefinitionMutation("caption", "d", PropertyType.STRING, PropertyCardinality.SINGLE,
                        PropertyUsage.OPTIONAL, false)),
                List.of())));
        cover = book().binaryLinks().get("cover");
        caption = schemaService.getAdminSchema().binaryLinks().stream().filter(l -> l.id().equals(cover.linkId())).findFirst()
                .orElseThrow().properties().getFirst().id();
        category = accessService.createCategory("bl-" + UUID.randomUUID(), "d", "ITEM_TYPE", bookId).id();
    }

    @Test
    void aViewer_seesTheBinaryLink_andTheLinkPropertiesItLists_andChangesNothing() {
        UUID user = holderOf(role(Kind.VIEWER, RoleBinaryLink.of(cover.id(), List.of(RoleProperty.property(caption)))));

        UserGrantsView view = grants.getGrantsView().forUser(user, Set.of());

        assertThat(view.mayReadBinaryLink(() -> Set.of(category), cover.id())).isTrue();
        assertThat(view.mayReadBinaryLinkProperty(() -> Set.of(category), caption)).isTrue();
        assertThat(view.mayCreateBinaryLink(() -> Set.of(category), cover.id())).isFalse();
        assertThat(view.mayDeleteBinaryLink(() -> Set.of(category), cover.id())).isFalse();
        assertThat(view.mayWriteBinaryLinkProperty(() -> Set.of(category), caption)).isFalse();
    }

    @Test
    void anEditor_attachesDetachesAndEdits_asItSays_onItemsInItsCategories() {
        UUID user = holderOf(role(Kind.EDITOR,
                new RoleBinaryLink(cover.id(), true, true, false, List.of(RoleProperty.property(caption)), List.of())));

        UserGrantsView view = grants.getGrantsView().forUser(user, Set.of());

        assertThat(view.mayCreateBinaryLink(() -> Set.of(category), cover.id())).isTrue();
        assertThat(view.mayDeleteBinaryLink(() -> Set.of(category), cover.id())).as("removing isn't on").isFalse();
        assertThat(view.mayWriteBinaryLinkProperty(() -> Set.of(category), caption)).isTrue();
        assertThat(view.mayCreateBinaryLink(() -> Set.of(UUID.randomUUID()), cover.id())).as("another category").isFalse();
    }

    @Test
    void aRolesBinaryLinks_areKeptAsSaved() {
        RoleBinaryLink link = new RoleBinaryLink(cover.id(), true, false, true, List.of(), List.of(RoleProperty.property(caption)));
        Role saved = role(Kind.EDITOR, link);

        assertThat(roleService.getRole(saved.id()).orElseThrow().binaryLinks()).containsExactly(link);
    }

    @Test
    void aRolesBinaryLinks_mustBeTheTypes_andGrantWhatTheKindMay() {
        assertThat(problems(Kind.VIEWER, RoleBinaryLink.of(UUID.randomUUID(), List.of())))
                .containsExactly(new Problem("binaryLinks[0]", "no such binary link on this item type"));
        assertThat(problems(Kind.VIEWER, new RoleBinaryLink(cover.id(), true, false, false, List.of(), List.of())))
                .containsExactly(new Problem("binaryLinks[0]", "only editor roles add, edit or remove binary links"));
        assertThat(problems(Kind.EDITOR, RoleBinaryLink.of(cover.id(), List.of())))
                .containsExactly(new Problem("binaryLinks[0]", "an editor role's binary link adds, edits or removes binary links"));
        assertThat(problems(Kind.EDITOR, new RoleBinaryLink(cover.id(), false, true, false, List.of(), List.of())))
                .containsExactly(new Problem("binaryLinks[0].properties", "editing binary links needs at least one binary link property to change"));
    }

    @Test
    void deletingABinaryLinkARoleIncludes_isRefused_namingTheRoleAndTheBinaryLink() {
        Role viewer = role(Kind.VIEWER, RoleBinaryLink.of(cover.id(), List.of()));

        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new DeleteBinaryLinkDefinitionMutation(cover.linkId()))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'" + viewer.name() + "' (" + bookName + " viewer), binary link 'cover'");
        assertThat(book().binaryLinks()).containsKey("cover");
    }

    @Test
    void aBinaryLinkNoRoleShows_isUnseen_asAreItsPropertiesARoleLeavesOut() {
        assertThat(unseenBinaryParts()).containsExactly(org.assertj.core.groups.Tuple.tuple("BINARY_LINK", "cover", null));

        holderOf(role(Kind.VIEWER, RoleBinaryLink.of(cover.id(), List.of())));

        assertThat(unseenBinaryParts()).containsExactly(org.assertj.core.groups.Tuple.tuple("BINARY_LINK_PROPERTY", "caption", "cover"));
    }

    @Test
    void whatABinaryLinkGrants_readsAsWhatItsHolderMayDo() {
        Role editor = role(Kind.EDITOR, new RoleBinaryLink(cover.id(), true, false, true, List.of(), List.of()));

        assertThat(accessFacts.describe(accessFacts.of(List.of(editor)))).contains(
                "sees a " + bookName + "'s 'cover' binaries",
                "attaches a " + bookName + "'s 'cover' binaries",
                "detaches a " + bookName + "'s 'cover' binaries");
    }

    private List<org.assertj.core.groups.Tuple> unseenBinaryParts() {
        return roleWarnings.unseen(bookId).stream().filter(u -> u.kind().startsWith("BINARY_LINK"))
                .map(u -> org.assertj.core.groups.Tuple.tuple(u.kind(), u.name(), u.linkList())).toList();
    }

    private Role role(Kind kind, RoleBinaryLink link) {
        return roleService.createRole(new Role(null, bookId, kind + " " + UUID.randomUUID(), null, kind, false,
                Set.of(category), List.of(), List.of(), List.of(link), Set.of(), Set.of()));
    }

    private List<Problem> problems(Kind kind, RoleBinaryLink link) {
        return validator.check(new Role(null, bookId, "Checked", null, kind, false, Set.of(category), List.of(), List.of(), List.of(link),
                Set.of(), Set.of()));
    }

    private UUID holderOf(Role role) {
        UUID user = userStore.createUser("User", "bl-" + UUID.randomUUID() + "@example.com", false).id();
        roleService.assign(role.id(), "USER", user);
        return user;
    }

    private AdminItemDefinitionView book() {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(bookName)).findFirst().orElseThrow();
    }
}
