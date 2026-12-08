package org.ntrloc.graph.db;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.db.coordinator.LedgerRegisterCoordinator;
import org.ntrloc.graph.db.partition.authorization.ManualCategoryAssignmentService;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryStore;
import org.ntrloc.graph.db.partition.ledger.ItemCreateEntry;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.ntrloc.graph.principal.TestPrincipals;
import org.ntrloc.graph.projection.ItemProjectionSpec;
import org.ntrloc.graph.db.partition.schema.StructuralDefinitions.Kind;
import org.ntrloc.graph.db.partition.schema.definition.mutation.AddPropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.PropertyContainerKind;
import org.ntrloc.graph.projection.ItemEdit;
import org.ntrloc.graph.projection.ProjectedConformance;
import org.ntrloc.graph.db.partition.authorization.DefaultUserGroupInitializer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

// Behind, in reads (docs/ntrloc-schema-evolution-plan.md step 2.5, decision 11): a single-item projection says where
// the item stands against its type's revisions, and what keeps it from the latest, naming only properties the reader
// may read; a collection projection says nothing of revisions. Admins see each revision's item count.
class ItemConformanceReadIntegrationTest extends AbstractIntegrationTest {

    private static final String ROOT = "root@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private EntityReadService entityReadService;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private ManualCategoryAssignmentService categoryAssignment;

    @Autowired
    private TestRoles roles;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private DefaultUserGroupInitializer defaultUserGroups;

    private String typeName;
    private UUID type;
    private UUID title;
    private UUID secret;

