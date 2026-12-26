/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.ntrloc.graph.inventory.binary.BinaryRecord;

import org.ntrloc.graph.inventory.binary.projection.ProjectedBinary;
import org.ntrloc.graph.configuration.schema.binarytype.BinarySchemaStoreWriter.PropertyParent;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryTypeDeclarations.Link;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryTypeDeclarations.Perspective;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryTypeDeclarations.Property;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryTypeDeclarations.Trait;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryTypeDeclarations.Type;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Writes every {@link BinaryTypeDeclarations} bean's types, traits and links to the registry at startup, once all beans
 * exist and before anything can store content. Types and traits are matched by name, a link by its perspectives (their
 * type or trait and name), so ids survive restarts.
 * <p>
 * Declarations are checked first, and a mistake stops startup. Each type and link type gets its own register table.
 * Mime types, type traits and properties are replaced by what's declared. Types, traits and links no longer declared
 * are kept, since binaries and links may still have them.
 */
@Component
@DependsOnDatabaseInitialization
class BinaryTypeRegistrar implements SmartInitializingSingleton {

    private static final String TRAIT_QUOTE = "trait '";
    private static final String BINARY_TYPE_QUOTE = "binary type '";

    private static final Pattern MIME_TYPE = Pattern.compile("[a-z0-9][a-z0-9!#$&^_.+-]*/([a-z0-9][a-z0-9!#$&^_.+-]*|\\*)");

    private final List<BinaryTypeDeclarations> declarations;
    private final BinarySchemaStoreWriter store;
    private final BinaryTypeTables typeTables;
    private final BinaryLinkTables linkTables;
    private final BinarySchemaService schemaService;
    private final TransactionTemplate transaction;

    BinaryTypeRegistrar(List<BinaryTypeDeclarations> declarations, BinarySchemaStoreWriter store, BinaryTypeTables typeTables,
                        BinaryLinkTables linkTables, BinarySchemaService schemaService, PlatformTransactionManager transactions) {
        this.declarations = declarations;
        this.store = store;
        this.typeTables = typeTables;
        this.linkTables = linkTables;
        this.schemaService = schemaService;
        this.transaction = new TransactionTemplate(transactions);
    }

    @Override
    public void afterSingletonsInstantiated() {
        List<Type> types = declarations.stream().flatMap(d -> d.types().stream()).toList();
        List<Trait> traits = declarations.stream().flatMap(d -> d.traits().stream()).toList();
        List<Link> links = declarations.stream().flatMap(d -> d.links().stream()).toList();
        check(types, traits, links);
        transaction.executeWithoutResult(_ -> register(types, traits, links));
        schemaService.reload();
    }

    private void register(List<Type> types, List<Trait> traits, List<Link> links) {
        store.lock();
        List<UUID> propertyIds = new ArrayList<>();

        Map<String, UUID> traitIds = new HashMap<>();
        for (Trait trait : traits) {
            UUID id = store.putTrait(trait.name(), trait.description());
            traitIds.put(trait.name(), id);
            trait.properties().forEach(p -> propertyIds.add(putProperty(new PropertyParent(PropertyParent.Kind.TRAIT, id), p)));
        }

        Map<String, UUID> typeIds = new HashMap<>();
        for (Type type : types) {
            UUID id = store.putType(type.name(), type.description(), type.isAbstract());
            typeIds.put(type.name(), id);
            typeTables.ensureTableFor(id);
            type.properties().forEach(p -> propertyIds.add(putProperty(new PropertyParent(PropertyParent.Kind.TYPE, id), p)));
        }

        Map<UUID, List<UUID>> typeTraits = new LinkedHashMap<>();
        Map<String, UUID> mimeTypes = new LinkedHashMap<>();
        for (Type type : types) {
            UUID id = typeIds.get(type.name());
            store.setSupertype(id, type.supertype() == null ? null : typeIds.get(type.supertype()));
            typeTraits.put(id, type.traits().stream().map(traitIds::get).toList());
            type.mimeTypes().forEach(mime -> mimeTypes.put(mime, id));
        }
        store.replaceTypeTraits(typeTraits);
        store.replaceMimeTypes(mimeTypes);

        Map<String, UUID> entityIds = new HashMap<>(traitIds);
        entityIds.putAll(typeIds);
        for (Link link : links) {
            UUID id = registeredLink(link, entityIds);
            for (Perspective p : link.perspectives()) {
                store.putPerspective(id, entityIds.get(p.on()), p.name(), p.description(), p.minCardinality(), p.maxCardinality());
            }
            linkTables.ensureTableFor(id);
            link.properties().forEach(p -> propertyIds.add(putProperty(new PropertyParent(PropertyParent.Kind.LINK, id), p)));
        }
        store.retainProperties(propertyIds);
    }

    private UUID putProperty(PropertyParent parent, Property property) {
        return store.putProperty(parent, property.name(), property.description(), property.type(), property.usage());
    }

