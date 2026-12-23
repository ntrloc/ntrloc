/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.changelog.ChangeEntries.Entry;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.AddPropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.ImplementTraitMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisionStore.Latest;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Item types' and traits' structural revisions (docs/ntrloc-schema-evolution-plan.md step 2.1): revision 1 when made;
// a new revision only for a change that could leave items not conforming; any other change kept in the latest
// revision's copy; a trait's or supertype's new revision reaching every type that has its properties.
class StructuralRevisionIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private StructuralRevisions revisions;

    @Autowired
    private ChangeLog changeLog;

    @Test
    void aNewItemType_isAtRevision1_withEveryPropertyInItsCopy() {
        UUID type = createType(property("title", PropertyUsage.OPTIONAL), property("pages", PropertyUsage.REQUIRED));

        Latest latest = latest(type);
        assertThat(latest.revision()).isEqualTo(1);
        assertThat(latest.definitions().properties()).extracting(StructuralDefinitions.Property::name).containsExactlyInAnyOrder("title", "pages");
    }

    @Test
    void aNewRequiredProperty_makesRevision2_andIsNoted() {
        UUID type = createType(property("title", PropertyUsage.OPTIONAL));
        long since = changeLog.latestPosition();

        addProperty(type, "isbn", PropertyUsage.REQUIRED);

        assertThat(latest(type).revision()).isEqualTo(2);
        assertThat(changeLog.entriesAfter(since)).filteredOn(e -> e.kind().equals("structure.revised")).singleElement().satisfies(e -> {
            assertThat(e.elementKey()).isEqualTo("structure:" + type);
            assertThat(e.after()).containsEntry("revision", 2);
        });
    }

    // Everything already conforms, so no revision; but the latest revision's copy has the new property.
    @Test
    void aNewOptionalProperty_makesNoRevision_butIsInTheLatestCopy() {
        UUID type = createType(property("title", PropertyUsage.OPTIONAL));

        addProperty(type, "subtitle", PropertyUsage.OPTIONAL);

        assertThat(latest(type).revision()).isEqualTo(1);
        assertThat(latest(type).definitions().properties()).extracting(StructuralDefinitions.Property::name).contains("subtitle");
    }

    @Test
    void optionalToRequired_makesARevision_andBackDoesnt() {
        UUID type = createType(property("title", PropertyUsage.OPTIONAL));
        UUID title = propertyId(type, "title");

        updateProperty(title, PropertyUsage.REQUIRED);
        assertThat(latest(type).revision()).isEqualTo(2);

        updateProperty(title, PropertyUsage.OPTIONAL);
        assertThat(latest(type).revision()).isEqualTo(2);
    }

    @Test
    void aRename_makesNoRevision() {
        UUID type = createType(property("title", PropertyUsage.REQUIRED));
        UUID title = propertyId(type, "title");

        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(title, "headline", "d", PropertyCardinality.SINGLE,
                PropertyUsage.REQUIRED, false)));

        assertThat(latest(type).revision()).isEqualTo(1);
        assertThat(latest(type).definitions().properties()).extracting(StructuralDefinitions.Property::name).containsExactly("headline");
    }

    // A trait has revisions of its own, by the same test; its new revision is a new revision of every type implementing it.
    @Test
    void aTraitsNewRequiredProperty_revisesTheTrait_andEveryTypeImplementingIt() {
        String traitName = "Catalogued " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateTraitDefinitionMutation(traitName, "d", List.of())));
        UUID trait = schemaService.getAdminSchema().traits().stream().filter(t -> t.name().equals(traitName)).findFirst().orElseThrow().id();
        UUID type = createType(property("title", PropertyUsage.OPTIONAL));
        schemaService.applyMutations(List.of(new ImplementTraitMutation(type, trait)));
        assertThat(latest(type).revision()).isEqualTo(1);

        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.TRAIT, trait, "catalogue", "d",
                PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false, null)));

        assertThat(latest(trait).revision()).isEqualTo(2);
        assertThat(latest(type).revision()).isEqualTo(2);
        assertThat(latest(type).definitions().properties()).extracting(StructuralDefinitions.Property::name).contains("catalogue");
    }

    @Test
    void aSupertypesNewRequiredProperty_revisesItsSubtypes() {
        String parentName = "Publication " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(parentName, "d", List.of(), null, false, null)));
        UUID parent = typeId(parentName);
        String childName = "Magazine " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(childName, "d", List.of(), parent, false, null)));
        UUID child = typeId(childName);

        addProperty(parent, "publisher", PropertyUsage.REQUIRED);

        assertThat(latest(parent).revision()).isEqualTo(2);
        assertThat(latest(child).revision()).isEqualTo(2);
    }

    // --- Helpers ---

    private static CreatePropertyDefinitionMutation property(String name, PropertyUsage usage) {
        return new CreatePropertyDefinitionMutation(name, "d", PropertyType.STRING, PropertyCardinality.SINGLE, usage, false);
    }

    private UUID createType(CreatePropertyDefinitionMutation... properties) {
        String name = "Book " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(properties), null, false, null)));
        return typeId(name);
    }

    private void addProperty(UUID type, String name, PropertyUsage usage) {
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, type, name, "d", PropertyType.STRING,
                PropertyCardinality.SINGLE, usage, false, null)));
    }

    private void updateProperty(UUID property, PropertyUsage usage) {
        String name = schemaService.getAdminSchema().items().stream().flatMap(t -> t.properties().stream()).filter(p -> p.id().equals(property))
                .findFirst().orElseThrow().name();
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(property, name, "d", PropertyCardinality.SINGLE, usage, false)));
    }

    private UUID typeId(String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow().id();
    }

    private UUID propertyId(UUID type, String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(type)).findFirst().orElseThrow()
                .properties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }

    private Latest latest(UUID owner) {
        return revisions.latest(owner).orElseThrow();
    }
}
