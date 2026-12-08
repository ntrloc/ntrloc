package org.ntrloc.graph.db.partition.authorization;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.schema.ControlledListService;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateControlledListMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DeleteItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DeleteLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DeletePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.NewControlledListReference;
import org.ntrloc.graph.db.partition.schema.definition.mutation.SetPropertyControlledListMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.UpdateControlledListMutation;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Removing or narrowing what a role names is refused while the role names it (docs/ntrloc-roles-plan.md, C.3
// server gaps): the admin changes the role first. Only removing the role's own item type takes it along (dormant).
class RolesHoldOffSchemaChangesIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private ControlledListService controlledLists;

    @Autowired
    private RoleService roleService;

    @Autowired
    private TestRoles roles;

    // A Book with a note and a format (a list: PRINT, DIGITAL), linked to Authors (Book.authors, Author.books).
    private String bookName;
    private UUID bookId;
    private UUID authorId;
    private UUID noteId;
    private UUID formatId;
    private UUID authorsId;
    private UUID linkId;

    @BeforeEach
    void createBooksAndAuthors() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        bookName = "Book" + suffix;
        bookId = createType(bookName, optional("note"), optional("format"));
        authorId = createType("Author" + suffix, optional("name"));
        AdminItemDefinitionView book = type(bookId);
        noteId = propertyOf(book, "note");
        formatId = propertyOf(book, "format");
        schemaService.applyMutations(List.of(
                new CreateControlledListMutation("formats", "Formats " + suffix, PropertyType.STRING,
                        List.of(new CreateControlledListMutation.Entry("PRINT", null), new CreateControlledListMutation.Entry("DIGITAL", null))),
                new SetPropertyControlledListMutation(formatId, new NewControlledListReference("formats")),
                new CreateLinkDefinitionMutation(List.of(), List.of(
                        new CreatePerspectiveDefinitionMutation(bookId, "authors", "d", 0, null),
                        new CreatePerspectiveDefinitionMutation(authorId, "books", "d", 0, null)), List.of())));
        authorsId = type(bookId).links().get("authors").getFirst().id();
        linkId = type(bookId).links().get("authors").getFirst().linkId();
    }

    @Test
    void deletingAPropertyARoleIncludes_isRefused_namingTheRoleAndTheProperty() {
        Role editor = roles.editor(bookId).categories(roles.category(bookId)).properties(noteId).create();

        assertThatThrownBy(() -> apply(new DeletePropertyDefinitionMutation(noteId)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'" + editor.name() + "' (" + bookName + " editor), property 'note'");
        assertThat(type(bookId).properties()).extracting(p -> p.name()).contains("note");

        roleService.deleteRole(editor.id());
        apply(new DeletePropertyDefinitionMutation(noteId));
        assertThat(type(bookId).properties()).extracting(p -> p.name()).doesNotContain("note");
    }

    @Test
    void removingAListValueARoleAllowsOrPrefills_isRefused_butOtherValuesGoFreely() {
        Role creator = roleService.createRole(new Role(null, bookId, "Print creator", null, Role.Kind.CREATOR, false, Set.of(),
                List.of(new Role.RoleProperty(formatId, null, Set.of("PRINT"), "\"PRINT\"")), List.of(), Set.of(), Set.of()));
        UUID listId = controlledLists.getListForProperty(formatId).orElseThrow().id();

        assertThatThrownBy(() -> apply(new UpdateControlledListMutation(listId, null, List.of(new UpdateControlledListMutation.Entry("DIGITAL", null)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'" + creator.name() + "' (" + bookName + " creator), property 'format': 'PRINT' isn't in the property's list")
                .hasMessageContaining("the pre-fill isn't in the property's list");

        apply(new UpdateControlledListMutation(listId, null, List.of(new UpdateControlledListMutation.Entry("PRINT", null))));
        assertThat(controlledLists.getValues(listId, PropertyType.STRING)).extracting(v -> v.value()).containsExactly("PRINT");
    }

    @Test
    void deletingALinkARolesLinkListUses_isRefused() {
        Role editor = roles.editor(bookId).categories(roles.category(bookId)).link(authorsId, true, false).create();

        assertThatThrownBy(() -> apply(new DeleteLinkDefinitionMutation(linkId)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'" + editor.name() + "' (" + bookName + " editor), link list 'authors'");
        assertThat(type(bookId).links()).containsKey("authors");
    }

    @Test
    void deletingAnItemType_takesItsOwnRolesWithIt() {
        UUID loneId = createType("Lone" + UUID.randomUUID().toString().replace("-", ""), optional("name"));
        Role creator = roles.creator(loneId).properties(propertyOf(type(loneId), "name")).create();

        apply(new DeleteItemDefinitionMutation(loneId));

        assertThat(roleService.getRole(creator.id())).isEmpty();
    }

    private void apply(DefinitionMutation mutation) {
        schemaService.applyMutations(List.of(mutation));
    }

    private UUID createType(String name, CreatePropertyDefinitionMutation... properties) {
        apply(new CreateItemDefinitionMutation(name, "d", List.of(properties), null, false, null));
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow().id();
    }

    private static CreatePropertyDefinitionMutation optional(String name) {
        return new CreatePropertyDefinitionMutation(name, "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false);
    }

    private AdminItemDefinitionView type(UUID id) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow();
    }

    private static UUID propertyOf(AdminItemDefinitionView type, String name) {
        return type.properties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }
}
