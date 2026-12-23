/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateControlledListMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.NewControlledListReference;
import org.ntrloc.graph.configuration.schema.mutation.SetPropertyControlledListMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Edits checked against editor roles (docs/ntrloc-roles-plan.md B.3): one editor role over one of the item's
// categories must include the whole edit, each value within its allowed values -- roles aren't combined.
class EditUnderEditorRolesIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private TestRoles roles;

    @Autowired
    private ManualCategoryAssignmentService categoryAssignment;

    @Autowired
    private UserStore userStore;

    private String product;
    private UUID productTypeId;
    private UUID name;
    private UUID note;
    private UUID medium;
    private UUID trade;
    private UUID item;
    private NtrlocPrincipal admin;
    private NtrlocPrincipal editor;

    @BeforeEach
    void aProductInTrade() {
        product = "EditProduct" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(product, "d", List.of(
                property("name", PropertyUsage.REQUIRED), property("note", PropertyUsage.OPTIONAL), property("medium", PropertyUsage.OPTIONAL)),
                null, false, null)));
        AdminItemDefinitionView type = schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(product)).findFirst().orElseThrow();
        productTypeId = type.id();
        name = propertyId(type, "name");
        note = propertyId(type, "note");
        medium = propertyId(type, "medium");
        schemaService.applyMutations(List.of(
                new CreateControlledListMutation("media", "Media " + product, PropertyType.STRING,
                        List.of(new CreateControlledListMutation.Entry("PRINT", null), new CreateControlledListMutation.Entry("DIGITAL", null))),
                new SetPropertyControlledListMutation(medium, new NewControlledListReference("media"))));

        var adminUser = userStore.createUser("Admin", "euer-admin-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(adminUser.id(), "Admin", adminUser.email(), Set.of(), true);
        var editorUser = userStore.createUser("Editor", "euer-" + UUID.randomUUID() + "@example.com", false);
        editor = TestPrincipals.of(editorUser.id(), "Editor", editorUser.email(), Set.of(), false);

        trade = roles.category(productTypeId);
        item = processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, product, Map.of("name", "Widget"))), List.of()), admin)
                .items().getFirst().itemId();
        categoryAssignment.addItemCategory(item, trade, admin, "test");
    }

    private static CreatePropertyDefinitionMutation property(String name, PropertyUsage usage) {
        return new CreatePropertyDefinitionMutation(name, "d", PropertyType.STRING, PropertyCardinality.SINGLE, usage, false);
    }

    private static UUID propertyId(AdminItemDefinitionView type, String name) {
        return type.properties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }

    private MutationResponse edit(Map<String, Object> properties) {
        return processor.process(new MutationRequest(List.of(new ItemUpdateMutation(item, properties)), List.of()), editor);
    }

    private void refused(Map<String, Object> properties, String reason) {
        assertThatThrownBy(() -> edit(properties)).isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().contains("Not permitted to make this edit") && err.message().contains(reason)));
    }

    @Test
    void anEditTheRoleIncludes_isMade_andOneItDoesnt_isRefused() {
        roles.editor(productTypeId).categories(trade).properties(note).grantToUser(editor.id());

        assertThat(edit(Map.of("note", "n")).items()).hasSize(1);
        refused(Map.of("name", "Gadget"), "property 'name' can't be changed"); // required, but not implied for an edit
    }

    @Test
    void aValue_mustBeAmongTheAllowedValues() {
        roles.editor(productTypeId).categories(trade).allowedValues(medium, "PRINT").grantToUser(editor.id());

        assertThat(edit(Map.of("medium", "PRINT")).items()).hasSize(1);
        refused(Map.of("medium", "DIGITAL"), "property 'medium' must be one of [PRINT]");
    }

    // The owner TRADE / medium PRINT example (notes §46.5): two roles each allowing part of an edit don't add up.
    @Test
    void rolesArentCombined() {
        roles.editor(productTypeId).categories(trade).properties(note).grantToUser(editor.id());
        roles.editor(productTypeId).categories(trade).properties(name).grantToUser(editor.id());

        assertThat(edit(Map.of("note", "n")).items()).hasSize(1);
        assertThat(edit(Map.of("name", "Gadget")).items()).hasSize(1);
        refused(Map.of("note", "n", "name", "Gadget"), "none of your roles allows this edit on its own");
    }

    @Test
    void aRoleOverAnotherCategory_doesntApply() {
        UUID education = roles.category(productTypeId);
        roles.editor(productTypeId).categories(education).properties(note).grantToUser(editor.id());

        refused(Map.of("note", "n"), "you hold no role that edits this item");
    }

    @Test
    void aViewerRole_editsNothing() {
        roles.viewer(productTypeId).categories(trade).properties(note).grantToUser(editor.id());

        refused(Map.of("note", "n"), "you hold no role that edits this item");
    }
}
