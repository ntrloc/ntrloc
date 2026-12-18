package org.ntrloc.graph.db.partition.binary;

import org.ntrloc.graph.db.partition.binary.BinaryProjectionRecords.BinaryProjectionRecord;
import org.ntrloc.graph.db.partition.binary.ExplicitBinaryProjection.Condition;
import org.ntrloc.graph.db.partition.binary.ExplicitBinaryProjection.LinkLevel;
import org.ntrloc.graph.db.partition.binary.ExplicitBinaryProjection.Sort;
import org.ntrloc.graph.db.partition.binary.ExplicitBinaryProjection.SortKey;
import org.ntrloc.graph.db.partition.binary.schema.BinaryLinkPerspective;
import org.ntrloc.graph.db.partition.binary.schema.BinaryLinkType;
import org.ntrloc.graph.db.partition.binary.schema.BinaryPropertyDefinition;
import org.ntrloc.graph.db.partition.binary.schema.BinarySchema;
import org.ntrloc.graph.db.partition.binary.schema.BinarySchemaService;
import org.ntrloc.graph.db.partition.binary.schema.BinaryTrait;
import org.ntrloc.graph.db.partition.binary.schema.BinaryType;
import org.ntrloc.graph.db.partition.query.Comparison;
import org.ntrloc.graph.db.partition.query.Page;
import org.ntrloc.graph.db.partition.query.ValueType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.projection.AndPredicate;
import org.ntrloc.graph.projection.NotPredicate;
import org.ntrloc.graph.projection.OrPredicate;
import org.ntrloc.graph.projection.Predicate;
import org.ntrloc.graph.projection.PropertyExistencePredicate;
import org.ntrloc.graph.projection.PropertyValuePredicate;
import org.ntrloc.graph.projection.StateValuePredicate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Resolves a {@link BinaryProjectionSpec} against the binary schema into an {@link ExplicitBinaryProjection}, has
 * {@link BinaryQueryExecutor} project it, and assembles the records into {@link ProjectedBinary}s: names, content facts,
 * provenance and properties. The binary counterpart of the item side's ProjectionEngine.
 */
@Component
class BinaryProjectionEngine {

    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 500;
    private static final String CREATED_AT = "createdAt";

    private final BinarySchemaService schemaService;
    private final BinaryQueryExecutor executor;
    private final BinaryStoreReader store;

    BinaryProjectionEngine(BinarySchemaService schemaService, BinaryQueryExecutor executor, BinaryStoreReader store) {
        this.schemaService = schemaService;
        this.executor = executor;
        this.store = store;
    }

    BinaryProjectionResult project(Set<UUID> scope, BinaryProjectionSpec spec) {
        BinarySchema schema = schemaService.schema();
        Root root = root(schema, spec);
        checkSelection(spec.properties(), root.types().stream().flatMap(t -> schema.propertiesOf(t).stream()).toList());

        int offset = spec.offset() == null || spec.offset() < 0 ? 0 : spec.offset();
        int limit = spec.limit() == null ? DEFAULT_LIMIT : Math.clamp(spec.limit(), 1, MAX_LIMIT);
        return project(schema, root, scope, spec, new Page(offset, limit));
    }

    /**
     * Every binary in scope, of any binary type, by id, with the properties and binary links asked for: what an item's
     * binary links lead to, read for a page of items at once.
     */
    Map<UUID, ProjectedBinary> each(Set<UUID> scope, @Nullable List<String> properties, @Nullable Map<String, BinaryLinkProjectionSpec> links) {
        if (scope.isEmpty()) return Map.of();
        BinarySchema schema = schemaService.schema();
        BinaryProjectionSpec spec = new BinaryProjectionSpec(null, null, properties, null, null, null, null, null, links);
        Root root = root(schema, spec);
        checkSelection(properties, schema.properties().stream().filter(p -> p.parentLinkId() == null).toList());
        return project(schema, root, scope, spec, new Page(0, scope.size())).binaries().stream()
                .collect(Collectors.toMap(ProjectedBinary::binaryId, Function.identity()));
    }

