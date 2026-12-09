package org.ntrloc.graph.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.partition.binary.BinaryStore;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DeletePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.SetDisplayBinaryMutation;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.mutation.ExistingItemReference;
import org.ntrloc.graph.mutation.ItemCreateMutation;
import org.ntrloc.graph.mutation.LinkCreateMutation;
import org.ntrloc.graph.mutation.MutationRequest;
import org.ntrloc.graph.mutation.MutationRequestProcessor;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.ntrloc.graph.principal.TestPrincipals;
import org.ntrloc.graph.projection.CollectionProjectionSpec;
import org.ntrloc.graph.projection.DisplayBinary;
import org.ntrloc.graph.projection.ItemProjectionSpec;
import org.ntrloc.graph.projection.LinkProjectionSpec;
import org.ntrloc.graph.projection.ProjectedItem;
import org.springframework.beans.factory.annotation.Autowired;

// An item type's display binary: a binary property chosen to represent its items visually, returned on every projected
// item as displayBinary (id, mime type, url) -- at the top or through links, inherited by subtypes -- and guarded like
// a display label's properties.
class DisplayBinaryIntegrationTest extends AbstractIntegrationTest {

    // The smallest valid PNG: 1x1.
    private static final byte[] PNG = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==");

    @Autowired private SchemaService schemaService;
    @Autowired private MutationRequestProcessor processor;
    @Autowired private EntityReadService reads;
    @Autowired private BinaryStore binaryStore;
    @Autowired private UserStore userStore;

    private NtrlocPrincipal admin;
    private String cover, special, product;
    private AdminItemDefinitionView coverType;

