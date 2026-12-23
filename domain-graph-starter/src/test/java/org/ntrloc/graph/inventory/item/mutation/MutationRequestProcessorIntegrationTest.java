/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ValidationError;
import org.ntrloc.graph.inventory.item.projection.ItemProjectionEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.inventory.item.RegisterStore;
import org.ntrloc.graph.configuration.schema.list.ControlledListStore;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.ExistingControlledListReference;
import org.ntrloc.graph.configuration.schema.mutation.SetPropertyControlledListMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdateItemDefinitionMutation;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedLink;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authorization.AuthorizationDeniedException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Covers MutationRequestProcessor's remaining uncovered surface directly (bean-level, not via
// MutationController's HTTP layer) -- MutationControllerIntegrationTest already exercises the
// item-create/update/delete and link-create happy/error paths extensively; this class targets
// specifically what jacoco showed as still uncovered: a null items/links request, a null
// principal, the ItemLinkUpdateMutation/ItemLinkDeleteMutation top-level dispatch, an unknown perspective
// name, resolveLinkTypeId's "no common link" branch (not reachable via
// CoordinatorTestDomainInitializer's single-link fixture -- see
// MutationRequestProcessorTestDomainInitializer's own comment for why a second fixture was
// needed), the null-properties and null-property-value ("clear this property") branches, and the
// INTEGER/DATETIME validateScalar branches (CoordinatorTestDomainInitializer only has
// STRING/DATE properties).
class MutationRequestProcessorIntegrationTest extends AbstractIntegrationTest {

    private static final String PRODUCT_TYPE = "CoordinatorTestProduct";
    private static final String CONTRIBUTOR_TYPE = "CoordinatorTestContributor";
    private static final String PRODUCT_PERSPECTIVE = "products";
    private static final String CONTRIBUTOR_PERSPECTIVE = "contributors";

    // Not static/final: needs a real, backed security_user row now that ledger_entry.created_by
    // (Part E) has a NOT NULL FK to security_user.id -- created fresh per test in setUp() via the
    // already-autowired userStore, which a static initializer can't reach.
    private NtrlocPrincipal SOME_PRINCIPAL;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private RegisterStore registerStore;

    @Autowired

    private ItemProjectionEngine projectionEngine;

    @Autowired
    private CoordinatorTestDomainInitializer coordinatorFixture;

    @Autowired
    private MutationRequestProcessorTestDomainInitializer fixture;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private ControlledListStore controlledListStore;

    @Autowired
    private TestRoles roles;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private UserStore userStore;

    @Autowired
    private ManualCategoryAssignmentService categoryAssignmentService;

    @BeforeEach
    void setUpSomePrincipal() {
        var user = userStore.createUser("Test User", "test-user-" + UUID.randomUUID() + "@example.com", true);
        SOME_PRINCIPAL = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
    }

    private UUID createItem(String itemTypeName) {
        MutationResponse response = processor.process(
                new MutationRequest(List.of(new ItemCreateMutation(null, itemTypeName, Map.of())), List.of()),
                SOME_PRINCIPAL);
        return response.items().get(0).itemId();
    }

    // --- Null items/links, null principal ---

    @Test
    void nullItemsAndLinks_isTreatedAsAnEmptyRequest() {
        MutationResponse response = processor.process(new MutationRequest(null, null), SOME_PRINCIPAL);

        assertThat(response.items()).isEmpty();
        assertThat(response.itemLinks()).isEmpty();
    }

    // Was nullPrincipal_isAcceptedAndAttributesNothing_attributionIsBestEffortNotRequired: process()
    // used to tolerate a null principal, treating an unresolvable caller as a displayable ledger
    // state rather than a reason to refuse. SEV-0 lockdown (see
    // docs/ntrloc-principal-enforcement-plan.md, Part C) decided there is no legitimate anonymous
    // mutation -- process() now demands a real principal via @PreAuthorize, enforced by Spring,
    // not a scattered null-check. AuthorizationDeniedException, not NullPointerException, is what
    // proves the guard fired before the method body ever ran.
    @Test
    void nullPrincipal_isRejectedBeforeTheMethodBodyRuns() {
        assertThatThrownBy(() -> processor.process(new MutationRequest(null, null), null))
                .isInstanceOf(AuthorizationDeniedException.class);
    }

    // --- Link update/delete top-level dispatch ---