    private BinaryProjectionResult project(BinarySchema schema, Root root, Set<UUID> scope, BinaryProjectionSpec spec, Page page) {
        Map<String, BinaryPropertyDefinition> properties = byName(root.properties());
        // Binary links are followed only where asked for.
        List<LinkLevel> links = spec.links() == null ? List.of() : levels(schema, root.types(), spec.links());
        ExplicitBinaryProjection explicit = new ExplicitBinaryProjection(
                root.types().stream().map(BinaryType::id).collect(Collectors.toSet()), scope,
                condition(spec.filter(), properties, root.name()),
                sort(spec.sortField(), spec.sortDirection(), properties, Sort.DEFAULT, root.name()),
                page, links);

        BinaryProjectionRecords records = executor.project(explicit);
        BinaryAssembly assembly = new BinaryAssembly(schema, store.getBinaries(allIds(records.binaries())));
        return new BinaryProjectionResult(records.binaries().stream()
                .map(r -> assembly.binary(r, spec.properties(), spec.links()))
                .toList(), records.total());
    }

    // What a projection is rooted at: a binary type with its subtypes, every type with a trait, or (neither named) every
    // binary type; and the properties it may filter and sort by, the root's own (none for every type).
    private record Root(String name, List<BinaryType> types, List<BinaryPropertyDefinition> properties) {}

    private static Root root(BinarySchema schema, BinaryProjectionSpec spec) {
        if (spec.binaryTypeName() != null && spec.traitName() != null) {
            throw new IllegalArgumentException("A binary projection names a binary type or a trait, not both");
        }
        if (spec.binaryTypeName() == null && spec.traitName() == null) return new Root("any binary", schema.types(), List.of());
        if (spec.binaryTypeName() != null) {
            BinaryType type = schema.type(spec.binaryTypeName())
                    .orElseThrow(() -> new IllegalArgumentException("No binary type '" + spec.binaryTypeName() + "'"));
            return new Root("binary type '" + type.name() + "'", schema.types().stream().filter(t -> schema.isA(t, type)).toList(),
                    schema.propertiesOf(type));
        }
        BinaryTrait trait = schema.trait(spec.traitName())
                .orElseThrow(() -> new IllegalArgumentException("No binary trait '" + spec.traitName() + "'"));
        return new Root("trait '" + trait.name() + "'", schema.types().stream().filter(t -> schema.has(t, trait.id())).toList(),
                schema.propertiesOf(trait));
    }

    private static List<LinkLevel> levels(BinarySchema schema, Collection<BinaryType> types, Map<String, BinaryLinkProjectionSpec> requested) {
        List<BinaryLinkPerspective> available = perspectivesOf(schema, types);
        List<LinkLevel> levels = new ArrayList<>();
        requested.forEach((name, level) -> {
            List<BinaryLinkPerspective> named = available.stream().filter(p -> p.name().equals(name)).toList();
            if (named.isEmpty()) throw new IllegalArgumentException("No perspective '" + name + "' here");
            BinaryLinkProjectionSpec controls = level == null ? BinaryLinkProjectionSpec.ALL : level;
            for (BinaryLinkPerspective perspective : named) {
                BinaryLinkType linkType = schema.linkTypeOf(perspective);
                List<BinaryType> targets = typesOf(schema, linkType.other(perspective).entityId());
                Map<String, BinaryPropertyDefinition> linkProperties = byName(schema.propertiesOf(linkType));
                String owner = "link '" + name + "'";
                checkSelection(controls.properties(), targets.stream().flatMap(t -> schema.propertiesOf(t).stream()).toList());
                if (controls.limit() != null && controls.limit() < 0) throw new IllegalArgumentException("A link limit can't be negative");
                levels.add(new LinkLevel(name, perspective.id(), linkType.id(),
                        condition(controls.filter(), linkProperties, owner),
                        sort(controls.sortField(), controls.sortDirection(), linkProperties, Sort.DEFAULT, owner),
                        controls.limit(),
                        controls.links() == null ? List.of() : levels(schema, targets, controls.links())));
            }
        });
        return levels;
    }

    private static List<BinaryLinkPerspective> perspectivesOf(BinarySchema schema, Collection<BinaryType> types) {
        Set<UUID> seen = new HashSet<>();
        return types.stream().flatMap(t -> schema.perspectivesOf(t).stream()).filter(p -> seen.add(p.id())).toList();
    }

    // The binary types that are the type, or have the trait, with this id.
    private static List<BinaryType> typesOf(BinarySchema schema, UUID entityId) {
        return schema.types().stream().filter(t -> schema.has(t, entityId)).toList();
    }