    /**
     * The link these perspectives already belong to, or a new one. Moving a registered perspective to another link
     * would change what its existing links mean, so it stops startup.
     */
    private UUID registeredLink(Link link, Map<String, UUID> entityIds) {
        Set<UUID> registered = new HashSet<>();
        link.perspectives().forEach(p -> store.linkOf(entityIds.get(p.on()), p.name()).ifPresent(registered::add));
        if (registered.size() > 1) {
            throw new IllegalStateException("Binary link declarations are invalid: perspectives " + describe(link)
                    + " belong to different registered links");
        }
        return registered.isEmpty() ? store.putLink() : registered.iterator().next();
    }

    private static String describe(Link link) {
        return link.perspectives().stream().map(p -> "'" + p.name() + "' on '" + p.on() + "'").toList().toString();
    }

    private static Map<String, Trait> traitsByName(List<Trait> traits, List<String> problems) {
        Map<String, Trait> byName = new HashMap<>();
        for (Trait trait : traits) {
            if (byName.put(trait.name(), trait) != null) problems.add(TRAIT_QUOTE + trait.name() + "' is declared twice");
            checkPropertyNames(TRAIT_QUOTE + trait.name() + "'", trait.properties(), problems);
        }
        return byName;
    }

    private static Map<String, Type> typesByName(List<Type> types, List<String> problems) {
        Map<String, Type> byName = new HashMap<>();
        for (Type type : types) {
            if (byName.put(type.name(), type) != null) problems.add(BINARY_TYPE_QUOTE + type.name() + "' is declared twice");
            checkPropertyNames(BINARY_TYPE_QUOTE + type.name() + "'", type.properties(), problems);
        }
        return byName;
    }

    /** Every mistake in the declarations, together: one exception naming all of them. */
    static void check(List<Type> types, List<Trait> traits, List<Link> links) {
        List<String> problems = new ArrayList<>();
        Map<String, Trait> traitsByName = traitsByName(traits, problems);
        Map<String, Type> typesByName = typesByName(types, problems);
        if (!typesByName.containsKey(BinarySchema.UNKNOWN)) {
            problems.add("the fallback binary type '" + BinarySchema.UNKNOWN + "' isn't declared");
        }

        Map<String, String> claimedBy = new HashMap<>();
        for (Type type : types) {
            checkType(type, typesByName, traitsByName, problems);
            checkMimeTypes(type, claimedBy, problems);
        }

        for (Type type : types) {
            if (inCycle(type, typesByName)) {
                problems.add(BINARY_TYPE_QUOTE + type.name() + "' is its own supertype, directly or through others");
            } else {
                checkInheritedPropertyNames(type, typesByName, traitsByName, problems);
            }
        }

        checkLinks(links, typesByName, traitsByName, problems);
        for (Type type : types) {
            if (!inCycle(type, typesByName)) checkInheritedPerspectiveNames(type, typesByName, traitsByName, links, problems);
        }

        if (!problems.isEmpty()) {
            throw new IllegalStateException("Binary type declarations are invalid: " + String.join("; ", problems));
        }
    }

    private static void checkType(Type type, Map<String, Type> typesByName, Map<String, Trait> traitsByName, List<String> problems) {
        String what = BINARY_TYPE_QUOTE + type.name() + "'";
        if (type.supertype() != null && !typesByName.containsKey(type.supertype())) {
            problems.add(what + " has an undeclared supertype '" + type.supertype() + "'");
        }
        type.traits().stream().filter(t -> !traitsByName.containsKey(t))
                .forEach(t -> problems.add(what + " has an undeclared trait '" + t + "'"));
        if (type.isAbstract() && !type.mimeTypes().isEmpty()) {
            problems.add(what + " is abstract, so it can't be recognized by mime types");
        }
    }

    /** Each mime type is well formed and claimed by one type only. */
    private static void checkMimeTypes(Type type, Map<String, String> claimedBy, List<String> problems) {
        for (String mime : type.mimeTypes()) {
            if (!MIME_TYPE.matcher(mime).matches()) {
                problems.add(BINARY_TYPE_QUOTE + type.name() + "' claims '" + mime + "', which isn't a lower-case mime type or type/* wildcard");
            }
            String other = claimedBy.put(mime, type.name());
            if (other != null && !other.equals(type.name())) {
                problems.add("'" + mime + "' is claimed by both '" + other + "' and '" + type.name() + "'");
            }
        }
    }

    private static void checkPropertyNames(String owner, List<Property> properties, List<String> problems) {
        checkProperties(owner, properties, problems);
        properties.stream().filter(p -> p.usage() != PropertyUsage.OPTIONAL)
                .forEach(p -> problems.add(owner + "'s property '" + p.name() + "' can only be optional: it's what extraction observed"));
    }

    private static void checkProperties(String owner, List<Property> properties, List<String> problems) {
        Set<String> names = new HashSet<>();
        properties.stream().filter(p -> !names.add(p.name()))
                .forEach(p -> problems.add(owner + " declares property '" + p.name() + "' twice"));
    }

