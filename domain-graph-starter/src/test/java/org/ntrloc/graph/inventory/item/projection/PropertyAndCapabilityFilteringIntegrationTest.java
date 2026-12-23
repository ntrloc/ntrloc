/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.LinkProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedLink;
import org.ntrloc.graph.inventory.item.projection.lang.TermsFacetFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.configuration.access.group.DefaultUserGroupInitializer;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkEndpoint;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.inventory.lang.Operator;
import org.ntrloc.graph.inventory.lang.OrPredicate;
import org.ntrloc.graph.inventory.lang.PropertyExistencePredicate;
import org.ntrloc.graph.inventory.lang.PropertyValuePredicate;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Slice C: mode-2 (field/capability-affecting) permission resolution -- property:read/write and
// link_property:read/write filtering, plus item:delete/link:delete capability flags. Access comes only
// from roles (docs/ntrloc-roles-plan.md A.4): each test gives its fixture user a viewer or editor role
// over a category put on the item under test, so it isolates the property/capability gate specifically
// -- the mode-1 existence gate is covered by InstanceReadFilteringIntegrationTest.
//
// Link grants are anchored to the *source* item's own category (categories only ever apply to items,
// never links), so every link-related test below includes the link list in a role on the product.
class PropertyAndCapabilityFilteringIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ItemReadService itemReadService;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private ManualCategoryAssignmentService categoryAssignmentService;

    @Autowired
    private TestRoles roles;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private DefaultUserGroupInitializer defaultUserGroupInitializer;

    @Autowired
    private SchemaService schemaService;

    // Not static/final: needs a real, backed security_user row now that ledger_entry.created_by
    // (Part E) has a NOT NULL FK to security_user.id -- created fresh per test in setUp() via the
    // already-autowired userStore, which a static initializer can't reach.
    private NtrlocPrincipal ADMIN;

    @BeforeEach
    void setUpAdmin() {
        var user = userStore.createUser("Root", "pcf-root-" + UUID.randomUUID() + "@example.com", true);
        ADMIN = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
    }

    private UUID createProduct(String name, String color) {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(),
                Map.of(fixture.namePropertyId(), name, fixture.colorPropertyId(), color), Map.of(), Set.of())), txn, ADMIN.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    private UUID createContributor() {
        UUID id = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(id, fixture.contributorTypeId(),
                Map.of(fixture.contributorNamePropertyId(), "Ada"), Map.of(), Set.of())), txn, ADMIN.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return id;
    }

    private UUID createLink(UUID productId, UUID contributorId, String role) {
        UUID linkId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkCreateEntry(linkId, fixture.linkTypeId(),
                new ItemLinkEndpoint(fixture.productPerspectiveId(), productId),
                new ItemLinkEndpoint(fixture.contributorPerspectiveId(), contributorId),
                Map.of(fixture.rolePropertyId(), role))), txn, ADMIN.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return linkId;
    }

    private NtrlocPrincipal newUserInEveryoneUserGroup() {
        var user = userStore.createUser("Restricted", "pcf-" + UUID.randomUUID() + "@example.com", false);
        UUID everyoneUserGroupId = defaultUserGroupInitializer.getDefaultUserGroupId();
        userGroupStore.addUserToUserGroup(user.id(), everyoneUserGroupId);
        return TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(everyoneUserGroupId), false);
    }

    private UUID categoryOnItem(UUID itemId, UUID itemTypeId) {
        CategoryRecord category = categoryStore.createCategory("pcf-" + UUID.randomUUID(), "test fixture", "ITEM_TYPE", itemTypeId);
        categoryAssignmentService.addItemCategory(itemId, category.id(), ADMIN, "test reason");
        return category.id();
    }

    private UUID onProduct(UUID productId) {
        return categoryOnItem(productId, fixture.productTypeId());
    }

    private UUID onContributor(UUID contributorId) {
        return categoryOnItem(contributorId, fixture.contributorTypeId());
    }

    private TestRoles.Builder productViewer(UUID productId) {
        return roles.viewer(fixture.productTypeId()).categories(onProduct(productId));
    }

    private TestRoles.Builder productEditor(UUID productId) {
        return roles.editor(fixture.productTypeId()).categories(onProduct(productId));
    }

    // The contributor at the far end of a link is readable, with none of its properties.
    private void contributorReadable(UUID contributorId, NtrlocPrincipal principal) {
        roles.viewer(fixture.contributorTypeId()).categories(onContributor(contributorId)).grantToUser(principal.id());
    }

    // --- Item property read filtering ---

    // The display label is computed from every property the caller may read, not just the ones
    // requested -- but never from one they may not read.
    @Test
    void displayLabel_usesAReadablePropertyThatWasNotRequested() {
        UUID productId = createProduct("Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productViewer(productId).properties(fixture.namePropertyId(), fixture.colorPropertyId()).grantToUser(principal.id());

        var item = itemReadService.project(new ItemProjectionSpec("CoordinatorTestProduct", productId, null, List.of("color"), false, false),
                "http://binary", principal).orElseThrow();

        assertThat(item.properties()).containsOnlyKeys("color");
        assertThat(item.displayLabel()).isEqualTo("Widget");
    }

    @Test
    void displayLabel_neverRevealsAnUnreadableProperty() {
        UUID productId = createProduct("Secret Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productViewer(productId).properties(fixture.colorPropertyId()).grantToUser(principal.id());
        // name -- the property the label pattern reads -- deliberately not covered

        var requestingAll = itemReadService.project(new ItemProjectionSpec("CoordinatorTestProduct", productId, null, true, false),
                "http://binary", principal).orElseThrow();
        var requestingColor = itemReadService.project(new ItemProjectionSpec("CoordinatorTestProduct", productId, null, List.of("color"), false, false),
                "http://binary", principal).orElseThrow();

        assertThat(requestingAll.displayLabel()).isEqualTo(productId.toString());
        assertThat(requestingColor.displayLabel()).isEqualTo(productId.toString());
    }

    @Test
    void propertyWithNoReadGrant_isAbsentFromResponse() {
        UUID productId = createProduct("Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productViewer(productId).properties(fixture.namePropertyId()).grantToUser(principal.id());
        // color deliberately not granted

        var result = itemReadService.project(new ItemProjectionSpec("CoordinatorTestProduct", productId, null, true, false), "http://binary", principal);

        assertThat(result.get().properties()).containsKey("name");
        assertThat(result.get().properties()).doesNotContainKey("color");
    }

    @Test
    void propertyGrantedViaOneOfSeveralCategories_isPresent_unionSemantics() {
        UUID productId = createProduct("Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productViewer(productId).grantToUser(principal.id());
        productViewer(productId).properties(fixture.namePropertyId()).grantToUser(principal.id());
        productViewer(productId).properties(fixture.colorPropertyId()).grantToUser(principal.id());

        var result = itemReadService.project(new ItemProjectionSpec("CoordinatorTestProduct", productId, null, true, false), "http://binary", principal);

        assertThat(result.get().properties()).containsKeys("name", "color");
    }

    @Test
    void propertyAnEditorWrites_isReadable_becauseEditingImpliesReading() {
        UUID productId = createProduct("Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productEditor(productId).properties(fixture.namePropertyId()).grantToUser(principal.id());
        // An editor role reads what it edits (docs/ntrloc-conformance-discussion-notes.md §39).

        var result = itemReadService.project(new ItemProjectionSpec("CoordinatorTestProduct", productId, null, true, false), "http://binary", principal);

        assertThat(result.get().properties()).containsEntry("name", "Widget");
        assertThat(result.get().properties()).doesNotContainKey("color");
    }

    @Test
    void adminSeesAllPropertiesRegardlessOfGrants() {
        UUID productId = createProduct("Widget", "red");

        var result = itemReadService.project(new ItemProjectionSpec("CoordinatorTestProduct", productId, null, true, false), "http://binary", ADMIN);

        assertThat(result.get().properties()).containsKeys("name", "color");
    }

    // --- Item capability flags (edit / delete) ---
    //
    // A collection's items carry permissions (includePermissions); a single-item read says the same in its edit
    // (docs/ntrloc-schema-evolution-plan.md step 5.7), checked at the end of this section.

    // The product as a collection read with permissions lists it.
    private java.util.Optional<org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem> listed(UUID productId, NtrlocPrincipal principal,
                                                                                @org.springframework.lang.Nullable Map<String, LinkProjectionSpec> links) {
        return itemReadService.project(new CollectionProjectionSpec("CoordinatorTestProduct", null, null, null, null, null, null, null, null, 500,
                links, true, false), "http://binary", principal).items().stream().filter(i -> i.itemId().equals(productId)).findFirst();
    }

    @Test
    void aSingleItemRead_saysWhatMayBeEdited_inItsEdit() {
        UUID productId = createProduct("Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productEditor(productId).properties(fixture.namePropertyId()).deletes().grantToUser(principal.id());

        var result = itemReadService.project(new ItemProjectionSpec("CoordinatorTestProduct", productId, null, null, false), "http://binary", principal)
                .orElseThrow();

        assertThat(result.permissions()).isNull();
        assertThat(result.edit().properties()).filteredOn(p -> p.name().equals("name")).singleElement()
                .satisfies(p -> assertThat(p.editable()).isTrue());
        assertThat(result.edit().properties()).filteredOn(p -> !p.name().equals("name")).allSatisfy(p -> assertThat(p.editable()).isFalse());
        assertThat(result.edit().delete()).isTrue();
    }

    @Test
    void editListReflectsPropertyWriteGrants() {
        UUID productId = createProduct("Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productEditor(productId).properties(fixture.namePropertyId()).grantToUser(principal.id());

        var result = listed(productId, principal, null);

        assertThat(result.get().permissions().edit()).isEqualTo(Map.of("scalars", List.of("name")));
        assertThat(result.get().permissions().delete()).isFalse();
    }

    @Test
    void deleteCapabilityReflectsItemDeleteGrant() {
        UUID productId = createProduct("Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productEditor(productId).deletes().grantToUser(principal.id());

        var result = listed(productId, principal, null);

        assertThat(result.get().permissions().delete()).isTrue();
    }

    // Admin gets the real, fully-enumerated tree -- same shape as anyone else, just with every
    // scalar wildcarded and every group child present, rather than a separate flag/shortcut.
    @Test
    void adminPermissions_fullyEnumeratedEditTreeAndDeleteTrue() {
        UUID productId = createProduct("Widget", "red");

        var result = listed(productId, ADMIN, null);

        assertThat(result.get().permissions().edit()).isEqualTo(
                Map.of("scalars", List.of("*"), "groups", Map.of("dimensions", Map.of("scalars", List.of("*")))));
        assertThat(result.get().permissions().delete()).isTrue();
        assertThat(result.get().permissions().createLinks()).containsExactly("products");
    }

    // A write grant on every scalar under a nested property group must surface as that node
    // collapsing to the wildcard, not as the top-level container name (the original bug report
    // this whole edit-tree design responds to) and not leaking into sibling top-level properties.
    @Test
    void editTreeCollapsesFullyGrantedNestedObjectToWildcard() {
        UUID productId = createProduct("Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productEditor(productId).properties(fixture.dimensionsWidthPropertyId(), fixture.dimensionsHeightPropertyId()).grantToUser(principal.id());

        var result = listed(productId, principal, null);

        assertThat(result.get().permissions().edit()).isEqualTo(
                Map.of("groups", Map.of("dimensions", Map.of("scalars", List.of("*")))));
    }

    // Partial coverage of a nested object's own children must name exactly the granted ones,
    // never collapse to the wildcard, and never include the ungranted sibling.
    @Test
    void editTreeNamesPartiallyGrantedNestedObjectScalars() {
        UUID productId = createProduct("Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productEditor(productId).properties(fixture.dimensionsWidthPropertyId()).grantToUser(principal.id());
        // Deliberately not covering dimensions.height.

        var result = listed(productId, principal, null);

        assertThat(result.get().permissions().edit()).isEqualTo(
                Map.of("groups", Map.of("dimensions", Map.of("scalars", List.of("width")))));
    }

    // --- Link property filtering and link capability, distinguished from item-level grants ---

    // link:create is a source-item permission, not something attached to any particular existing
    // link -- so unlike the link:read/delete tests below, this doesn't need an actual link to exist
    // at all, just the source item and a can_create grant on its own category for the perspective.
    @Test
    void createLinksCapability_governedByLinkPerspectiveCreateGrant() {
        UUID productId = createProduct("Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productEditor(productId).link(fixture.productPerspectiveId(), true, false).grantToUser(principal.id());

        var result = listed(productId, principal, null);

        assertThat(result.get().permissions().createLinks()).containsExactly("products");
    }

    @Test
    void createLinksCapability_absentWithoutCreateGrant() {
        UUID productId = createProduct("Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productViewer(productId).link(fixture.productPerspectiveId(), false, false).grantToUser(principal.id()); // reads links, adds none

        var result = listed(productId, principal, null);

        assertThat(result.get().permissions().createLinks()).isNull();
    }

    // --- Nested item property read filtering (through a link) ---
    //
    // filterPropertiesByReadGrant is shared between the top-level item and every linked item at
    // any depth -- these isolate the *linked* item's own property grant,
    // with item:read/link:read/link_property:read on the path to it otherwise fully granted, so
    // the only thing varying is whether "name" (the contributor's own property) is readable.

    @Test
    void nestedItemPropertyWithNoReadGrant_isAbsentFromTheLinkedItemsProjection() {
        UUID productId = createProduct("Widget", "red");
        UUID contributorId = createContributor();
        createLink(productId, contributorId, "author");
        var principal = newUserInEveryoneUserGroup();
        productViewer(productId).link(fixture.productPerspectiveId(), false, false).grantToUser(principal.id());
        contributorReadable(contributorId, principal);
        // Deliberately not covering the contributor's own "name" property.

        var result = itemReadService.project(
                new ItemProjectionSpec("CoordinatorTestProduct", productId, Map.of("products", new LinkProjectionSpec(null)), true, false),
                "http://binary", principal);

        var link = result.get().links().values().stream().flatMap(List::stream).findFirst().orElseThrow();
        assertThat(link.item().properties()).doesNotContainKey("name");
    }

    @Test
    void nestedItemPropertyWithReadGrant_isPresentInTheLinkedItemsProjection() {
        UUID productId = createProduct("Widget", "red");
        UUID contributorId = createContributor();
        createLink(productId, contributorId, "author");
        var principal = newUserInEveryoneUserGroup();
        productViewer(productId).link(fixture.productPerspectiveId(), false, false).grantToUser(principal.id());
        roles.viewer(fixture.contributorTypeId()).categories(onContributor(contributorId)).properties(fixture.contributorNamePropertyId())
                .grantToUser(principal.id());

        var result = itemReadService.project(
                new ItemProjectionSpec("CoordinatorTestProduct", productId, Map.of("products", new LinkProjectionSpec(null)), true, false),
                "http://binary", principal);

        var link = result.get().links().values().stream().flatMap(List::stream).findFirst().orElseThrow();
        assertThat(link.item().properties()).containsEntry("name", "Ada");
    }

    @Test
    void linkPropertyWithNoReadGrant_isAbsentFromResponse() {
        UUID productId = createProduct("Widget", "red");
        UUID contributorId = createContributor();
        createLink(productId, contributorId, "author");
        var principal = newUserInEveryoneUserGroup();
        productViewer(productId).link(fixture.productPerspectiveId(), false, false).grantToUser(principal.id());
        contributorReadable(contributorId, principal);
        // Deliberately not including the link property "role".

        var result = itemReadService.project(
                new ItemProjectionSpec("CoordinatorTestProduct", productId, Map.of("products", new LinkProjectionSpec(null)), true, false),
                "http://binary", principal);

        var link = result.get().links().values().stream().flatMap(List::stream).findFirst().orElseThrow();
        assertThat(link.properties()).doesNotContainKey("role");
    }

    @Test
    void linkPropertyWithReadGrant_isPresent() {
        UUID productId = createProduct("Widget", "red");
        UUID contributorId = createContributor();
        createLink(productId, contributorId, "author");
        var principal = newUserInEveryoneUserGroup();
        productViewer(productId).link(fixture.productPerspectiveId(), false, false, fixture.rolePropertyId()).grantToUser(principal.id());
        contributorReadable(contributorId, principal);

        var result = itemReadService.project(
                new ItemProjectionSpec("CoordinatorTestProduct", productId, Map.of("products", new LinkProjectionSpec(null)), true, false),
                "http://binary", principal);

        var link = result.get().links().values().stream().flatMap(List::stream).findFirst().orElseThrow();
        assertThat(link.properties()).containsEntry("role", "author");
    }

    @Test
    void linkDeleteCapability_governedByLinkPerspectiveDeleteNotItemDelete() {
        UUID productId = createProduct("Widget", "red");
        UUID contributorId = createContributor();
        createLink(productId, contributorId, "author");
        var principal = newUserInEveryoneUserGroup();
        productEditor(productId).deletes().link(fixture.productPerspectiveId(), false, true).grantToUser(principal.id()); // removes links
        contributorReadable(contributorId, principal); // the far item: read only

        var result = listed(productId, principal, Map.of("products", new LinkProjectionSpec(null)));

        var link = result.get().links().values().stream().flatMap(List::stream).findFirst().orElseThrow();
        assertThat(link.permissions().delete()).isTrue();
        // The linked (contributor) item's own delete capability is separate -- no item:delete
        // grant was given on the contributor, so it must stay false even though the link is
        // deletable and the outer product is.
        assertThat(link.item().permissions().delete()).isFalse();
        // createLinks has no meaning on a link's own permissions (a link doesn't originate further
        // links) -- always null there, regardless of what create grants exist elsewhere.
        assertThat(link.permissions().createLinks()).isNull();
    }

    @Test
    void linkPropertyWriteGrant_doesNotLeakIntoLinkedItemsEditList() {
        UUID productId = createProduct("Widget", "red");
        UUID contributorId = createContributor();
        createLink(productId, contributorId, "author");
        var principal = newUserInEveryoneUserGroup();
        productEditor(productId).link(fixture.productPerspectiveId(), false, false, fixture.rolePropertyId()).grantToUser(principal.id());
        contributorReadable(contributorId, principal);

        var result = listed(productId, principal, Map.of("products", new LinkProjectionSpec(null)));

        var link = result.get().links().values().stream().flatMap(List::stream).findFirst().orElseThrow();
        // "role" is the only property the "author" link type has, so a full grant on it
        // collapses to the wildcard, same as it would for any other fully-covered node.
        assertThat(link.permissions().edit()).isEqualTo(Map.of("scalars", List.of("*")));
        assertThat(link.item().permissions().edit()).isNull();
    }

    // --- Filter/sort property-read enforcement (requirePropertyReadableByAnyCategory) ---
    //
    // Distinct from the per-item property:read filtering above -- a collection query has no single
    // item in play yet, so this asks the coarser "could this principal ever read this property via
    // *any* category they hold at all," independent of which item. Where a test gives its user no other
    // role, it makes the type visible (typeVisibleTo) and includes no property, so it isolates this check.

    @Test
    void collectionProjection_sortingOnAPropertyNotReadableByAnyCategory_throwsIllegalArgumentException() {
        var principal = newUserInEveryoneUserGroup();
        // The sort clause is only ever built once at least one row survives the item:read filter
        // (project() short-circuits on facetedCount == 0 before reaching it) -- so there has to be
        // a visible product here, with item:read granted but deliberately no property grant on
        // "color" at all, to actually exercise the sort-field check rather than trivially returning
        // empty before it runs.
        UUID productId = createProduct("Widget", "red");
        productViewer(productId).grantToUser(principal.id());

        assertThatThrownBy(() -> itemReadService.project(
                new CollectionProjectionSpec("CoordinatorTestProduct", "color", "ASC"), "http://binary", principal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("color");
    }

    @Test
    void collectionProjection_filteringOnAPropertyNotReadableByAnyCategory_throwsIllegalArgumentException() {
        var principal = newUserInEveryoneUserGroup();
        roles.typeVisibleTo(fixture.productTypeId(), "USER", principal.id());

        assertThatThrownBy(() -> itemReadService.project(
                new CollectionProjectionSpec("CoordinatorTestProduct", null, null, new PropertyExistencePredicate("color")),
                "http://binary", principal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("color");
    }

    @Test
    void collectionProjection_sortingOnAPropertyGrantedViaAnyCategory_succeeds() {
        var principal = newUserInEveryoneUserGroup();
        UUID productId = createProduct("Widget", "red");
        productViewer(productId).properties(fixture.colorPropertyId()).grantToUser(principal.id());

        var result = itemReadService.project(
                new CollectionProjectionSpec("CoordinatorTestProduct", "color", "ASC"), "http://binary", principal);

        assertThat(result).isNotNull();
    }

    @Test
    void collectionProjection_filteringOnAPropertyValueNotReadableByAnyCategory_throwsIllegalArgumentException() {
        var principal = newUserInEveryoneUserGroup();
        roles.typeVisibleTo(fixture.productTypeId(), "USER", principal.id());

        assertThatThrownBy(() -> itemReadService.project(
                new CollectionProjectionSpec("CoordinatorTestProduct", null, null,
                        new PropertyValuePredicate("color", Operator.EQUALS, "red")),
                "http://binary", principal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("color");
    }

    // --- Explicitly requested properties ---
    //
    // Naming a property is allowed whether or not the caller may read it; each item returns it only
    // if one of that item's categories grants it. An error would reveal what the caller can't see.

    @Test
    void itemProjection_explicitlyRequestedUnreadableProperty_isLeftOut() {
        UUID productId = createProduct("Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productViewer(productId).properties(fixture.namePropertyId()).grantToUser(principal.id());
        // color deliberately not granted, but explicitly requested below.

        var item = itemReadService.project(
                new ItemProjectionSpec("CoordinatorTestProduct", productId, null, List.of("name", "color"), true, false),
                "http://binary", principal).orElseThrow();

        assertThat(item.properties()).containsEntry("name", "Widget").doesNotContainKey("color");
    }

    @Test
    void collectionProjection_explicitlyRequestedProperty_isReturnedOnlyForItemsWhoseCategoriesGrantIt() {
        String suffix = UUID.randomUUID().toString();
        UUID granted = createProduct("Granted-" + suffix, "red");
        UUID notGranted = createProduct("NotGranted-" + suffix, "blue");
        var principal = newUserInEveryoneUserGroup();
        productViewer(granted).properties(fixture.namePropertyId(), fixture.colorPropertyId()).grantToUser(principal.id());
        productViewer(notGranted).properties(fixture.namePropertyId()).grantToUser(principal.id());

        var result = itemReadService.project(
                new CollectionProjectionSpec("CoordinatorTestProduct", null, null, null,
                        new OrPredicate(List.of(
                                new PropertyValuePredicate("name", Operator.EQUALS, "Granted-" + suffix),
                                new PropertyValuePredicate("name", Operator.EQUALS, "NotGranted-" + suffix))),
                        null, null, null, null, null, null, List.of("name", "color"), false, false),
                "http://binary", principal);

        Map<UUID, Map<String, Object>> propertiesByItem = result.items().stream()
                .collect(Collectors.toMap(ProjectedItem::itemId, ProjectedItem::properties));
        assertThat(propertiesByItem.get(granted)).containsEntry("color", "red");
        assertThat(propertiesByItem.get(notGranted)).containsEntry("name", "NotGranted-" + suffix).doesNotContainKey("color");
    }

    @Test
    void itemProjection_explicitlyRequestedOnlyReadableProperties_succeeds() {
        UUID productId = createProduct("Widget", "red");
        var principal = newUserInEveryoneUserGroup();
        productViewer(productId).properties(fixture.namePropertyId()).grantToUser(principal.id());

        var result = itemReadService.project(
                new ItemProjectionSpec("CoordinatorTestProduct", productId, null, List.of("name"), true, false),
                "http://binary", principal);

        assertThat(result.get().properties()).containsEntry("name", "Widget");
    }

    // --- Explicitly requested links ---
    //
    // As for properties: naming a perspective is allowed whether or not the caller may read it; each
    // item returns its links through it only if one of that item's categories grants link read on it. An
    // error would reveal that links exist.

    @Test
    void itemProjection_explicitlyRequestedLinkPerspectiveWithoutLinkReadGrant_returnsNoLinks() {
        UUID productId = createProduct("Widget", "red");
        UUID contributorId = createContributor();
        createLink(productId, contributorId, "author");
        var principal = newUserInEveryoneUserGroup();
        productViewer(productId).grantToUser(principal.id());
        // The target is readable, so only the uncovered link list can hide the link.
        contributorReadable(contributorId, principal);
        // Deliberately no link list in the role, but "products" is explicitly named below.

        var item = itemReadService.project(
                new ItemProjectionSpec("CoordinatorTestProduct", productId, Map.of("products", new LinkProjectionSpec(null)), true, false),
                "http://binary", principal).orElseThrow();

        assertThat(item.links().getOrDefault("products", List.of())).isEmpty();
    }

    @Test
    void collectionProjection_explicitlyRequestedLinks_areReturnedOnlyForItemsWhoseCategoriesGrantLinkRead() {
        String suffix = UUID.randomUUID().toString();
        UUID granted = createProduct("Granted-" + suffix, "red");
        UUID notGranted = createProduct("NotGranted-" + suffix, "blue");
        UUID contributorId = createContributor();
        createLink(granted, contributorId, "author");
        createLink(notGranted, contributorId, "editor");
        var principal = newUserInEveryoneUserGroup();
        productViewer(granted).properties(fixture.namePropertyId()).link(fixture.productPerspectiveId(), false, false).grantToUser(principal.id());
        productViewer(notGranted).properties(fixture.namePropertyId()).grantToUser(principal.id());
        contributorReadable(contributorId, principal);

        var result = itemReadService.project(
                new CollectionProjectionSpec("CoordinatorTestProduct", null, null, null,
                        new OrPredicate(List.of(
                                new PropertyValuePredicate("name", Operator.EQUALS, "Granted-" + suffix),
                                new PropertyValuePredicate("name", Operator.EQUALS, "NotGranted-" + suffix))),
                        null, null, null, null, null, Map.of("products", new LinkProjectionSpec(null)), null, false, false),
                "http://binary", principal);

        Map<UUID, List<ProjectedLink>> linksByItem = result.items().stream()
                .collect(Collectors.toMap(ProjectedItem::itemId, item -> item.links().getOrDefault("products", List.of())));
        assertThat(linksByItem.get(granted)).extracting(link -> link.item().itemId()).containsExactly(contributorId);
        assertThat(linksByItem.get(notGranted)).isEmpty();
    }

    // --- Facet property-read enforcement (resolveRequestedFacets/buildTermsFacetFilterFragment) ---
    //
    // Facets resolve property names through the same path filter/sort already use, so the same
    // "any category" check applies -- a fresh item type with its own facetable BOOLEAN property
    // (facetable without needing a controlled list, see isTermsFacetable's own comment), never
    // touching the shared fixture's own (non-facetable) properties.

    private String createFacetableItemType() {
        String typeName = "PcfFacet-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("active", "d", PropertyType.BOOLEAN, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, true)),
                null, false, null)));
        return typeName;
    }

    private UUID typeId(String typeName) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(typeName)).findFirst().orElseThrow().id();
    }

    @Test
    void collectionProjection_facetFilterOnAPropertyNotReadableByAnyCategory_throwsIllegalArgumentException() {
        String typeName = createFacetableItemType();
        var principal = newUserInEveryoneUserGroup();
        roles.typeVisibleTo(typeId(typeName), "USER", principal.id()); // the type, and no property of it

        assertThatThrownBy(() -> itemReadService.project(
                new CollectionProjectionSpec(typeName, null, null, null, null, null,
                        List.of(new TermsFacetFilter("active", List.of("true"), false)), null, null, null),
                "http://binary", principal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("active");
    }

    @Test
    void collectionProjection_explicitlyRequestedFacetOnAPropertyNotReadableByAnyCategory_throwsIllegalArgumentException() {
        String typeName = createFacetableItemType();
        var principal = newUserInEveryoneUserGroup();
        roles.typeVisibleTo(typeId(typeName), "USER", principal.id());

        assertThatThrownBy(() -> itemReadService.project(
                new CollectionProjectionSpec(typeName, null, null, null, null, List.of("active"), null, null, null, null),
                "http://binary", principal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("active");
    }

    // facets: [] (empty, not null) auto-populates "every facetable property" -- same "give me
    // everything you can" semantics as an unnamed/default properties request, so an unreadable one
    // is silently excluded rather than rejected.
    @Test
    void collectionProjection_autoPopulatedFacetsSilentlyExcludeAnUnreadableProperty() {
        String typeName = createFacetableItemType();
        var principal = newUserInEveryoneUserGroup();
        roles.typeVisibleTo(typeId(typeName), "USER", principal.id());

        var result = itemReadService.project(
                new CollectionProjectionSpec(typeName, null, null, null, null, List.of(), null, null, null, null),
                "http://binary", principal);

        // "active" is the only facetable property on this type, so excluding it (rather than
        // rejecting the request) leaves nothing to auto-populate at all -- facets stays null, same
        // as a request that named no facets in the first place.
        assertThat(result.facets()).isNull();
    }

    @Test
    void collectionProjection_explicitlyRequestedFacetGrantedViaAnyCategory_succeeds() {
        String typeName = createFacetableItemType();
        UUID activePropertyId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(typeName)).findFirst().orElseThrow()
                .properties().stream().filter(p -> p.name().equals("active")).findFirst().orElseThrow().id();
        var principal = newUserInEveryoneUserGroup();
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        UUID typeId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(typeName)).findFirst().orElseThrow().id();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, typeId, Map.of(activePropertyId, true), Map.of(), Set.of())), txn, ADMIN.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        roles.viewer(typeId).categories(categoryOnItem(itemId, typeId)).properties(activePropertyId).grantToUser(principal.id());

        var result = itemReadService.project(
                new CollectionProjectionSpec(typeName, null, null, null, null, List.of("active"), null, null, null, null),
                "http://binary", principal);

        assertThat(result).isNotNull();
    }
}