    private static Condition condition(@Nullable Predicate predicate, Map<String, BinaryPropertyDefinition> properties, String owner) {
        if (predicate == null) return Condition.All.INSTANCE;
        return switch (predicate) {
            case AndPredicate and -> new Condition.And(and.predicates().stream().map(p -> condition(p, properties, owner)).toList());
            case OrPredicate or -> new Condition.Or(or.predicates().stream().map(p -> condition(p, properties, owner)).toList());
            case NotPredicate not -> new Condition.Not(condition(not.predicate(), properties, owner));
            case PropertyExistencePredicate p -> new Condition.PropertyExists(property(properties, p.propertyName(), owner).id());
            case PropertyValuePredicate p -> {
                BinaryPropertyDefinition property = property(properties, p.propertyName(), owner);
                Comparison comparison = p.operator().comparison();
                ValueType type = comparison == Comparison.LIKE_IGNORING_CASE ? ValueType.TEXT : valueType(property.type());
                checkValue(p.value(), type, p.propertyName());
                yield new Condition.PropertyCompare(property.id(), comparison, p.value(), type);
            }
            case StateValuePredicate _ -> throw new IllegalArgumentException("Binaries have no states");
        };
    }

    private static Sort sort(@Nullable String field, @Nullable String direction, Map<String, BinaryPropertyDefinition> properties,
                             Sort otherwise, String owner) {
        boolean descending = "DESC".equalsIgnoreCase(direction);
        if (field == null) return descending ? new Sort(otherwise.key(), true) : otherwise;
        if (field.equals(CREATED_AT)) return new Sort(SortKey.Column.CREATED_AT, descending);
        BinaryPropertyDefinition property = property(properties, field, owner);
        return new Sort(new SortKey.Property(property.id(), valueType(property.type())), descending);
    }

    private static BinaryPropertyDefinition property(Map<String, BinaryPropertyDefinition> properties, String name, String owner) {
        BinaryPropertyDefinition property = properties.get(name);
        if (property == null) throw new IllegalArgumentException(capitalized(owner) + " has no property '" + name + "'");
        return property;
    }

    // A declared property's name must be one the binaries can have; a group, or a path in one, may name anything.
    private static void checkSelection(@Nullable List<String> selection, Collection<BinaryPropertyDefinition> declared) {
        if (selection == null) return;
        Set<String> names = declared.stream().map(BinaryPropertyDefinition::name).collect(Collectors.toSet());
        for (String path : selection) {
            String first = path.split("\\.", 2)[0];
            if (BinaryAssembly.GROUPS.contains(first) || names.contains(path)) continue;
            throw new IllegalArgumentException("'" + path + "' is neither a property declared here nor in " + BinaryAssembly.GROUPS);
        }
    }

    private static void checkValue(String value, ValueType type, String propertyName) {
        try {
            switch (type) {
                case TEXT -> { /* any text is valid */ }
                case INTEGER -> Long.parseLong(value);
                case DECIMAL -> Double.parseDouble(value);
                case DATE -> LocalDate.parse(value);
                case DATETIME -> OffsetDateTime.parse(value);
                case BOOLEAN -> {
                    if (!value.equals("true") && !value.equals("false")) throw new IllegalArgumentException();
                }
            }
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw new IllegalArgumentException("'" + value + "' isn't a value '" + propertyName + "' can have (" + type + ")");
        }
    }

    private static ValueType valueType(PropertyType type) {
        return switch (type) {
            case STRING -> ValueType.TEXT;
            case INTEGER -> ValueType.INTEGER;
            case DECIMAL -> ValueType.DECIMAL;
            case DATE -> ValueType.DATE;
            case DATETIME -> ValueType.DATETIME;
            case BOOLEAN -> ValueType.BOOLEAN;
        };
    }

    private static Map<String, BinaryPropertyDefinition> byName(Collection<BinaryPropertyDefinition> properties) {
        return properties.stream().collect(Collectors.toMap(BinaryPropertyDefinition::name, Function.identity(), (a, _) -> a));
    }

    private static String capitalized(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static Set<UUID> allIds(List<BinaryProjectionRecord> records) {
        Set<UUID> ids = new HashSet<>();
        records.forEach(r -> collectIds(r, ids));
        return ids;
    }

    private static void collectIds(BinaryProjectionRecord projected, Set<UUID> into) {
        into.add(projected.binaryId());
        projected.links().values().forEach(links -> links.forEach(link -> collectIds(link.target(), into)));
    }
}