    @BeforeEach
    void aBookType() {
        typeName = "Book" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(
                new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                new CreatePropertyDefinitionMutation("secret", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        var created = schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(typeName)).findFirst().orElseThrow();
        type = created.id();
        title = created.properties().stream().filter(p -> p.name().equals("title")).findFirst().orElseThrow().id();
        secret = created.properties().stream().filter(p -> p.name().equals("secret")).findFirst().orElseThrow().id();
    }

    @Test
    @SuppressWarnings("unchecked")
    void aSingleItem_saysWhereItStands_andACollectionDoesnt() {
        UUID item = create();

        Map<String, Object> single = post("/api/projection/item", Map.of("itemTypeName", typeName, "itemId", item));
        assertThat(single.get("conformance")).isEqualTo(Map.of("revision", 1, "latest", 1));
        assertThat((Map<String, Object>) single.get("edit")).containsEntry("toMeet", List.of());
        assertThat(single.get("permissions")).isNull();

        Map<String, Object> collection = post("/api/projection/collection", Map.of("itemTypeName", typeName));
        assertThat((List<Map<String, Object>>) collection.get("items")).singleElement()
                .satisfies(projected -> assertThat(projected).doesNotContainKey("conformance"));
    }

    @Test
    void anItemBehind_listsWhatKeepsItFromTheLatest() {
        UUID item = create();
        require(title);

        var read = read(item, admin());

        assertThat(read.conformance()).isEqualTo(new ProjectedConformance(1, 2));
        assertThat(read.edit().toMeet()).containsExactly(ItemEdit.ToMeet.structure(ItemEdit.Axis.STRUCTURE, 2, List.of(new ProjectedConformance.Gap(
                "title", Kind.MISSING, new ProjectedConformance.Requirement(PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED),
                null)), List.of(new ItemEdit.Property("title", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, 2, null, true))));
    }

    // "secret" stands in the item's way too, but this reader may not read it, so it isn't named.
    @Test
    void theGaps_nameOnlyPropertiesTheReaderMayRead() {
        UUID item = create();
        require(title);
        require(secret);
        NtrlocPrincipal reader = readerOfTitleOnly(item);

        var read = read(item, reader);

        assertThat(read.conformance().latest()).isEqualTo(3);
        assertThat(read.edit().toMeet()).extracting(ItemEdit.ToMeet::revision).containsExactly(2, 3);
        assertThat(read.edit().toMeet()).flatExtracting(ItemEdit.ToMeet::gaps).extracting(ProjectedConformance.Gap::property)
                .containsExactly("title", "title");
    }

    // Decisions 37, 39: a gap is the requirement, with no prose; a UI phrases it.
    @Test
    @SuppressWarnings("unchecked")
    void aGap_isTheRequirement_notAMessage() {
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(secret, "secret", "d", PropertyCardinality.SET,
                PropertyUsage.OPTIONAL, false)));
        UUID item = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(item, type, Map.of(secret, List.of("a", "b")), Map.of(), Set.of())), txn, rootId(),
                OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(secret, "secret", "d", PropertyCardinality.SINGLE,
                PropertyUsage.OPTIONAL, false)));

        Map<String, Object> edit = (Map<String, Object>) post("/api/projection/item", Map.of("itemTypeName", typeName, "itemId", item))
                .get("edit");

        assertThat((List<Map<String, Object>>) edit.get("toMeet")).singleElement().satisfies(group -> assertThat((List<Map<String, Object>>) group.get("defines"))
                .containsExactly(Map.of("name", "secret", "type", "STRING", "cardinality", "SINGLE", "usage", "OPTIONAL", "revision", 3, "editable", true)));
        assertThat((List<Map<String, Object>>) edit.get("toMeet")).singleElement().satisfies(group -> assertThat((List<Map<String, Object>>) group.get("gaps")).containsExactly(Map.of("property", "secret", "kind", "WRONG_SHAPE",
                "requires", Map.of("type", "STRING", "cardinality", "SINGLE", "usage", "OPTIONAL"))));
    }

    // Decisions 18, 36: an item is edited by its own revision's rules; a property its revision doesn't have comes with
    // the first newer revision that does.
    @Test
    void edit_describesThePropertiesAsTheItemsOwnRevisionDefinesThem() {
        UUID item = create();
        require(title);
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, type, "isbn", "d", PropertyType.STRING,
                PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false, null)));

        ItemEdit edit = read(item, admin()).edit();

        assertThat(edit.revision()).isEqualTo(1);
        assertThat(edit.properties()).extracting(ItemEdit.Property::name, ItemEdit.Property::usage, ItemEdit.Property::revision, ItemEdit.Property::editable)
                .containsExactlyInAnyOrder(tuple("title", PropertyUsage.OPTIONAL, 1, true), tuple("secret", PropertyUsage.OPTIONAL, 1, true),
                        tuple("isbn", PropertyUsage.REQUIRED, 3, true));
        assertThat(edit.delete()).isTrue();
        assertThat(edit.toMeet()).extracting(ItemEdit.ToMeet::revision).containsExactly(2, 3);
    }

    // What the reader can't change says so; what they can't read isn't there.
    @Test
    void edit_saysWhatThisReaderMayChange() {
        UUID item = create();
        NtrlocPrincipal reader = readerOfTitleOnly(item);

        ItemEdit edit = read(item, reader).edit();

        assertThat(edit.properties()).extracting(ItemEdit.Property::name, ItemEdit.Property::editable).containsExactly(tuple("title", false));
        assertThat(edit.delete()).isFalse();
    }

    @Test
    @SuppressWarnings("unchecked")
    void admins_seeHowManyItemsAreAtEachRevision() {
        create();
        UUID titled = create();
        require(title);
        coordinatorUpdate(titled);

        Map<String, Object> revisions = webTestClient.get().uri("/api/admin/schema/item-types/{id}/revisions", type)
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ROOT)).exchange()
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();

        assertThat(revisions).containsEntry("latest", 2).containsEntry("itemsBehind", 1);
        assertThat((List<Map<String, Object>>) revisions.get("revisions"))
                .containsExactly(Map.of("revision", 2, "items", 1), Map.of("revision", 1, "items", 1));
    }

    // --- Helpers ---

    private UUID create() {
        UUID item = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(item, type, Map.of(), Map.of(), Set.of())), txn, rootId(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return item;
    }

    // Sets the title, which moves the item to revision 2.
    private void coordinatorUpdate(UUID item) {
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new org.ntrloc.graph.db.partition.ledger.ItemUpdateEntry(item, Map.of(title, "Titled"), Map.of(), Set.of(),
                Set.of(), Set.of())), txn, rootId(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
    }

    private void require(UUID property) {
        String name = property.equals(title) ? "title" : "secret";
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(property, name, "d", PropertyCardinality.SINGLE,
                PropertyUsage.REQUIRED, false)));
    }

    private org.ntrloc.graph.projection.ProjectedItem read(UUID item, NtrlocPrincipal principal) {
        return entityReadService.project(new ItemProjectionSpec(typeName, item, null, null, false, false), "http://binary", principal)
                .orElseThrow();
    }

    private NtrlocPrincipal readerOfTitleOnly(UUID item) {
        var user = userStore.createUser("Reader", "conformance-" + UUID.randomUUID() + "@example.com", false);
        UUID everyone = defaultUserGroups.getDefaultUserGroupId();
        userGroupStore.addUserToUserGroup(user.id(), everyone);
        UUID category = categoryStore.createCategory("conformance-" + UUID.randomUUID(), "test fixture", "ITEM_TYPE", type).id();
        categoryAssignment.addItemCategory(item, category, admin(), "test reason");
        roles.viewer(type).categories(category).properties(title).grantToUser(user.id());
        return TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(everyone), false);
    }

    private NtrlocPrincipal admin() {
        var root = userStore.findUserByEmail(ROOT).orElseThrow();
        return TestPrincipals.of(root.id(), root.displayName(), root.email(), Set.of(), true);
    }

    private UUID rootId() {
        return userStore.findUserByEmail(ROOT).orElseThrow().id();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> post(String uri, Map<String, Object> body) {
        return webTestClient.post().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ROOT)).bodyValue(body).exchange()
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
    }
}
