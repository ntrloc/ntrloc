package org.ntrloc.graph.db.partition.schema;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.ntrloc.graph.db.partition.binary.schema.BinaryLinkPerspective;
import org.ntrloc.graph.db.partition.binary.schema.BinaryPropertyDefinition;
import org.ntrloc.graph.db.partition.binary.schema.BinarySchema;
import org.ntrloc.graph.db.partition.binary.schema.BinaryTrait;
import org.ntrloc.graph.db.partition.binary.schema.BinaryType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.view.DefinedInView;
import org.ntrloc.graph.db.partition.schema.definition.view.TargetEntityView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminBinaryBinaryLinkPerspectiveView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminBinaryBinaryLinkView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminBinaryTraitView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminBinaryTypeView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminScalarPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.TraitRefView;
import org.springframework.lang.Nullable;

// The binary schema in the admin schema's terms, so binary types read as item types do: each type's properties and links
// are its own (definedIn unset), then its traits' (tagged with the trait), then its supertype chain's (each tagged with the
// supertype that declares it, a trait's keeping the trait's tag) -- the convention SchemaAdminViewBuilder follows for items.
final class BinarySchemaAdminViews {

    static final String KIND_BINARY = "binary";

    record Views(List<AdminBinaryTypeView> types, List<AdminBinaryTraitView> traits, List<AdminBinaryBinaryLinkView> links) {
    }

    private BinarySchemaAdminViews() {
    }

    static Views of(BinarySchema schema) {
        var types = schema.types().stream().map(t -> type(schema, t)).toList();
        var traits = schema.traits().stream()
                .map(t -> new AdminBinaryTraitView(t.id(), t.name(), t.description(), properties(schema.propertiesOf(t), null), List.of(),
                        ownLinks(schema, t.id(), null)))
                .toList();
        var links = schema.linkTypes().stream()
                .map(l -> new AdminBinaryBinaryLinkView(l.id(), properties(schema.propertiesOf(l), null), List.of()))
                .toList();
        return new Views(types, traits, links);
    }

    private static AdminBinaryTypeView type(BinarySchema schema, BinaryType type) {
        List<AdminPropertyDefinitionView> properties = new ArrayList<>();
        Map<String, List<AdminBinaryBinaryLinkPerspectiveView>> links = new LinkedHashMap<>();
        collect(schema, type, null, properties, links);
        List<TraitRefView> traits = type.traitIds().stream().map(id -> trait(schema, id)).map(t -> new TraitRefView(t.id(), t.name())).toList();
        return new AdminBinaryTypeView(type.id(), type.name(), type.description(), traits, properties, List.of(), links, type.supertypeId(),
                type.isAbstract(), type.mimeTypes());
    }

    // asSupertype: null for the type itself; for a supertype, the tag its own properties and links carry.
    private static void collect(BinarySchema schema, BinaryType type, @Nullable DefinedInView asSupertype,
                                List<AdminPropertyDefinitionView> properties, Map<String, List<AdminBinaryBinaryLinkPerspectiveView>> links) {
        properties.addAll(properties(schema.properties().stream().filter(p -> type.id().equals(p.parentTypeId())).toList(), asSupertype));
        ownLinks(schema, type.id(), asSupertype).forEach(links::putIfAbsent);
        for (UUID traitId : type.traitIds()) {
            BinaryTrait trait = trait(schema, traitId);
            var fromTrait = new DefinedInView(SchemaContentResolver.ENTITY_KIND_TRAIT, trait.name());
            properties.addAll(properties(schema.propertiesOf(trait), fromTrait));
            ownLinks(schema, traitId, fromTrait).forEach(links::putIfAbsent);
        }
        if (type.supertypeId() == null) return;
        schema.type(type.supertypeId()).ifPresent(supertype -> collect(schema, supertype,
                new DefinedInView(SchemaContentResolver.ENTITY_KIND_SUPERTYPE, supertype.name()), properties, links));
    }

    private static BinaryTrait trait(BinarySchema schema, UUID id) {
        return schema.traits().stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow();
    }

    private static List<AdminPropertyDefinitionView> properties(List<BinaryPropertyDefinition> properties, @Nullable DefinedInView definedIn) {
        return properties.stream()
                .<AdminPropertyDefinitionView>map(p -> new AdminScalarPropertyDefinitionView(p.id(), p.name(), p.description(), p.type(),
                        PropertyCardinality.SINGLE, p.usage(), definedIn, null, false))
                .toList();
    }

    // The perspectives declared on this binary type or trait, by name; each one's targets are where the other side is
    // (its own entity, for a symmetric link with a single perspective).
    private static Map<String, List<AdminBinaryBinaryLinkPerspectiveView>> ownLinks(BinarySchema schema, UUID entityId,
                                                                                   @Nullable DefinedInView definedIn) {
        Map<String, List<AdminBinaryBinaryLinkPerspectiveView>> links = new LinkedHashMap<>();
        for (var linkType : schema.linkTypes()) {
            for (BinaryLinkPerspective p : linkType.perspectives()) {
                if (!p.entityId().equals(entityId)) continue;
                List<BinaryLinkPerspective> others = linkType.perspectives().stream().filter(o -> !o.id().equals(p.id())).toList();
                boolean symmetric = others.isEmpty();
                var targets = (symmetric ? List.of(p) : others).stream()
                        .map(o -> new TargetEntityView(schema.entityName(o.entityId()).orElse("?"),
                                schema.type(o.entityId()).isPresent() ? KIND_BINARY : SchemaContentResolver.ENTITY_KIND_TRAIT))
                        .toList();
                links.computeIfAbsent(p.name(), k -> new ArrayList<>()).add(new AdminBinaryBinaryLinkPerspectiveView(p.id(), p.linkId(), targets,
                        p.description(), p.minCardinality(), p.maxCardinality(), definedIn, symmetric));
            }
        }
        return links;
    }
}