    @BeforeEach
    void setUp() {
        var user = userStore.createUser("Display Admin", "display-binary-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        cover = "Cover-" + suffix;
        special = "SpecialCover-" + suffix;
        product = "Product-" + suffix;
        schemaService.applyMutations(List.of(
                new CreateItemDefinitionMutation(cover, "d", List.of(
                        new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                        new CreatePropertyDefinitionMutation("image", "d", PropertyType.BINARY, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false),
                        new CreatePropertyDefinitionMutation("proof", "d", PropertyType.BINARY, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                        null, false, "title"),
                new CreateItemDefinitionMutation(product, "d", List.of(), null, false, null)));
        coverType = type(cover);
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(special, "d", List.of(), coverType.id(), false, null)));
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(type(product).id(), "cover", "d", 0, null),
                new CreatePerspectiveDefinitionMutation(coverType.id(), "coverOf", "d", 0, null)))));
        schemaService.applyMutations(List.of(new SetDisplayBinaryMutation(coverType.id(), propertyId(coverType, "image"))));
    }

    @Test
    void anItemReturnsItsDisplayBinary_idMimeTypeAndUrl() {
        UUID image = store(PNG);
        UUID item = create(cover, Map.of("title", "Widget cover", "image", image.toString()));

        DisplayBinary display = reads.project(shown(cover, item, null, null), "http://binary", admin).orElseThrow().displayBinary();

        assertThat(display).isEqualTo(new DisplayBinary(image.toString(), "image/png", "http://binary/api/binary/" + image));
        assertThat(type(cover).displayBinaryPropertyId()).isEqualTo(propertyId(coverType, "image"));
    }

    @Test
    void itemsReachedThroughLinks_andOfSubtypes_haveTheirsToo() {
        UUID image = store(PNG);
        UUID specialCover = create(special, Map.of("title", "Special", "image", image.toString()));
        UUID p = create(product, Map.of());
        processor.process(new MutationRequest(List.of(), List.of(new LinkCreateMutation(new ExistingItemReference(p), "cover",
                new ExistingItemReference(specialCover), Map.of()))), admin);

        ProjectedItem projected = reads.project(shown(product, p, Map.of("cover", new LinkProjectionSpec(null)), null),
                "http://binary", admin).orElseThrow();

        assertThat(projected.displayBinary()).isNull();
        assertThat(projected.links().get("cover").getFirst().item().displayBinary().id()).isEqualTo(image.toString());
    }

    @Test
    void noDisplayBinary_withoutAValue_orWhenCleared() {
        UUID item = create(cover, Map.of("title", "Bare"));
        assertThat(only(cover).displayBinary()).isNull();

        UUID image = store(PNG);
        create(cover, Map.of("title", "Imaged", "image", image.toString()));
        schemaService.applyMutations(List.of(new SetDisplayBinaryMutation(coverType.id(), null)));

        assertThat(reads.project(shown(cover, null), "http://binary", admin)
                .items()).allSatisfy(i -> assertThat(i.displayBinary()).isNull());
        assertThat(item).isNotNull();
    }

    @Test
    void aProjectionThatDoesntAskForIt_getsNone() {
        UUID image = store(PNG);
        UUID item = create(cover, Map.of("title", "Unasked", "image", image.toString()));
        UUID p = create(product, Map.of());
        processor.process(new MutationRequest(List.of(), List.of(new LinkCreateMutation(new ExistingItemReference(p), "cover",
                new ExistingItemReference(item), Map.of()))), admin);

        assertThat(reads.project(new ItemProjectionSpec(cover, item), "http://binary", admin).orElseThrow().displayBinary()).isNull();
        assertThat(reads.project(new ItemProjectionSpec(product, p, Map.of("cover", new LinkProjectionSpec(null))), "http://binary", admin)
                .orElseThrow().links().get("cover").getFirst().item().displayBinary()).isNull();
        assertThat(reads.project(new CollectionProjectionSpec(cover, null, null, null, null, null, null, null, null, null, null), "http://binary", admin)
                .items()).allSatisfy(i -> assertThat(i.displayBinary()).isNull());
    }

    @Test
    void aProjectionAskingForOtherProperties_stillGetsIt_withoutThatProperty() {
        UUID image = store(PNG);
        UUID item = create(cover, Map.of("title", "Narrow", "image", image.toString()));
        var expected = new DisplayBinary(image.toString(), "image/png", "http://binary/api/binary/" + image);

        ProjectedItem one = reads.project(shown(cover, item, null, List.of("title")), "http://binary", admin).orElseThrow();
        ProjectedItem listed = reads.project(shown(cover, List.of("title")), "http://binary", admin).items().getFirst();

        assertThat(one.displayBinary()).isEqualTo(expected);
        assertThat(one.properties()).containsOnlyKeys("title");
        assertThat(listed.displayBinary()).isEqualTo(expected);
        assertThat(listed.properties()).containsOnlyKeys("title");
    }

    @Test
    void aProjectionAskingForPartOfTheBinary_getsItsMimeTypeToo() {
        UUID image = store(PNG);
        UUID item = create(cover, Map.of("title", "Sliced", "image", image.toString()));

        ProjectedItem one = reads.project(shown(cover, item, null, List.of("image.length")), "http://binary", admin).orElseThrow();

        assertThat(one.displayBinary()).isEqualTo(new DisplayBinary(image.toString(), "image/png", "http://binary/api/binary/" + image));
        assertThat(one.properties()).containsOnlyKeys("image");
        assertThat(((Map<?, ?>) one.properties().get("image")).containsKey("mimeType")).isFalse();
    }

    @Test
    void onlyABinaryPropertyOfTheType_canBeTheDisplayBinary() {
        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new SetDisplayBinaryMutation(coverType.id(), propertyId(coverType, "title")))))
                .hasMessageContaining("must be one of the item type's own (or inherited) top-level binary properties");
        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new SetDisplayBinaryMutation(type(product).id(), propertyId(coverType, "image")))))
                .hasMessageContaining("must be one of the item type's own");
    }

    @Test
    void theDisplayBinaryPropertyCantBeRemoved_whileItIsOne_butAnotherBinaryCan() {
        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new DeletePropertyDefinitionMutation(propertyId(coverType, "image")))))
                .hasMessageContaining("Display binaries still use what this change removes");

        schemaService.applyMutations(List.of(new DeletePropertyDefinitionMutation(propertyId(coverType, "proof"))));
        assertThat(type(cover).properties()).extracting(p -> p.name()).doesNotContain("proof");
    }

    // Projections asking for display binaries (ProjectionSpec.includeDisplayBinary).
    private static ItemProjectionSpec shown(String typeName, UUID id, Map<String, LinkProjectionSpec> links, List<String> properties) {
        return new ItemProjectionSpec(typeName, id, links, properties, null, null, true);
    }

    private static CollectionProjectionSpec shown(String typeName, List<String> properties) {
        return new CollectionProjectionSpec(typeName, null, null, null, null, null, null, null, null, null, null, properties, null, null, null, true);
    }

    private ProjectedItem only(String typeName) {
        var items = reads.project(shown(typeName, null), "http://binary", admin).items();
        assertThat(items).hasSize(1);
        return items.getFirst();
    }

    private UUID create(String typeName, Map<String, Object> properties) {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, properties)), List.of()), admin)
                .items().getFirst().itemId();
    }

    private UUID store(byte[] content) {
        try {
            return binaryStore.store(new ByteArrayInputStream(content));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private AdminItemDefinitionView type(String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
    }

    private static UUID propertyId(AdminItemDefinitionView type, String name) {
        return type.properties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }
}