    private static void checkLinks(List<Link> links, Map<String, Type> typesByName, Map<String, Trait> traitsByName,
                                   List<String> problems) {
        Set<String> perspectivesSeen = new HashSet<>();
        for (Link link : links) {
            String what = "link " + describe(link);
            if (link.perspectives().isEmpty() || link.perspectives().size() > 2) {
                problems.add(what + " must have one perspective (symmetric) or two");
            }
            link.perspectives().forEach(p -> checkPerspective(p, typesByName, traitsByName, perspectivesSeen, problems));
            if (link.perspectives().size() == 2 && link.perspectives().get(0).name().equals(link.perspectives().get(1).name())
                    && link.perspectives().get(0).on().equals(link.perspectives().get(1).on())) {
                problems.add(what + " has the same perspective twice: a symmetric link has one");
            }
            checkProperties(what, link.properties(), problems);
            link.properties().stream()
                    .filter(p -> p.usage() != PropertyUsage.OPTIONAL && p.usage() != PropertyUsage.REQUIRED)
                    .forEach(p -> problems.add(what + "'s property '" + p.name() + "' must be optional or required"));
        }
    }

    private static void checkPerspective(Perspective p, Map<String, Type> typesByName, Map<String, Trait> traitsByName,
                                         Set<String> perspectivesSeen, List<String> problems) {
        if (!typesByName.containsKey(p.on()) && !traitsByName.containsKey(p.on())) {
            problems.add("perspective '" + p.name() + "' is on '" + p.on() + "', which isn't a declared binary type or trait");
        }
        if (!perspectivesSeen.add(p.on() + "\u0000" + p.name())) {
            problems.add("'" + p.on() + "' has perspective '" + p.name() + "' twice");
        }
        if (p.minCardinality() < 0 || (p.maxCardinality() != null && p.maxCardinality() < p.minCardinality())) {
            problems.add("perspective '" + p.name() + "' on '" + p.on() + "' has an impossible cardinality");
        }
    }

    /**
     * A binary sees links through its type's and supertypes' perspectives and its traits'; no two may share a name, or
     * a name with one of its properties.
     */
    private static void checkInheritedPerspectiveNames(Type type, Map<String, Type> typesByName, Map<String, Trait> traitsByName,
                                                       List<Link> links, List<String> problems) {
        Set<String> has = new HashSet<>();
        Set<String> properties = new HashSet<>();
        for (Type t = type; t != null; t = t.supertype() == null ? null : typesByName.get(t.supertype())) {
            has.add(t.name());
            has.addAll(t.traits());
            t.properties().forEach(p -> properties.add(p.name()));
            t.traits().stream().map(traitsByName::get).filter(java.util.Objects::nonNull)
                    .forEach(trait -> trait.properties().forEach(p -> properties.add(p.name())));
        }
        Map<String, String> seenOn = new HashMap<>();
        links.stream().flatMap(link -> link.perspectives().stream()).filter(p -> has.contains(p.on())).forEach(p -> {
            String other = seenOn.putIfAbsent(p.name(), p.on());
            if (other != null && !other.equals(p.on())) {
                problems.add(BINARY_TYPE_QUOTE + type.name() + "' gets perspective '" + p.name() + "' from both '" + other
                        + "' and '" + p.on() + "'");
            }
            if (properties.contains(p.name())) {
                problems.add(BINARY_TYPE_QUOTE + type.name() + "' has both a property and a perspective named '" + p.name() + "'");
            }
        });
    }

    private static boolean inCycle(Type type, Map<String, Type> typesByName) {
        Set<String> seen = new HashSet<>();
        for (Type t = type; t != null; t = t.supertype() == null ? null : typesByName.get(t.supertype())) {
            if (!seen.add(t.name())) return true;
        }
        return false;
    }

    /** A binary's known properties come from its type, its supertypes and their traits; no two may share a name. */
    private static void checkInheritedPropertyNames(Type type, Map<String, Type> typesByName, Map<String, Trait> traitsByName,
                                                    List<String> problems) {
        Map<String, String> declaredBy = new HashMap<>();
        Set<String> traitsSeen = new HashSet<>();
        for (Type t = type; t != null; t = t.supertype() == null ? null : typesByName.get(t.supertype())) {
            String source = BINARY_TYPE_QUOTE + t.name() + "'";
            t.properties().forEach(p -> noteProperty(type, p.name(), source, declaredBy, problems));
            for (String traitName : t.traits()) {
                Trait trait = traitsByName.get(traitName);
                if (trait == null || !traitsSeen.add(traitName)) continue;
                trait.properties().forEach(p -> noteProperty(type, p.name(), TRAIT_QUOTE + traitName + "'", declaredBy, problems));
            }
        }
    }

    private static void noteProperty(Type type, String property, String source, Map<String, String> declaredBy, List<String> problems) {
        if (property.equals(BinaryRecord.EXTRACTED) || property.equals(BinaryRecord.CALCULATED)) {
            problems.add(source + " declares property '" + property + "', the name of a group every binary has");
        }
        String other = declaredBy.putIfAbsent(property, source);
        if (other != null && !other.equals(source)) {
            problems.add(BINARY_TYPE_QUOTE + type.name() + "' gets property '" + property + "' from both " + other + " and " + source);
        }
    }
}
