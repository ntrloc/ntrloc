/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view;

import org.ntrloc.graph.configuration.access.role.RolePropertyLeaves;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.role.Role.RoleBinaryLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleProperty;
import org.ntrloc.graph.configuration.schema.list.AllowedControlledListValue;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateControlledListMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyGroupDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.ExistingControlledListReference;
import org.ntrloc.graph.configuration.schema.mutation.NewControlledListReference;
import org.ntrloc.graph.configuration.schema.mutation.SetPropertyControlledListMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.user.CreateBinaryLinkView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionBinaryLinkView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionBinaryTypeView;
import org.ntrloc.graph.configuration.schema.view.user.CreateItemTypeView;
import org.ntrloc.graph.configuration.schema.view.user.CreateLinkView;
import org.ntrloc.graph.configuration.schema.view.user.CreatePropertyView;
import org.ntrloc.graph.configuration.schema.view.user.CreateSchemaView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionItemTypeView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionLinkView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionPropertyView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionSchemaView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * GET /api/schema/projection and /api/schema/create as different users: each sees only the types, properties and links
 * their roles reach, by name and without ids. Real users, tokens and roles.
 *
 * The fixture: Products (name, required; medium, from a list; secret; a "dims" group with width) with Covers (title,
 * note, format from the same list), linked Cover "product" (exactly one) to Product "covers" with link properties
 * active (required), remark and internal; and Hiddens, linked from Products as "hidden", seen only by admins.
 */
class UserSchemaIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private TestRoles roles;

    @Autowired
    private UserStore userStore;

    @Autowired
    private MutationRequestProcessor processor;

    private String product;
    private String cover;
    private String hidden;

    @BeforeEach
    void productsCoversAndHiddens() {
        webTestClient = webTestClient.mutate().codecs(c -> c.defaultCodecs().maxInMemorySize(4 * 1024 * 1024)).build();
        String suffix = UUID.randomUUID().toString().replace("-", "");
        product = "UsProduct" + suffix;
        cover = "UsCover" + suffix;
        hidden = "UsHidden" + suffix;
        schemaService.applyMutations(List.of(
                new CreateItemDefinitionMutation(product, "d", List.of(property("name", PropertyUsage.REQUIRED), optional("medium"),
                        optional("secret")), null, false, null, List.of(),
                        List.of(new CreatePropertyGroupDefinitionMutation("dims", "d", List.of(optional("width")), List.of())), null),
                new CreateItemDefinitionMutation(cover, "d", List.of(optional("title"), optional("note"),
                        new CreatePropertyDefinitionMutation("format", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, true)),
                        null, false, null),
                new CreateItemDefinitionMutation(hidden, "d", List.of(optional("label")), null, false, null)));
        schemaService.applyMutations(List.of(
                new CreateControlledListMutation("media", "UsMedia " + suffix, PropertyType.STRING, List.of(
                        new CreateControlledListMutation.Entry("PRINT", "Print"),
                        new CreateControlledListMutation.Entry("DIGITAL", "Digital"),
                        new CreateControlledListMutation.Entry("AUDIO", "Audio"))),
                new SetPropertyControlledListMutation(propertyOf(product, "medium"), new NewControlledListReference("media")),
                new CreateLinkDefinitionMutation(List.of(property("active", PropertyUsage.REQUIRED), optional("remark"), optional("internal")),
                        List.of(new CreatePerspectiveDefinitionMutation(type(cover).id(), "product", "d", 1, 1),
                                new CreatePerspectiveDefinitionMutation(type(product).id(), "covers", "d", 0, null))),
                new CreateLinkDefinitionMutation(List.of(), List.of(
                        new CreatePerspectiveDefinitionMutation(type(product).id(), "hidden", "d", 0, null),
                        new CreatePerspectiveDefinitionMutation(type(hidden).id(), "products", "d", 0, null)))));
        // Covers' format uses the same list as Products' medium.
        UUID mediaList = schemaService.getAdminSchema().controlledLists().stream()
                .filter(l -> l.name().equals("UsMedia " + suffix)).findFirst().orElseThrow().id();
        schemaService.applyMutations(List.of(new SetPropertyControlledListMutation(propertyOf(cover, "format"),
                new ExistingControlledListReference(mediaList))));
    }

    private static CreatePropertyDefinitionMutation optional(String name) {
        return property(name, PropertyUsage.OPTIONAL);
    }

    private static CreatePropertyDefinitionMutation property(String name, PropertyUsage usage) {
        return new CreatePropertyDefinitionMutation(name, "d", PropertyType.STRING, PropertyCardinality.SINGLE, usage, false);
    }

    private AdminItemDefinitionView type(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }

    private UUID propertyOf(String typeName, String name) {
        return RolePropertyLeaves.allLeaves(type(typeName).properties(), type(typeName).groups()).values().stream()
                .filter(p -> p.name().equals(name)).map(AdminPropertyDefinitionView::id).findFirst().orElseThrow();
    }

    private UUID groupOf(String typeName, String name) {
        return type(typeName).groups().stream().filter(g -> g.name().equals(name)).findFirst().orElseThrow().id();
    }

    private UUID binaryLinkProperty(String typeName, String perspective, String name) {
        UUID linkId = type(typeName).binaryLinks().get(perspective).linkId();
        return schemaService.getAdminSchema().binaryLinks().stream().filter(l -> l.id().equals(linkId)).findFirst().orElseThrow()
                .properties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }

    private UUID perspective(String typeName, String name) {
        return type(typeName).links().get(name).getFirst().id();
    }

    private UUID linkProperty(String typeName, String perspective, String name) {
        UUID linkId = type(typeName).links().get(perspective).getFirst().linkId();
        return schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(linkId))
                .flatMap(l -> l.properties().stream()).filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }

    private String newUser() {
        return userStore.createUser("User", "us-" + UUID.randomUUID() + "@example.com", false).email();
    }

    private UUID idOf(String email) {
        return userStore.findUserByEmail(email).orElseThrow().id();
    }

    private String rawSchemaOf(String email, String which) {
        return webTestClient.get().uri("/api/schema/" + which).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email))
                .exchange().expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody();
    }

    private ProjectionSchemaView projectionOf(String email) {
        return webTestClient.get().uri("/api/schema/projection").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email))
                .exchange().expectStatus().isOk()
                .expectBody(ProjectionSchemaView.class).returnResult().getResponseBody();
    }

    private CreateSchemaView createOf(String email) {
        return webTestClient.get().uri("/api/schema/create").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email))
                .exchange().expectStatus().isOk()
                .expectBody(CreateSchemaView.class).returnResult().getResponseBody();
    }

    private static ProjectionItemTypeView typeIn(ProjectionSchemaView schema, String name) {
        return schema.items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
    }

    private static CreateItemTypeView typeIn(CreateSchemaView schema, String name) {
        return schema.items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
    }

    private static List<String> namesOf(List<ProjectionPropertyView> properties) {
        return properties.stream().map(ProjectionPropertyView::name).toList();
    }

    private static List<String> createNamesOf(List<CreatePropertyView> properties) {
        return properties.stream().map(CreatePropertyView::name).toList();
    }

    private static ProjectionPropertyView named(List<ProjectionPropertyView> properties, String name) {
        return properties.stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow();
    }

    private static CreatePropertyView createNamed(List<CreatePropertyView> properties, String name) {
        return properties.stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow();
    }

    /** Sees Products' name, medium and dims, and their covers with remark; Covers' title. */
    private String reader() {
        String email = newUser();
        roles.viewer(type(product).id()).categories(roles.category(type(product).id()))
                .properties(propertyOf(product, "name"), propertyOf(product, "medium")).propertyGroup(groupOf(product, "dims"))
                .link(RoleLink.of(perspective(product, "covers"), Set.of(),
                        List.of(RoleProperty.property(linkProperty(product, "covers", "remark")))))
                .grantToUser(idOf(email));
        roles.viewer(type(cover).id()).categories(roles.category(type(cover).id())).properties(propertyOf(cover, "title"))
                .grantToUser(idOf(email));
        return email;
    }

    @Test
    void aUser_seesOnlyTheTypesPropertiesAndLinksTheirRolesReach() {
        ProjectionSchemaView schema = projectionOf(reader());

        assertThat(schema.items()).extracting(ProjectionItemTypeView::name).contains(product, cover).doesNotContain(hidden);
        ProjectionItemTypeView products = typeIn(schema, product);
        assertThat(namesOf(products.properties())).containsExactlyInAnyOrder("medium", "name");
        assertThat(products.groups()).singleElement().satisfies(g -> assertThat(namesOf(g.properties())).containsExactly("width"));
        assertThat(named(products.properties(), "medium").values()).extracting(AllowedControlledListValue::label)
                .containsExactly("Print", "Digital", "Audio");

        // The link to Hiddens goes: they can't see what's at its far end.
        assertThat(products.links()).containsOnlyKeys("covers");
        ProjectionLinkView covers = products.links().get("covers");
        assertThat(covers.targets()).containsExactly(cover);
        assertThat(covers.reverse()).isEqualTo("product");
        assertThat(namesOf(covers.properties())).containsExactly("remark");
    }

    @Test
    void aUser_isToldWhichPropertiesMayBeCounted_onlyThoseDeclaredFacetable() {
        ProjectionSchemaView schema = projectionOf("root@example.com");

        // Covers' format is declared facetable and has its list; Products' medium has a list but isn't declared.
        assertThat(named(typeIn(schema, cover).properties(), "format").facetable()).isTrue();
        assertThat(named(typeIn(schema, cover).properties(), "title").facetable()).isFalse();
        assertThat(named(typeIn(schema, product).properties(), "medium").facetable()).isFalse();
    }

    @Test
    void aReader_mayCreateNothing() {
        assertThat(createOf(reader()).items()).extracting(CreateItemTypeView::name).doesNotContain(product, cover, hidden);
    }

    @Test
    void neitherSchema_namesIds() {
        String reader = reader();
        for (String which : List.of("projection", "create")) {
            assertThat(rawSchemaOf(reader, which)).doesNotContain("\"id\"")
                    .doesNotContainPattern("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
        }
    }

    @Test
    void aCreator_isToldWhatTheyMaySetWhenCreating() {
        String author = newUser();
        roles.creator(type(cover).id())
                .properties(propertyOf(cover, "title"))
                .allowedValues(propertyOf(cover, "format"), "PRINT", "DIGITAL")
                .prefill(propertyOf(cover, "note"), "\"First edition\"")
                .link(RoleLink.of(perspective(cover, "product"), Set.of(),
                        List.of(RoleProperty.property(linkProperty(cover, "product", "remark")))))
                .grantToUser(idOf(author));
        roles.viewer(type(product).id()).categories(roles.category(type(product).id())).properties(propertyOf(product, "name"))
                .grantToUser(idOf(author));

        CreateSchemaView schema = createOf(author);

        CreateItemTypeView covers = typeIn(schema, cover);
        assertThat(createNamesOf(covers.properties())).containsExactlyInAnyOrder("title", "note", "format");
        assertThat(createNamed(covers.properties(), "note").prefill()).isEqualTo("First edition");
        assertThat(createNamed(covers.properties(), "format").values()).extracting(AllowedControlledListValue::value).containsExactly("PRINT", "DIGITAL");

        // The required link, with its required property and the one the role includes.
        CreateLinkView toProduct = covers.links().get("product");
        assertThat(toProduct.min()).isEqualTo(1);
        assertThat(toProduct.max()).isEqualTo(1);
        assertThat(createNamesOf(toProduct.properties())).containsExactlyInAnyOrder("active", "remark");
        assertThat(createNamed(toProduct.properties(), "active").required()).isTrue();

        assertThat(schema.items()).extracting(CreateItemTypeView::name).doesNotContain(product);
    }

    @Test
    void aCreator_isToldWhichBinaryLinksTheyMayFill_theRequiredOnesAndThoseTheirRolesInclude() {
        schemaService.applyMutations(List.of(
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(type(cover).id(), null, "front", "d", 1, 1, null),
                        List.of(property("caption", PropertyUsage.REQUIRED), optional("credit")), List.of()),
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(type(cover).id(), null, "back", "d", 0, 2, null),
                        List.of(optional("credit")), List.of()),
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(type(cover).id(), null, "proofs", "d", 0, null, null),
                        List.of(), List.of())));
        String author = newUser();
        roles.creator(type(cover).id())
                .binaryLink(RoleBinaryLink.of(type(cover).binaryLinks().get("back").id(),
                        List.of(RoleProperty.property(binaryLinkProperty(cover, "back", "credit")))))
                .grantToUser(idOf(author));

        CreateItemTypeView covers = typeIn(createOf(author), cover);

        assertThat(covers.binaryLinks()).containsOnlyKeys("front", "back");
        // The required one, with only its required property.
        CreateBinaryLinkView front = covers.binaryLinks().get("front");
        assertThat(front.min()).isEqualTo(1);
        assertThat(front.max()).isEqualTo(1);
        assertThat(createNamesOf(front.properties())).containsExactly("caption");
        assertThat(createNamesOf(covers.binaryLinks().get("back").properties())).containsExactly("credit");
        assertThat(covers.binaryLinks().get("back").max()).isEqualTo(2);

        assertThat(typeIn(createOf("root@example.com"), cover).binaryLinks()).containsOnlyKeys("front", "back", "proofs");
    }

    @Test
    void aUser_isToldWhichBinaryLinksTheyMayRead_whatEachTakes_howMany_andWhatTheyMayReadOfIt() {
        schemaService.applyMutations(List.of(
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(type(cover).id(), null, "front", "d", 1, 1, "image"),
                        List.of(optional("caption"), optional("credit")), List.of()),
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(type(cover).id(), null, "back", "d", 0, 2, null),
                        List.of(optional("credit")), List.of())));
        String viewer = newUser();
        roles.viewer(type(cover).id()).categories(roles.category(type(cover).id())).properties(propertyOf(cover, "title"))
                .binaryLink(RoleBinaryLink.of(type(cover).binaryLinks().get("front").id(),
                        List.of(RoleProperty.property(binaryLinkProperty(cover, "front", "caption")))))
                .grantToUser(idOf(viewer));

        ProjectionItemTypeView covers = typeIn(projectionOf(viewer), cover);

        assertThat(covers.binaryLinks()).containsOnlyKeys("front");
        ProjectionBinaryLinkView front = covers.binaryLinks().get("front");
        assertThat(front.accepts()).isEqualTo("image");
        assertThat(front.min()).isEqualTo(1);
        assertThat(front.max()).isEqualTo(1);
        assertThat(namesOf(front.properties())).containsExactly("caption");

        Map<String, ProjectionBinaryLinkView> all = typeIn(projectionOf("root@example.com"), cover).binaryLinks();
        assertThat(all).containsOnlyKeys("front", "back");
        assertThat(namesOf(all.get("front").properties())).containsExactlyInAnyOrder("caption", "credit");
        assertThat(all.get("back").accepts()).isNull();
        assertThat(all.get("back").max()).isEqualTo(2);
    }

    @Test
    void aUser_isToldTheBinaryTypes_asItemTypesAre_withTheirLinksToOtherBinaries() {
        ProjectionBinaryTypeView raster = projectionOf(reader()).binaryTypes().stream().filter(t -> t.name().equals("raster")).findFirst()
                .orElseThrow();

        assertThat(raster.links()).containsKeys("crops", "cropOf", "imageConversions");
        ProjectionLinkView crops = raster.links().get("crops");
        assertThat(crops.reverse()).isEqualTo("cropOf");
        assertThat(crops.targets()).isNotEmpty();
    }

    @Test
    void aBinaryTypesLinks_includeThoseItInheritsAndHasFromItsTraits_withWhatsAtTheOtherEnd() {
        ProjectionBinaryTypeView video = projectionOf(reader()).binaryTypes().stream().filter(t -> t.name().equals("video")).findFirst()
                .orElseThrow();

        assertThat(video.links().get("keyframes").targets()).containsExactly("raster");
        assertThat(video.links()).as("from the transcribable trait").containsKey("transcripts");
    }

    @Test
    void creatorRolesThatPrefillDifferently_leaveTheValueBlank() {
        String author = newUser();
        roles.creator(type(cover).id()).prefill(propertyOf(cover, "note"), "\"First edition\"").grantToUser(idOf(author));
        roles.creator(type(cover).id()).prefill(propertyOf(cover, "note"), "\"Reprint\"").grantToUser(idOf(author));

        assertThat(createNamed(typeIn(createOf(author), cover).properties(), "note").prefill()).isNull();
    }

    @Test
    void creatorRolesThatPrefillAlike_keepTheValue() {
        String author = newUser();
        roles.creator(type(cover).id()).prefill(propertyOf(cover, "note"), "\"First edition\"").grantToUser(idOf(author));
        roles.creator(type(cover).id()).prefill(propertyOf(cover, "note"), "\"First edition\"").grantToUser(idOf(author));

        assertThat(createNamed(typeIn(createOf(author), cover).properties(), "note").prefill()).isEqualTo("First edition");
    }

    @Test
    void anAdmin_seesAndMaySetEverything() {
        ProjectionItemTypeView products = typeIn(projectionOf("root@example.com"), product);
        assertThat(namesOf(products.properties())).containsExactlyInAnyOrder("medium", "name", "secret");
        assertThat(products.links()).containsKeys("covers", "hidden");

        CreateItemTypeView creatable = typeIn(createOf("root@example.com"), product);
        assertThat(createNamesOf(creatable.properties())).containsExactlyInAnyOrder("medium", "name", "secret");
        assertThat(createNamed(creatable.properties(), "name").required()).isTrue();
        assertThat(createNamed(creatable.properties(), "medium").values()).extracting(AllowedControlledListValue::value)
                .containsExactly("PRINT", "DIGITAL", "AUDIO");
        assertThat(typeIn(createOf("root@example.com"), hidden).name()).isEqualTo(hidden);
    }

    // A property some item still holds as a set is read as a set, until no item does; creating, it's
    // single, as the latest has it.
    @Test
    void aPropertySomeItemStillHoldsAsASet_isReadAsASet_untilNoneDoes() {
        UUID secret = propertyOf(product, "secret");
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(secret, "secret", "d", PropertyCardinality.SET,
                PropertyUsage.OPTIONAL, false)));
        UUID item = create(Map.of("name", "Widget", "secret", List.of("a", "b")));
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(secret, "secret", "d", PropertyCardinality.SINGLE,
                PropertyUsage.OPTIONAL, false)));

        assertThat(named(typeIn(projectionOf("root@example.com"), product).properties(), "secret").cardinality())
                .isEqualTo(PropertyCardinality.SET);
        assertThat(createNamed(typeIn(createOf("root@example.com"), product).properties(), "secret").cardinality())
                .isEqualTo(PropertyCardinality.SINGLE);

        update(item, Map.of("secret", "a"));

        assertThat(named(typeIn(projectionOf("root@example.com"), product).properties(), "secret").cardinality())
                .isEqualTo(PropertyCardinality.SINGLE);
    }

    // A deprecated property may appear while some item holds it; once none does, it's gone.
    @Test
    void aDeprecatedProperty_isReadWhileSomeItemHoldsIt() {
        UUID secret = propertyOf(product, "secret");
        UUID item = create(Map.of("name", "Widget", "secret", "x"));
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(secret, "secret", "d", PropertyCardinality.SINGLE,
                PropertyUsage.DEPRECATED, false)));

        assertThat(named(typeIn(projectionOf("root@example.com"), product).properties(), "secret").deprecated()).isTrue();
        assertThat(createNamesOf(typeIn(createOf("root@example.com"), product).properties())).doesNotContain("secret");

        processor.process(new MutationRequest(List.of(new ItemDeleteMutation(item)), List.of()), root());

        ProjectionItemTypeView products = typeIn(projectionOf("root@example.com"), product);
        assertThat(namesOf(products.properties())).doesNotContain("secret");
        assertThat(products.sortableFields()).extracting(SortableFieldView::name).doesNotContain("secret");
    }

    private UUID create(Map<String, Object> values) {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, product, values)), List.of()), root())
                .items().getFirst().itemId();
    }

    private void update(UUID item, Map<String, Object> values) {
        processor.process(new MutationRequest(List.of(new ItemUpdateMutation(item, values)), List.of()), root());
    }

    private org.ntrloc.graph.security.identity.principal.NtrlocPrincipal root() {
        var root = userStore.findUserByEmail("root@example.com").orElseThrow();
        return TestPrincipals.of(root.id(), root.displayName(), root.email(), Set.of(), true);
    }
}