    @Test
    void linkUpdateMutation_persistsThePropertyChange() {
        UUID productId = createItem(PRODUCT_TYPE);
        UUID contributorId = createItem(CONTRIBUTOR_TYPE);
        MutationResponse createLinkResponse = processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(
                        new ExistingItemReference(productId), PRODUCT_PERSPECTIVE, new ExistingItemReference(contributorId),
                        Map.of("role", "author")))), SOME_PRINCIPAL);
        UUID linkId = createLinkResponse.itemLinks().get(0).linkId();

        processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkUpdateMutation(linkId, Map.of("role", "editor")))), SOME_PRINCIPAL);

        var product = projectionEngine.projectOne(coordinatorFixture.productTypeId(), productId).orElseThrow();
        assertThat(product.links().values().stream().flatMap(List::stream))
                .anyMatch(link -> link.item().itemId().equals(contributorId) && link.properties().get("role").equals("editor"));
    }

    @Test
    void linkUpdateMutation_forAnUnknownLinkId_reportsAValidationError() {
        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkUpdateMutation(UUID.randomUUID(), Map.of()))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].linkId")));
    }

    @Test
    void linkDeleteMutation_removesTheLink() {
        UUID productId = createItem(PRODUCT_TYPE);
        UUID contributorId = createItem(CONTRIBUTOR_TYPE);
        MutationResponse createLinkResponse = processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(
                        new ExistingItemReference(productId), PRODUCT_PERSPECTIVE, new ExistingItemReference(contributorId),
                        Map.of()))), SOME_PRINCIPAL);
        UUID linkId = createLinkResponse.itemLinks().get(0).linkId();

        MutationResponse deleteResponse = processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkDeleteMutation(linkId))), SOME_PRINCIPAL);

        assertThat(deleteResponse.itemLinks()).extracting(r -> r.operation().name()).containsExactly("DELETE");
        var product = projectionEngine.projectOne(coordinatorFixture.productTypeId(), productId).orElseThrow();
        assertThat(product.links().values().stream().flatMap(List::stream)).isEmpty();
    }

    // --- resolveEndpoint: unknown perspective name ---

    @Test
    void linkCreateMutation_withAnUnknownPerspectiveName_reportsAValidationError() {
        UUID productId = createItem(PRODUCT_TYPE);
        UUID contributorId = createItem(CONTRIBUTOR_TYPE);

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(
                        new ExistingItemReference(productId), "noSuchPerspective", new ExistingItemReference(contributorId),
                        Map.of()))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].perspectiveName")));
    }

    @Test
    void linkCreateMutation_withoutAPerspectiveName_reportsAValidationError() {
        UUID productId = createItem(PRODUCT_TYPE);
        UUID contributorId = createItem(CONTRIBUTOR_TYPE);

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(new ExistingItemReference(productId), null, new ExistingItemReference(contributorId), Map.of()))),
                SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].perspectiveName") && err.message().equals("A perspective name is needed")));
    }

    // --- the target: its type must be at the link's far end ---

    @Test
    void linkCreateMutation_toATargetTheLinksFarEndDoesntTake_reportsAValidationError() {
        UUID aId = createItem("MutReqProcA");
        UUID cId = createItem("MutReqProcC");

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(
                        new ExistingItemReference(aId), "toB", new ExistingItemReference(cId),
                        Map.of()))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].target")
                                && err.message().equals("A MutReqProcC can't be at the far end of 'toB'")));
    }

    // --- resolvePropertyIds: null properties map, null property value ---

    @Test
    void itemCreateMutation_withNullProperties_succeedsWithNoPropertiesSet() {
        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, PRODUCT_TYPE, null)), List.of()), SOME_PRINCIPAL);

        UUID itemId = response.items().get(0).itemId();
        var item = projectionEngine.projectOne(coordinatorFixture.productTypeId(), itemId).orElseThrow();
        assertThat(item.properties()).doesNotContainKey("name");
    }

    @Test
    void itemUpdateMutation_withAnExplicitNullPropertyValue_clearsThatProperty() {
        UUID productId = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, PRODUCT_TYPE, Map.of("name", "Widget"))), List.of()), SOME_PRINCIPAL)
                .items().get(0).itemId();

        Map<String, Object> clearName = new HashMap<>();
        clearName.put("name", null);
        processor.process(new MutationRequest(
                List.of(new ItemUpdateMutation(productId, clearName)), List.of()), SOME_PRINCIPAL);

        var item = projectionEngine.projectOne(coordinatorFixture.productTypeId(), productId).orElseThrow();
        assertThat(item.properties()).doesNotContainKey("name");
    }

    // --- Required properties (PropertyUsage.REQUIRED) ---
    //
    // Covers creation-time (missing-at-create), update-time explicit-null, and update-time
    // retroactive (became REQUIRED after the item was created) enforcement, all in
    // MutationRequestProcessor. Each item type is a fresh, UUID-suffixed one defined inline, not a
    // shared fixture -- CoordinatorTestDomainInitializer and MutationRequestProcessorTestDomainInitializer
    // both hardcode every property OPTIONAL and are relied on elsewhere to accept Map.of(); a
    // REQUIRED property on either would break those.

    @Test
    void itemCreateMutation_missingARequiredProperty_reportsAValidationErrorNamingIt() {
        String typeName = "MutReqProcRequired-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false)),
                null, false, null)));

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.title") && err.message().toLowerCase().contains("required")));
    }

    @Test
    void itemCreateMutation_missingMultipleRequiredProperties_reportsAValidationErrorForEachOneButNotForOptionalOnes() {
        String typeName = "MutReqProcRequiredMulti-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false),
                new CreatePropertyDefinitionMutation("author", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false),
                new CreatePropertyDefinitionMutation("subtitle", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> {
                    List<ValidationError> errors = ((MutationValidationException) e).errors();
                    assertThat(errors).anyMatch(err -> err.path().equals("items[0].properties.title"));
                    assertThat(errors).anyMatch(err -> err.path().equals("items[0].properties.author"));
                    assertThat(errors).noneMatch(err -> err.path().equals("items[0].properties.subtitle"));
                });
    }

    @Test
    void itemCreateMutation_providingEveryRequiredProperty_succeeds() {
        String typeName = "MutReqProcRequiredOk-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false)),
                null, false, null)));

        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of("title", "My Title"))), List.of()), SOME_PRINCIPAL);

        assertThat(response.items()).hasSize(1);
    }

    @Test
    void itemUpdateMutation_settingARequiredPropertyToNull_reportsAValidationErrorNamingIt() {
        String typeName = "MutReqProcRequiredClear-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false)),
                null, false, null)));
        UUID itemId = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of("title", "Original Title"))), List.of()), SOME_PRINCIPAL)
                .items().get(0).itemId();

        Map<String, Object> clearTitle = new HashMap<>();
        clearTitle.put("title", null);

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemUpdateMutation(itemId, clearTitle)), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.title") && err.message().toLowerCase().contains("null")));
    }

    // An existing item's writes are judged by its structural revision: ItemRevisionWriteIntegrationTest.

    // --- Required link properties (mirrors the item-side sections above) ---
    //
    // A fresh link type between two fresh, UUID-suffixed item types, defined inline per test -- the
    // shared fixtures' own link (CoordinatorTestDomainInitializer's C/D link) has every property
    // OPTIONAL and is relied on elsewhere to accept Map.of()/arbitrary values, same reasoning as the
    // item-side sections' own fixture note.

    private record FreshLinkFixture(String perspectiveA, String perspectiveB, UUID aItemId, UUID bItemId) {
        ItemLinkCreateMutation create(Map<String, Object> properties) {
            return new ItemLinkCreateMutation(
                    new ExistingItemReference(aItemId), perspectiveA, new ExistingItemReference(bItemId),
                    properties);
        }
    }

    private FreshLinkFixture createFreshLinkType(List<CreatePropertyDefinitionMutation> properties) {
        String aName = "MutReqProcLinkA-" + UUID.randomUUID();
        String bName = "MutReqProcLinkB-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(aName, "d", List.of(), null, false, null)));
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(bName, "d", List.of(), null, false, null)));
        UUID aTypeId = schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(aName)).findFirst().orElseThrow().id();
        UUID bTypeId = schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(bName)).findFirst().orElseThrow().id();

        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(properties, List.of(
                new CreatePerspectiveDefinitionMutation(aTypeId, "toB", "d", 0, null),
                new CreatePerspectiveDefinitionMutation(bTypeId, "toA", "d", 0, null)))));

        return new FreshLinkFixture("toB", "toA", createItem(aName), createItem(bName));
    }

    @Test
    void linkCreateMutation_missingARequiredLinkProperty_reportsAValidationErrorNamingIt() {
        FreshLinkFixture link = createFreshLinkType(List.of(
                new CreatePropertyDefinitionMutation("role", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false)));

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of()))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties.role") && err.message().toLowerCase().contains("required")));
    }

    @Test
    void linkUpdateMutation_settingARequiredLinkPropertyToNull_reportsAValidationErrorNamingIt() {
        FreshLinkFixture link = createFreshLinkType(List.of(
                new CreatePropertyDefinitionMutation("role", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false)));
        UUID linkId = processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of("role", "editor")))), SOME_PRINCIPAL)
                .itemLinks().get(0).linkId();

        Map<String, Object> clearRole = new HashMap<>();
        clearRole.put("role", null);

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkUpdateMutation(linkId, clearRole))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties.role") && err.message().toLowerCase().contains("null")));
    }

    // --- Property cardinality (PropertyCardinality.SINGLE/LIST/SET) ---
    //
    // A value's shape has to match its property's declared cardinality -- a LIST/SET property
    // expects a JSON array, a SINGLE property expects a bare scalar -- regardless of whether the
    // mutation is a create or an update, since both resolve through the same
    // resolvePropertyIds/validatePropertyValue path. Each item/link type here is a fresh,
    // UUID-suffixed one defined inline, not a shared fixture, same reasoning as the
    // required sections above.

    private String createCardinalityTestItemType() {
        String typeName = "MutReqProcCardinality-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("single", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                new CreatePropertyDefinitionMutation("list", "d", PropertyType.STRING, PropertyCardinality.LIST, PropertyUsage.OPTIONAL, false),
                new CreatePropertyDefinitionMutation("set", "d", PropertyType.STRING, PropertyCardinality.SET, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        return typeName;
    }

    private FreshLinkFixture createCardinalityTestLinkType() {
        return createFreshLinkType(List.of(
                new CreatePropertyDefinitionMutation("single", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                new CreatePropertyDefinitionMutation("list", "d", PropertyType.STRING, PropertyCardinality.LIST, PropertyUsage.OPTIONAL, false),
                new CreatePropertyDefinitionMutation("set", "d", PropertyType.STRING, PropertyCardinality.SET, PropertyUsage.OPTIONAL, false)));
    }

    @Test
    void itemCreateMutation_settingAListPropertyWithASingleValue_reportsAValidationError() {
        String typeName = createCardinalityTestItemType();

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of("list", "not-a-list"))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.list")));
    }

    @Test
    void itemCreateMutation_settingASinglePropertyWithMultipleValues_reportsAValidationError() {
        String typeName = createCardinalityTestItemType();

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of("single", List.of("a", "b")))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.single")));
    }

    @Test
    void itemCreateMutation_settingASetPropertyWithASingleValue_reportsAValidationError() {
        String typeName = createCardinalityTestItemType();

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of("set", "not-a-list"))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.set")));
    }

    @Test
    void itemUpdateMutation_settingAListPropertyWithASingleValue_reportsAValidationError() {
        String typeName = createCardinalityTestItemType();
        UUID itemId = createItem(typeName);

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemUpdateMutation(itemId, Map.of("list", "not-a-list"))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.list")));
    }

    @Test
    void itemUpdateMutation_settingASetPropertyWithASingleValue_reportsAValidationError() {
        String typeName = createCardinalityTestItemType();
        UUID itemId = createItem(typeName);

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemUpdateMutation(itemId, Map.of("set", "not-a-list"))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.set")));
    }

    @Test
    void itemUpdateMutation_settingASinglePropertyWithMultipleValues_reportsAValidationError() {
        String typeName = createCardinalityTestItemType();
        UUID itemId = createItem(typeName);

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemUpdateMutation(itemId, Map.of("single", List.of("a", "b")))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.single")));
    }

    @Test
    void linkCreateMutation_settingAListPropertyWithASingleValue_reportsAValidationError() {
        FreshLinkFixture link = createCardinalityTestLinkType();

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of("list", "not-a-list")))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties.list")));
    }

    @Test
    void linkCreateMutation_settingASinglePropertyWithMultipleValues_reportsAValidationError() {
        FreshLinkFixture link = createCardinalityTestLinkType();

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of("single", List.of("a", "b"))))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties.single")));
    }

    @Test
    void linkCreateMutation_settingASetPropertyWithASingleValue_reportsAValidationError() {
        FreshLinkFixture link = createCardinalityTestLinkType();

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of("set", "not-a-list")))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties.set")));
    }

    @Test
    void linkUpdateMutation_settingAListPropertyWithASingleValue_reportsAValidationError() {
        FreshLinkFixture link = createCardinalityTestLinkType();
        UUID linkId = processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of()))), SOME_PRINCIPAL)
                .itemLinks().get(0).linkId();

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkUpdateMutation(linkId, Map.of("list", "not-a-list")))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties.list")));
    }

    @Test
    void linkUpdateMutation_settingASetPropertyWithASingleValue_reportsAValidationError() {
        FreshLinkFixture link = createCardinalityTestLinkType();
        UUID linkId = processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of()))), SOME_PRINCIPAL)
                .itemLinks().get(0).linkId();

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkUpdateMutation(linkId, Map.of("set", "not-a-list")))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties.set")));
    }

    @Test
    void linkUpdateMutation_settingASinglePropertyWithMultipleValues_reportsAValidationError() {
        FreshLinkFixture link = createCardinalityTestLinkType();
        UUID linkId = processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of()))), SOME_PRINCIPAL)
                .itemLinks().get(0).linkId();

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkUpdateMutation(linkId, Map.of("single", List.of("a", "b"))))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties.single")));
    }

    // --- Controlled-list-backed property values ---
    //
    // A property pointing at a controlled list (AdminPropertyDefinitionView.controlledListId()) can
    // only ever be set to one of that list's own values. Not yet enforced anywhere -- the schema
    // records which list a property is backed by, but nothing in MutationRequestProcessor reads it
    // today, so these are written TDD-first against the intended behavior (fail red until that
    // enforcement exists), the same approach the required sections above used. Checked
    // per scalar value, so it applies identically whether the property's cardinality is SINGLE (the
    // value itself) or LIST/SET (each element) -- covering all three the same way the cardinality
    // section above did. Each item/link type here is a fresh, UUID-suffixed one defined inline, not
    // a shared fixture, same reasoning as the sections above.

    private UUID createControlledList(String... allowedValues) {
        var list = controlledListStore.createList("MutReqProcList-" + UUID.randomUUID(), PropertyType.STRING);
        for (int i = 0; i < allowedValues.length; i++) {
            controlledListStore.addValue(list.id(), allowedValues[i], allowedValues[i], i);
        }
        return list.id();
    }

    private String createControlledListBackedItemType(PropertyCardinality cardinality) {
        String typeName = "MutReqProcControlledItem-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("choice", "d", PropertyType.STRING, cardinality, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        UUID propId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(typeName)).findFirst().orElseThrow()
                .properties().stream().filter(p -> p.name().equals("choice")).findFirst().orElseThrow().id();
        schemaService.applyMutations(List.of(new SetPropertyControlledListMutation(propId,
                new ExistingControlledListReference(createControlledList("A", "B")))));
        return typeName;
    }

    // AdminLinkView has no name of its own to filter links by first (unlike an item type), so the
    // property name has to be globally unique to find this exact property back afterward -- same
    // reasoning as linkUpdateMutation_omittingALinkPropertyThatBecameRequiredAfterTheLinkWasCreated's
    // own notesPropertyName.
    private FreshLinkFixture createControlledListBackedLinkType(PropertyCardinality cardinality, String propertyName) {
        FreshLinkFixture link = createFreshLinkType(List.of(
                new CreatePropertyDefinitionMutation(propertyName, "d", PropertyType.STRING, cardinality, PropertyUsage.OPTIONAL, false)));
        UUID propId = schemaService.getAdminSchema().links().stream()
                .flatMap(l -> l.properties().stream())
                .filter(p -> p.name().equals(propertyName))
                .findFirst().orElseThrow().id();
        schemaService.applyMutations(List.of(new SetPropertyControlledListMutation(propId,
                new ExistingControlledListReference(createControlledList("A", "B")))));
        return link;
    }

    @Test
    void itemCreateMutation_settingAnInvalidValueForAControlledListBackedSingleProperty_reportsAValidationError() {
        String typeName = createControlledListBackedItemType(PropertyCardinality.SINGLE);

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of("choice", "Z"))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.choice") && err.message().toLowerCase().contains("controlled list")));
    }

    @Test
    void itemCreateMutation_settingAnInvalidValueForAControlledListBackedListProperty_reportsAValidationError() {
        String typeName = createControlledListBackedItemType(PropertyCardinality.LIST);

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of("choice", List.of("A", "Z")))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.choice[1]") && err.message().toLowerCase().contains("controlled list")));
    }

    @Test
    void itemCreateMutation_settingAnInvalidValueForAControlledListBackedSetProperty_reportsAValidationError() {
        String typeName = createControlledListBackedItemType(PropertyCardinality.SET);

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of("choice", List.of("A", "Z")))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.choice[1]") && err.message().toLowerCase().contains("controlled list")));
    }

    @Test
    void itemUpdateMutation_settingAnInvalidValueForAControlledListBackedSingleProperty_reportsAValidationError() {
        String typeName = createControlledListBackedItemType(PropertyCardinality.SINGLE);
        UUID itemId = createItem(typeName);

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemUpdateMutation(itemId, Map.of("choice", "Z"))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.choice") && err.message().toLowerCase().contains("controlled list")));
    }

    @Test
    void itemUpdateMutation_settingAnInvalidValueForAControlledListBackedListProperty_reportsAValidationError() {
        String typeName = createControlledListBackedItemType(PropertyCardinality.LIST);
        UUID itemId = createItem(typeName);

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemUpdateMutation(itemId, Map.of("choice", List.of("A", "Z")))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.choice[1]") && err.message().toLowerCase().contains("controlled list")));
    }

    @Test
    void itemUpdateMutation_settingAnInvalidValueForAControlledListBackedSetProperty_reportsAValidationError() {
        String typeName = createControlledListBackedItemType(PropertyCardinality.SET);
        UUID itemId = createItem(typeName);

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemUpdateMutation(itemId, Map.of("choice", List.of("A", "Z")))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.choice[1]") && err.message().toLowerCase().contains("controlled list")));
    }

    @Test
    void linkCreateMutation_settingAnInvalidValueForAControlledListBackedSingleProperty_reportsAValidationError() {
        String propertyName = "choice-" + UUID.randomUUID();
        FreshLinkFixture link = createControlledListBackedLinkType(PropertyCardinality.SINGLE, propertyName);

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of(propertyName, "Z")))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties." + propertyName) && err.message().toLowerCase().contains("controlled list")));
    }

    @Test
    void linkCreateMutation_settingAnInvalidValueForAControlledListBackedListProperty_reportsAValidationError() {
        String propertyName = "choice-" + UUID.randomUUID();
        FreshLinkFixture link = createControlledListBackedLinkType(PropertyCardinality.LIST, propertyName);

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of(propertyName, List.of("A", "Z"))))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties." + propertyName + "[1]") && err.message().toLowerCase().contains("controlled list")));
    }

    @Test
    void linkCreateMutation_settingAnInvalidValueForAControlledListBackedSetProperty_reportsAValidationError() {
        String propertyName = "choice-" + UUID.randomUUID();
        FreshLinkFixture link = createControlledListBackedLinkType(PropertyCardinality.SET, propertyName);

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of(propertyName, List.of("A", "Z"))))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties." + propertyName + "[1]") && err.message().toLowerCase().contains("controlled list")));
    }

    @Test
    void linkUpdateMutation_settingAnInvalidValueForAControlledListBackedSingleProperty_reportsAValidationError() {
        String propertyName = "choice-" + UUID.randomUUID();
        FreshLinkFixture link = createControlledListBackedLinkType(PropertyCardinality.SINGLE, propertyName);
        UUID linkId = processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of()))), SOME_PRINCIPAL)
                .itemLinks().get(0).linkId();

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkUpdateMutation(linkId, Map.of(propertyName, "Z")))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties." + propertyName) && err.message().toLowerCase().contains("controlled list")));
    }

    @Test
    void linkUpdateMutation_settingAnInvalidValueForAControlledListBackedListProperty_reportsAValidationError() {
        String propertyName = "choice-" + UUID.randomUUID();
        FreshLinkFixture link = createControlledListBackedLinkType(PropertyCardinality.LIST, propertyName);
        UUID linkId = processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of()))), SOME_PRINCIPAL)
                .itemLinks().get(0).linkId();

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkUpdateMutation(linkId, Map.of(propertyName, List.of("A", "Z"))))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties." + propertyName + "[1]") && err.message().toLowerCase().contains("controlled list")));
    }

    @Test
    void linkUpdateMutation_settingAnInvalidValueForAControlledListBackedSetProperty_reportsAValidationError() {
        String propertyName = "choice-" + UUID.randomUUID();
        FreshLinkFixture link = createControlledListBackedLinkType(PropertyCardinality.SET, propertyName);
        UUID linkId = processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of()))), SOME_PRINCIPAL)
                .itemLinks().get(0).linkId();

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkUpdateMutation(linkId, Map.of(propertyName, List.of("A", "Z"))))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties." + propertyName + "[1]") && err.message().toLowerCase().contains("controlled list")));
    }

    // --- Link perspective cardinality (minCardinality/maxCardinality) ---
    //
    // Not yet enforced anywhere -- CreatePerspectiveDefinitionMutation records min/maxCardinality
    // and NoOpMutationFilter reads maxCardinality for its own, unrelated to-one dedup special case,
    // but nothing in MutationRequestProcessor checks a link's actual count against either bound, so
    // these are written TDD-first against the intended behavior (fail red until that enforcement
    // exists). Each schema here is a fresh pair of UUID-suffixed item types joined by one fresh
    // link, with the cardinality bound under test on side A's own perspective only -- side B's is
    // left unconstrained (0, null) so a test only ever exercises the one bound it names.

    private record CardinalityLinkSchema(String perspectiveA, String perspectiveB, String aTypeName, String bTypeName) {}

    // minA is NOT NULL at the schema level (minimum_cardinality has a CHECK >= 0, no null case) --
    // pass 0, not null, for "no minimum." maxA may genuinely be null for "no maximum."
    private CardinalityLinkSchema createCardinalityLinkSchema(Integer minA, Integer maxA) {
        String aName = "MutReqProcCardLinkA-" + UUID.randomUUID();
        String bName = "MutReqProcCardLinkB-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(aName, "d", List.of(), null, false, null)));
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(bName, "d", List.of(), null, false, null)));
        UUID aTypeId = schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(aName)).findFirst().orElseThrow().id();
        UUID bTypeId = schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(bName)).findFirst().orElseThrow().id();
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(aTypeId, "toB", "d", minA, maxA),
                new CreatePerspectiveDefinitionMutation(bTypeId, "toA", "d", 0, null)))));
        return new CardinalityLinkSchema("toB", "toA", aName, bName);
    }

    @Test
    void mutationRequest_creatingAnItemWithFewerLinksThanItsPerspectivesMinimumCardinality_reportsAValidationError() {
        var schema = createCardinalityLinkSchema(1, null);

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, schema.aTypeName(), Map.of())), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].links.toB") && err.message().toLowerCase().contains("minimum")));
    }

    @Test
    void mutationRequest_creatingAnItemWithMoreLinksThanItsPerspectivesMaximumCardinality_reportsAValidationError() {
        var schema = createCardinalityLinkSchema(0, 1);
        UUID b1 = createItem(schema.bTypeName());
        UUID b2 = createItem(schema.bTypeName());

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation("newA", schema.aTypeName(), Map.of())),
                List.of(
                        new ItemLinkCreateMutation(
                                new NewItemReference("newA"), schema.perspectiveA(), new ExistingItemReference(b1),
                                Map.of()),
                        new ItemLinkCreateMutation(
                                new NewItemReference("newA"), schema.perspectiveA(), new ExistingItemReference(b2),
                                Map.of()))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].links.toB") && err.message().toLowerCase().contains("maximum")));
    }

    @Test
    void linkCreateMutation_addingALinkThatWouldExceedThePerspectivesMaximumCardinality_reportsAValidationError() {
        var schema = createCardinalityLinkSchema(0, 1);
        UUID aItemId = createItem(schema.aTypeName());
        UUID b1 = createItem(schema.bTypeName());
        UUID b2 = createItem(schema.bTypeName());
        processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(
                        new ExistingItemReference(aItemId), schema.perspectiveA(), new ExistingItemReference(b1),
                        Map.of()))), SOME_PRINCIPAL);

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(
                        new ExistingItemReference(aItemId), schema.perspectiveA(), new ExistingItemReference(b2),
                        Map.of()))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0]") && err.message().toLowerCase().contains("maximum")));
    }

    @Test
    void linkDeleteMutation_removingALinkThatWouldDropBelowThePerspectivesMinimumCardinality_reportsAValidationError() {
        var schema = createCardinalityLinkSchema(1, null);
        UUID bItemId = createItem(schema.bTypeName());
        // The new A item's own minCardinality=1 has to be satisfied at creation time -- same
        // atomic-request shape as the create-above-maximum test above -- so there's a real link to
        // remove afterward without the setup itself tripping the very check under test here.
        MutationResponse createResponse = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation("newA", schema.aTypeName(), Map.of())),
                List.of(new ItemLinkCreateMutation(
                        new NewItemReference("newA"), schema.perspectiveA(), new ExistingItemReference(bItemId),
                        Map.of()))), SOME_PRINCIPAL);
        UUID linkId = createResponse.itemLinks().get(0).linkId();

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkDeleteMutation(linkId))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0]") && err.message().toLowerCase().contains("minimum")));
    }

    // --- validateScalar: INTEGER, DECIMAL, DATETIME ---

    @Test
    void longProperty_acceptsAnIntegerValue() {
        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA", Map.of("count", 42))), List.of()), SOME_PRINCIPAL);

        UUID itemId = response.items().get(0).itemId();
        var item = projectionEngine.projectOne(fixture.aTypeId(), itemId).orElseThrow();
        assertThat(item.properties()).containsEntry("count", 42);
    }

    @Test
    void longProperty_rejectsANonNumericValue() {
        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA", Map.of("count", "not-a-number"))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.count")));
    }

    @Test
    void longProperty_acceptsAGenuineLongValue_notJustIntegerAutoboxing() {
        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA", Map.of("count", 9_000_000_000L))), List.of()), SOME_PRINCIPAL);

        assertThat(response.items()).hasSize(1);
    }

    @Test
    void doubleProperty_acceptsADecimalValue() {
        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA", Map.of("price", 19.99))), List.of()), SOME_PRINCIPAL);

        UUID itemId = response.items().get(0).itemId();
        var item = projectionEngine.projectOne(fixture.aTypeId(), itemId).orElseThrow();
        assertThat(item.properties()).containsEntry("price", 19.99);
    }

    @Test
    void doubleProperty_acceptsAWholeNumberValue() {
        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA", Map.of("price", 20))), List.of()), SOME_PRINCIPAL);

        assertThat(response.items()).hasSize(1);
    }

    @Test
    void doubleProperty_rejectsANonNumericValue() {
        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA", Map.of("price", "not-a-number"))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.price")));
    }

    @Test
    void objectProperty_acceptsAMapValue() {
        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA", Map.of("extra", Map.of("nested", "value")))), List.of()),
                SOME_PRINCIPAL);

        UUID itemId = response.items().get(0).itemId();
        var item = projectionEngine.projectOne(fixture.aTypeId(), itemId).orElseThrow();
        assertThat(item.properties()).containsKey("extra");
    }

    @Test
    void objectProperty_rejectsANonMapValue() {
        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA", Map.of("extra", "not-a-map"))), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.extra")));
    }

    @Test
    void objectProperty_nestedValueRoundTripsThroughCreateAndRead() {
        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA",
                        Map.of("extra", Map.of("nested", "hello", "second", "world")))), List.of()),
                SOME_PRINCIPAL);

        UUID itemId = response.items().get(0).itemId();
        var item = projectionEngine.projectOne(fixture.aTypeId(), itemId).orElseThrow();
        assertThat(item.properties().get("extra")).isEqualTo(Map.of("nested", "hello", "second", "world"));
    }

    @Test
    void objectProperty_unknownNestedPropertyName_throws() {
        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA", Map.of("extra", Map.of("bogus", "x")))), List.of()),
                SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.extra.bogus")));
    }

    // "extra" and "extra2" both have a leaf named "nested" -- they must resolve to distinct
    // property ids and never collide in storage, since the JSON nesting itself scopes the lookup,
    // not a global name (see MutationRequestProcessor.resolveObjectPropertyValue's own comment).
    @Test
    void objectProperty_sameLeafNameUnderDifferentContainers_resolvesIndependently() {
        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA", Map.of(
                        "extra", Map.of("nested", "extra-value"),
                        "extra2", Map.of("nested", "extra2-value")))), List.of()),
                SOME_PRINCIPAL);

        UUID itemId = response.items().get(0).itemId();
        var item = projectionEngine.projectOne(fixture.aTypeId(), itemId).orElseThrow();
        assertThat(item.properties().get("extra")).isEqualTo(Map.of("nested", "extra-value"));
        assertThat(item.properties().get("extra2")).isEqualTo(Map.of("nested", "extra2-value"));
    }

    @Test
    void objectProperty_update_partialNestedDiffLeavesSiblingsUntouched() {
        MutationResponse createResponse = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA",
                        Map.of("extra", Map.of("nested", "original", "second", "keep-me")))), List.of()),
                SOME_PRINCIPAL);
        UUID itemId = createResponse.items().get(0).itemId();

        processor.process(new MutationRequest(
                List.of(new ItemUpdateMutation(itemId, Map.of("extra", Map.of("nested", "changed")))), List.of()),
                SOME_PRINCIPAL);

        var item = projectionEngine.projectOne(fixture.aTypeId(), itemId).orElseThrow();
        assertThat(item.properties().get("extra")).isEqualTo(Map.of("nested", "changed", "second", "keep-me"));
    }

    // A group is structure with no value of its own, so there is nothing for null to clear -- it is
    // a validation error, and no bulk-clear primitive exists. Clearing means naming each leaf.
    @Test
    void propertyUserGroup_updateWithNull_isAValidationError() {
        MutationResponse createResponse = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA",
                        Map.of("extra", Map.of("nested", "a", "second", "b")))), List.of()),
                SOME_PRINCIPAL);
        UUID itemId = createResponse.items().get(0).itemId();

        Map<String, Object> clearDiff = new HashMap<>();
        clearDiff.put("extra", null);
        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemUpdateMutation(itemId, clearDiff)), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .hasMessageContaining("Mutation request failed validation");
    }

    @Test
    void propertyUserGroup_updateWithEachLeafSetToNull_clearsThem() {
        MutationResponse createResponse = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA",
                        Map.of("extra", Map.of("nested", "a", "second", "b")))), List.of()),
                SOME_PRINCIPAL);
        UUID itemId = createResponse.items().get(0).itemId();

        Map<String, Object> leaves = new HashMap<>();
        leaves.put("nested", null);
        leaves.put("second", null);
        processor.process(new MutationRequest(
                List.of(new ItemUpdateMutation(itemId, Map.of("extra", leaves))), List.of()),
                SOME_PRINCIPAL);

        var item = projectionEngine.projectOne(fixture.aTypeId(), itemId).orElseThrow();
        assertThat(item.properties()).doesNotContainKey("extra");
    }

    // --- Link OBJECT properties (mirrors the item-side "extra"/"extra2" coverage above, proving
    // the same flat-storage/nested-reconstruction model applies identically to links) ---

    private ProjectedLink createCDLinkAndFindIt(Map<String, Object> properties) {
        UUID cId = createItem("MutReqProcC");
        UUID dId = createItem("MutReqProcD");
        MutationResponse response = processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(
                        new ExistingItemReference(cId), "onlyC", new ExistingItemReference(dId),
                        properties))), SOME_PRINCIPAL);
        UUID linkId = response.itemLinks().get(0).linkId();

        var item = projectionEngine.projectOne(fixture.cTypeId(), cId).orElseThrow();
        return item.links().values().stream().flatMap(List::stream)
                .filter(link -> link.linkId().equals(linkId))
                .findFirst().orElseThrow();
    }

    @Test
    void linkObjectProperty_acceptsAMapValue() {
        var link = createCDLinkAndFindIt(Map.of("linkExtra", Map.of("nested", "value")));

        assertThat(link.properties()).containsKey("linkExtra");
    }

    @Test
    void linkObjectProperty_rejectsANonMapValue() {
        UUID cId = createItem("MutReqProcC");
        UUID dId = createItem("MutReqProcD");

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(
                        new ExistingItemReference(cId), "onlyC", new ExistingItemReference(dId),
                        Map.of("linkExtra", "not-a-map")))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties.linkExtra")));
    }

    @Test
    void linkObjectProperty_nestedValueRoundTripsThroughCreateAndRead() {
        var link = createCDLinkAndFindIt(Map.of("linkExtra", Map.of("nested", "hello", "second", "world")));

        assertThat(link.properties().get("linkExtra")).isEqualTo(Map.of("nested", "hello", "second", "world"));
    }

    @Test
    void linkObjectProperty_unknownNestedPropertyName_throws() {
        UUID cId = createItem("MutReqProcC");
        UUID dId = createItem("MutReqProcD");

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(
                        new ExistingItemReference(cId), "onlyC", new ExistingItemReference(dId),
                        Map.of("linkExtra", Map.of("bogus", "x"))))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("itemLinks[0].properties.linkExtra.bogus")));
    }

    // MutReqProcA's own "extra" object property and link3's "linkExtra" both have a leaf named
    // "nested" -- proves resolveObjectPropertyValue's container-scoped resolution holds across the
    // item/link boundary specifically, not just between two containers on the same item (see the
    // item-only version of this test above).
    @Test
    void linkObjectProperty_sameLeafNameAsAnItemsObjectProperty_resolvesIndependently() {
        MutationResponse itemResponse = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA", Map.of("extra", Map.of("nested", "item-value")))), List.of()),
                SOME_PRINCIPAL);
        UUID itemId = itemResponse.items().get(0).itemId();

        var link = createCDLinkAndFindIt(Map.of("linkExtra", Map.of("nested", "link-value")));

        var item = projectionEngine.projectOne(fixture.aTypeId(), itemId).orElseThrow();
        assertThat(item.properties().get("extra")).isEqualTo(Map.of("nested", "item-value"));
        assertThat(link.properties().get("linkExtra")).isEqualTo(Map.of("nested", "link-value"));
    }

    @Test
    void linkUpdateMutation_withObjectProperty_partialNestedDiffLeavesSiblingsUntouched() {
        UUID cId = createItem("MutReqProcC");
        UUID dId = createItem("MutReqProcD");
        MutationResponse createResponse = processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(
                        new ExistingItemReference(cId), "onlyC", new ExistingItemReference(dId),
                        Map.of("linkExtra", Map.of("nested", "original", "second", "keep-me"))))), SOME_PRINCIPAL);
        UUID linkId = createResponse.itemLinks().get(0).linkId();

        processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkUpdateMutation(linkId, Map.of("linkExtra", Map.of("nested", "changed"))))), SOME_PRINCIPAL);

        var item = projectionEngine.projectOne(fixture.cTypeId(), cId).orElseThrow();
        var link = item.links().values().stream().flatMap(List::stream)
                .filter(l -> l.linkId().equals(linkId)).findFirst().orElseThrow();
        assertThat(link.properties().get("linkExtra")).isEqualTo(Map.of("nested", "changed", "second", "keep-me"));
    }

    @Test
    void linkUpdateMutation_withPropertyGroupSetToNull_isAValidationError() {
        UUID cId = createItem("MutReqProcC");
        UUID dId = createItem("MutReqProcD");
        MutationResponse createResponse = processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(
                        new ExistingItemReference(cId), "onlyC", new ExistingItemReference(dId),
                        Map.of("linkExtra", Map.of("nested", "a", "second", "b"))))), SOME_PRINCIPAL);
        UUID linkId = createResponse.itemLinks().get(0).linkId();

        Map<String, Object> clearDiff = new HashMap<>();
        clearDiff.put("linkExtra", null);
        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(), List.of(new ItemLinkUpdateMutation(linkId, clearDiff))), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class);
    }

    @Test
    void datetimeProperty_acceptsAValidOffsetDateTimeString() {
        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA", Map.of("createdAt", "2026-01-15T10:30:00Z"))), List.of()),
                SOME_PRINCIPAL);

        assertThat(response.items()).hasSize(1);
    }

    @Test
    void datetimeProperty_rejectsAnInvalidString() {
        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, "MutReqProcA", Map.of("createdAt", "not-a-datetime"))), List.of()),
                SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.path().equals("items[0].properties.createdAt")));
    }

    // --- Item type inheritance ---

    @Test
    void itemCreateMutation_forAnAbstractItemType_reportsAValidationError() {
        String typeName = "MutReqProcAbstract-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(), null, true, null)));

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().contains("abstract")));
    }

    @Test
    void itemCreateMutation_forASubtype_canSetAnInheritedPropertyFromItsSupertype() {
        String supertypeName = "MutReqProcSuper-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(supertypeName, "d", List.of(
                new CreatePropertyDefinitionMutation("inheritedProp", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)), null, false, null)));
        UUID supertypeId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(supertypeName)).findFirst().orElseThrow().id();

        String subtypeName = "MutReqProcSub-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(subtypeName, "d", List.of(), supertypeId, false, null)));
        UUID subtypeId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(subtypeName)).findFirst().orElseThrow().id();

        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, subtypeName, Map.of("inheritedProp", "value-from-supertype"))), List.of()),
                SOME_PRINCIPAL);
        UUID itemId = response.items().get(0).itemId();

        // Write-path validation resolved "inheritedProp" against the subtype's merged property set
        // (own + supertype chain, via SchemaViewBuilder) with zero changes needed to
        // resolveItemPropertyIds itself -- this proves that "falls out for free" claim, not just
        // assumes it.
        var item = projectionEngine.projectOne(subtypeId, itemId).orElseThrow();
        assertThat(item.properties()).containsEntry("inheritedProp", "value-from-supertype");

        // Leaf-only storage: the item's actual stored type is the subtype it was created as, not
        // the supertype the property came from. By construction there is exactly one register_item
        // row and exactly one physical table it can live in, so this is sufficient proof no second
        // copy exists anywhere in the ancestor chain.
        assertThat(registerStore.findItemTypeId(itemId)).contains(subtypeId);
    }

    // requireItemTypeNotInUse's actually-in-use branch needs a real, committed register_item row
    // to trigger -- SchemaServiceIntegrationTest (schema-mutations only, no item CRUD) can't
    // produce that, so this lives here instead, alongside the other real-instance-creating tests.
    @Test
    void deleteItemDefinitionMutation_forATypeWithAnExistingInstance_throwsWithItsName() {
        String typeName = "MutReqProcInUse-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(), null, false, null)));
        UUID typeId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(typeName)).findFirst().orElseThrow().id();
        createItem(typeName);

        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(typeId))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("items of this type still exist")
                .hasMessageContaining(typeName);
    }

    // Phase 2: confirms a link perspective declared on a supertype is usable by a subtype
    // instance -- researched and expected to already work with zero production-code changes,
    // since resolveEndpoint looks up perspectives via AdminItemDefinitionView.links(), which
    // SchemaViewBuilder.effectiveLinksAdmin already walks the supertype chain to build (Phase 1).
    // This test is the actual proof, not an assumption.
    @Test
    void linkCreateMutation_perspectiveDeclaredOnASupertype_isUsableByASubtypeInstance() {
        String vehicleName = "MutReqProcVehicle-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(vehicleName, "d", List.of(), null, false, null)));
        UUID vehicleId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(vehicleName)).findFirst().orElseThrow().id();

        String carName = "MutReqProcCar-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(carName, "d", List.of(), vehicleId, false, null)));

        String ownerName = "MutReqProcOwner-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(ownerName, "d", List.of(), null, false, null)));
        UUID ownerTypeId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(ownerName)).findFirst().orElseThrow().id();

        // The perspective is declared against Vehicle, never against Car directly.
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(vehicleId, "ownedBy", "d", 0, 1),
                new CreatePerspectiveDefinitionMutation(ownerTypeId, "owns", "d", 0, null)))));

        UUID carItemId = createItem(carName);
        UUID ownerItemId = createItem(ownerName);

        MutationResponse response = processor.process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(
                        new ExistingItemReference(carItemId), "ownedBy", new ExistingItemReference(ownerItemId),
                        Map.of()))), SOME_PRINCIPAL);

        assertThat(response.itemLinks()).extracting(r -> r.operation().name()).containsExactly("CREATE");
    }

    @Test
    void markingAnItemTypeAbstract_doesNotAffectExistingInstances_onlyBlocksNewOnes() {
        String typeName = "MutReqProcRetro-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(), null, false, null)));
        UUID typeId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(typeName)).findFirst().orElseThrow().id();
        UUID existingItemId = createItem(typeName);

        schemaService.applyMutations(List.of(new UpdateItemDefinitionMutation(typeId, typeName, "d", null, true, null)));

        // Existing instance is untouched -- still readable, not retroactively invalidated.
        assertThat(projectionEngine.projectOne(typeId, existingItemId)).isPresent();

        // New instances are rejected going forward.
        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), SOME_PRINCIPAL))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().contains("abstract")));
    }

    // --- Item-create permission (item-type:create) ---
    //
    // Independent of item-type:read (SchemaServiceIntegrationTest's own schema-view test) -- a user
    // can see a type exists without being allowed to create instances of it, and vice versa. A null
    // principal fails closed, same as one with no grants at all -- see this class's own doc comment.

    @Test
    void itemCreateMutation_byAUserLackingItemTypeCreatePermission_reportsAValidationError() {
        String typeName = "MutReqProcCreatePerm-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(), null, false, null)));
        var user = userStore.createUser("Restricted", "sme-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), principal))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().toLowerCase().contains("not permitted")));
    }

    @Test
    void itemCreateMutation_byAUserGrantedItemTypeCreatePermission_succeeds() {
        String typeName = "MutReqProcCreatePermOk-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(), null, false, null)));
        UUID typeId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(typeName)).findFirst().orElseThrow().id();
        var user = userStore.createUser("Restricted", "sme-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);
        roles.creator(typeId).grantToUser(user.id());

        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), principal);

        assertThat(response.items()).hasSize(1);
    }

    // --- Item property-write permission (property:write, category-mediated) ---
    //
    // Update only -- see checkCanWriteItemProperties' own comment on why create is out of scope
    // (property:write is category-mediated, and a brand-new item has no categories yet to grant against).

    @Test
    void itemUpdateMutation_byAUserLackingPropertyWritePermission_reportsAValidationError() {
        String typeName = "MutReqProcWritePerm-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("notes", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        UUID typeId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(typeName)).findFirst().orElseThrow().id();
        UUID itemId = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), SOME_PRINCIPAL)
                .items().get(0).itemId();

        var user = userStore.createUser("Restricted", "sme-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);
        var category = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", typeId);
        categoryAssignmentService.addItemCategory(itemId, category.id(), SOME_PRINCIPAL, "test");
        roles.viewer(typeId).categories(category.id()).grantToUser(user.id());
        // Deliberately no role that writes "notes".

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemUpdateMutation(itemId, Map.of("notes", "hello"))), List.of()), principal))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().toLowerCase().contains("not permitted")));
    }

    @Test
    void itemUpdateMutation_byAUserGrantedPropertyWritePermission_succeeds() {
        String typeName = "MutReqProcWritePermOk-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("notes", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        UUID typeId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(typeName)).findFirst().orElseThrow().id();
        UUID notesPropertyId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.id().equals(typeId)).findFirst().orElseThrow()
                .properties().stream().filter(p -> p.name().equals("notes")).findFirst().orElseThrow().id();
        UUID itemId = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), SOME_PRINCIPAL)
                .items().get(0).itemId();

        var user = userStore.createUser("Restricted", "sme-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);
        var category = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", typeId);
        categoryAssignmentService.addItemCategory(itemId, category.id(), SOME_PRINCIPAL, "test");
        roles.editor(typeId).categories(category.id()).properties(notesPropertyId).grantToUser(user.id());

        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemUpdateMutation(itemId, Map.of("notes", "hello"))), List.of()), principal);

        assertThat(response.items()).hasSize(1);
    }

    // --- Item-delete permission (item:delete, category-mediated) ---

    @Test
    void itemDeleteMutation_byAUserLackingItemDeletePermission_reportsAValidationError() {
        String typeName = "MutReqProcDeletePerm-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(), null, false, null)));
        UUID typeId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(typeName)).findFirst().orElseThrow().id();
        UUID itemId = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), SOME_PRINCIPAL)
                .items().get(0).itemId();

        var user = userStore.createUser("Restricted", "sme-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);
        var category = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", typeId);
        categoryAssignmentService.addItemCategory(itemId, category.id(), SOME_PRINCIPAL, "test");
        roles.editor(typeId).categories(category.id()).grantToUser(user.id()); // no delete

        assertThatThrownBy(() -> processor.process(new MutationRequest(
                List.of(new ItemDeleteMutation(itemId)), List.of()), principal))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().toLowerCase().contains("not permitted")));
    }

    @Test
    void itemDeleteMutation_byAUserGrantedItemDeletePermission_succeeds() {
        String typeName = "MutReqProcDeletePermOk-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(), null, false, null)));
        UUID typeId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(typeName)).findFirst().orElseThrow().id();
        UUID itemId = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), SOME_PRINCIPAL)
                .items().get(0).itemId();

        var user = userStore.createUser("Restricted", "sme-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);
        var category = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", typeId);
        categoryAssignmentService.addItemCategory(itemId, category.id(), SOME_PRINCIPAL, "test");
        roles.editor(typeId).categories(category.id()).deletes().grantToUser(user.id());

        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemDeleteMutation(itemId)), List.of()), principal);

        assertThat(response.items()).extracting(r -> r.operation().name()).containsExactly("DELETE");
    }

    // --- Link-create permission (docs/ntrloc-roles-plan.md B.4) ---
    //
    // From either side: a role on one end including its link list is enough, as long as the user can read the
    // other end. These tests give the user a role on side A only, with side B unreadable, or roles on both sides.
    // (Either-side cases in full: LinksFromEitherSideIntegrationTest.)

    private UUID perspectiveIdFor(UUID itemId, String perspectiveName) {
        UUID typeId = registerStore.findItemTypeId(itemId).orElseThrow();
        return schemaService.getAdminSchema().items().stream()
                .filter(i -> i.id().equals(typeId)).findFirst().orElseThrow()
                .links().get(perspectiveName).get(0).id();
    }

    @Test
    void linkCreateMutation_toAnItemTheUserCantSee_reportsAValidationError() {
        FreshLinkFixture link = createFreshLinkType(List.of());
        UUID perspectiveAId = perspectiveIdFor(link.aItemId(), link.perspectiveA());

        var user = userStore.createUser("Restricted", "sme-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);
        var category = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", registerStore.findItemTypeId(link.aItemId()).orElseThrow());
        categoryAssignmentService.addItemCategory(link.aItemId(), category.id(), SOME_PRINCIPAL, "test");
        roles.editor(category.scopeId()).categories(category.id()).link(perspectiveAId, true, false).grantToUser(user.id()); // side A only; side B unreadable

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of()))), principal))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().toLowerCase().contains("not permitted")));
    }

    @Test
    void linkCreateMutation_byAUserWithRolesOnBothSides_succeeds() {
        FreshLinkFixture link = createFreshLinkType(List.of());
        UUID perspectiveAId = perspectiveIdFor(link.aItemId(), link.perspectiveA());
        UUID perspectiveBId = perspectiveIdFor(link.bItemId(), link.perspectiveB());

        var user = userStore.createUser("Restricted", "sme-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);
        var categoryA = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", registerStore.findItemTypeId(link.aItemId()).orElseThrow());
        categoryAssignmentService.addItemCategory(link.aItemId(), categoryA.id(), SOME_PRINCIPAL, "test");
        roles.editor(categoryA.scopeId()).categories(categoryA.id()).link(perspectiveAId, true, false).grantToUser(user.id());
        var categoryB = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", registerStore.findItemTypeId(link.bItemId()).orElseThrow());
        categoryAssignmentService.addItemCategory(link.bItemId(), categoryB.id(), SOME_PRINCIPAL, "test");
        roles.editor(categoryB.scopeId()).categories(categoryB.id()).link(perspectiveBId, true, false).grantToUser(user.id());

        MutationResponse response = processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of()))), principal);

        assertThat(response.itemLinks()).hasSize(1);
    }

    // --- Link-delete permission (docs/ntrloc-roles-plan.md B.4): from either side, as link create ---

    @Test
    void linkDeleteMutation_toAnItemTheUserCantSee_reportsAValidationError() {
        FreshLinkFixture link = createFreshLinkType(List.of());
        UUID linkId = processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of()))), SOME_PRINCIPAL)
                .itemLinks().get(0).linkId();
        UUID perspectiveAId = perspectiveIdFor(link.aItemId(), link.perspectiveA());

        var user = userStore.createUser("Restricted", "sme-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);
        var category = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", registerStore.findItemTypeId(link.aItemId()).orElseThrow());
        categoryAssignmentService.addItemCategory(link.aItemId(), category.id(), SOME_PRINCIPAL, "test");
        roles.editor(category.scopeId()).categories(category.id()).link(perspectiveAId, false, true).grantToUser(user.id()); // side A only; side B unreadable

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkDeleteMutation(linkId))), principal))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().toLowerCase().contains("not permitted")));
    }

    @Test
    void linkDeleteMutation_byAUserWithRolesOnBothSides_succeeds() {
        FreshLinkFixture link = createFreshLinkType(List.of());
        UUID linkId = processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of()))), SOME_PRINCIPAL)
                .itemLinks().get(0).linkId();
        UUID perspectiveAId = perspectiveIdFor(link.aItemId(), link.perspectiveA());
        UUID perspectiveBId = perspectiveIdFor(link.bItemId(), link.perspectiveB());

        var user = userStore.createUser("Restricted", "sme-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);
        var categoryA = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", registerStore.findItemTypeId(link.aItemId()).orElseThrow());
        categoryAssignmentService.addItemCategory(link.aItemId(), categoryA.id(), SOME_PRINCIPAL, "test");
        roles.editor(categoryA.scopeId()).categories(categoryA.id()).link(perspectiveAId, false, true).grantToUser(user.id());
        var categoryB = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", registerStore.findItemTypeId(link.bItemId()).orElseThrow());
        categoryAssignmentService.addItemCategory(link.bItemId(), categoryB.id(), SOME_PRINCIPAL, "test");
        roles.editor(categoryB.scopeId()).categories(categoryB.id()).link(perspectiveBId, false, true).grantToUser(user.id());

        MutationResponse response = processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkDeleteMutation(linkId))), principal);

        assertThat(response.itemLinks()).extracting(r -> r.operation().name()).containsExactly("DELETE");
    }

    // --- Link property-write permission (docs/ntrloc-roles-plan.md B.4): from either side, the role including the
    // property as part of the link list ---

    // AdminLinkView has no name of its own to filter links by first, so the property name has to
    // be globally unique to find this exact property back afterward -- same reasoning as
    // linkUpdateMutation_omittingALinkPropertyThatBecameRequiredAfterTheLinkWasCreated's own
    // notesPropertyName.
    private FreshLinkFixture createFreshLinkTypeWithProperty(String propertyName) {
        return createFreshLinkType(List.of(
                new CreatePropertyDefinitionMutation(propertyName, "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)));
    }

    private UUID linkPropertyId(String propertyName) {
        return schemaService.getAdminSchema().links().stream()
                .flatMap(l -> l.properties().stream())
                .filter(p -> p.name().equals(propertyName))
                .findFirst().orElseThrow().id();
    }

    @Test
    void linkUpdateMutation_onALinkToAnItemTheUserCantSee_reportsAValidationError() {
        String propertyName = "note-" + UUID.randomUUID();
        FreshLinkFixture link = createFreshLinkTypeWithProperty(propertyName);
        UUID notePropertyId = linkPropertyId(propertyName);
        UUID linkId = processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of()))), SOME_PRINCIPAL)
                .itemLinks().get(0).linkId();

        var user = userStore.createUser("Restricted", "sme-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);
        var categoryA = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", registerStore.findItemTypeId(link.aItemId()).orElseThrow());
        categoryAssignmentService.addItemCategory(link.aItemId(), categoryA.id(), SOME_PRINCIPAL, "test");
        roles.editor(categoryA.scopeId()).categories(categoryA.id()).link(perspectiveIdFor(link.aItemId(), link.perspectiveA()), false, false, notePropertyId).grantToUser(user.id()); // side A only; side B unreadable

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkUpdateMutation(linkId, Map.of(propertyName, "hello")))), principal))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().toLowerCase().contains("not permitted")));
    }

    @Test
    void linkUpdateMutation_byAUserWithRolesOnBothSides_succeeds() {
        String propertyName = "note-" + UUID.randomUUID();
        FreshLinkFixture link = createFreshLinkTypeWithProperty(propertyName);
        UUID notePropertyId = linkPropertyId(propertyName);
        UUID linkId = processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of()))), SOME_PRINCIPAL)
                .itemLinks().get(0).linkId();

        var user = userStore.createUser("Restricted", "sme-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);
        var categoryA = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", registerStore.findItemTypeId(link.aItemId()).orElseThrow());
        categoryAssignmentService.addItemCategory(link.aItemId(), categoryA.id(), SOME_PRINCIPAL, "test");
        roles.editor(categoryA.scopeId()).categories(categoryA.id()).link(perspectiveIdFor(link.aItemId(), link.perspectiveA()), false, false, notePropertyId).grantToUser(user.id());
        var categoryB = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", registerStore.findItemTypeId(link.bItemId()).orElseThrow());
        categoryAssignmentService.addItemCategory(link.bItemId(), categoryB.id(), SOME_PRINCIPAL, "test");
        roles.editor(categoryB.scopeId()).categories(categoryB.id()).link(perspectiveIdFor(link.bItemId(), link.perspectiveB()), false, false, notePropertyId).grantToUser(user.id());

        MutationResponse response = processor.process(new MutationRequest(List.of(),
                List.of(new ItemLinkUpdateMutation(linkId, Map.of(propertyName, "hello")))), principal);

        assertThat(response.itemLinks()).extracting(r -> r.operation().name()).containsExactly("UPDATE");
    }

    // Isolates the link-property check from the link-add check above -- adding is allowed on both sides here,
    // so the only thing that can still fail is the uncovered link property.
    @Test
    void linkCreateMutation_withLinkCreateGrantedButLinkPropertyWriteNotGranted_reportsAValidationError() {
        String propertyName = "note-" + UUID.randomUUID();
        FreshLinkFixture link = createFreshLinkTypeWithProperty(propertyName);
        UUID perspectiveAId = perspectiveIdFor(link.aItemId(), link.perspectiveA());
        UUID perspectiveBId = perspectiveIdFor(link.bItemId(), link.perspectiveB());

        var user = userStore.createUser("Restricted", "sme-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);
        var categoryA = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", registerStore.findItemTypeId(link.aItemId()).orElseThrow());
        categoryAssignmentService.addItemCategory(link.aItemId(), categoryA.id(), SOME_PRINCIPAL, "test");
        roles.editor(categoryA.scopeId()).categories(categoryA.id()).link(perspectiveAId, true, false).grantToUser(user.id());
        var categoryB = categoryStore.createCategory("sme-" + UUID.randomUUID(), "test", "ITEM_TYPE", registerStore.findItemTypeId(link.bItemId()).orElseThrow());
        categoryAssignmentService.addItemCategory(link.bItemId(), categoryB.id(), SOME_PRINCIPAL, "test");
        roles.editor(categoryB.scopeId()).categories(categoryB.id()).link(perspectiveBId, true, false).grantToUser(user.id());
        // Deliberately no link_property:write grant for this property on either side.

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(),
                List.of(link.create(Map.of(propertyName, "hello")))), principal))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().toLowerCase().contains("not permitted") && err.message().toLowerCase().contains("link property")));
    }
}
