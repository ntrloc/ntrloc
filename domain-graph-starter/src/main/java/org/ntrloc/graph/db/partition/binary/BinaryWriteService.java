package org.ntrloc.graph.db.partition.binary;

import org.ntrloc.graph.db.partition.binary.BinaryLinkStoreWriter.End;
import org.ntrloc.graph.db.partition.binary.schema.BinaryLinkPerspective;
import org.ntrloc.graph.db.partition.binary.schema.BinaryLinkType;
import org.ntrloc.graph.db.partition.binary.schema.BinaryPropertyDefinition;
import org.ntrloc.graph.db.partition.binary.schema.BinarySchema;
import org.ntrloc.graph.db.partition.binary.schema.BinarySchemaService;
import org.ntrloc.graph.db.partition.binary.schema.BinaryType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The binary subsystem's write surface: storing content, recording what extraction observed, and linking binaries
 * (docs/ntrloc-binary-space-plan.md §4). Only the system writes links for now (§3.3).
 */
@Service
public class BinaryWriteService {

    private final BinaryStoreWriter store;
    private final BinaryStoreReader reader;
    private final BinaryLinkStoreWriter links;
    private final BinaryLinkStoreReader linkReader;
    private final BinarySchemaService schema;

    BinaryWriteService(BinaryStoreWriter store, BinaryStoreReader reader, BinaryLinkStoreWriter links,
                       BinaryLinkStoreReader linkReader, BinarySchemaService schema) {
        this.store = store;
        this.reader = reader;
        this.links = links;
        this.linkReader = linkReader;
        this.schema = schema;
    }

    /** A binary to link to, and the link's properties by name. */
    public record LinkTo(UUID binaryId, Map<String, Object> properties) {

        public LinkTo {
            properties = Map.copyOf(properties);
        }
    }

    /**
     * Stores content, returning its binary's id. A root (a person's upload, or anything made from nothing) whose bytes
     * were stored before is that binary, keeping its type and provenance. Anything else is a new binary with this
     * provenance, of the binary type its detected mime type is recognized as.
     */
    public UUID store(BinaryProvenance provenance, InputStream content) throws IOException {
        return store.store(provenance, content, mimeType -> schema.schema().recognize(mimeType).id());
    }

    /**
     * Replaces a binary's properties: {@code known}, values for its type's known properties, by name; and its dynamic
     * properties, {@code extracted} (read off the file) and {@code derived} (computed from that), kept as they come.
     * Does nothing if there's no such binary.
     *
     * @throws IllegalArgumentException if a known property isn't one the binary's type has, or its value isn't of the
     *                                  property's type: the extractor's mapping is wrong
     */
    public void writeProperties(UUID binaryId, Map<String, Object> known, Map<String, Object> extracted,
                                Map<String, Object> derived) {
        BinaryRecord binary = reader.getBinary(binaryId).orElse(null);
        if (binary == null) return;
        BinarySchema current = schema.schema();
        BinaryType type = current.type(binary.binaryTypeId()).orElseThrow();
        store.updateMetadata(binaryId, valuesById("Binary type '" + type.name() + "'", "known property",
                current.propertiesOf(type), known), extracted, derived);
    }

    /**
     * Links a binary, through one of its perspectives, to another: {@code link(video, "keyframes", frame, offset)}.
     * Returns the link's id.
     *
     * @throws IllegalArgumentException if either binary doesn't exist, they're the same binary, the first's type has no
     *                                  such perspective, the other isn't of the type or trait at the link's other end,
     *                                  a property is unknown, of the wrong type or missing though required, or either
     *                                  end would have more such links than its perspective allows
     */
    @Transactional
    public UUID link(UUID binaryId, String perspective, UUID otherBinaryId, Map<String, Object> properties) {
        store.lock(List.of(binaryId, otherBinaryId));
        return insertLink(binaryId, perspective, otherBinaryId, properties);
    }

    /**
     * Replaces every link a binary sees through one of its perspectives with these, as when what they lead to is made
     * again. Returns the new links' ids, in order. Checked as {@link #link} is; nothing changes if any is refused.
     */
    @Transactional
    public List<UUID> replaceLinks(UUID binaryId, String perspective, List<LinkTo> replacements) {
        List<UUID> locked = new ArrayList<>(List.of(binaryId));
        replacements.forEach(r -> locked.add(r.binaryId()));
        store.lock(locked);
        links.deleteLinks(binaryId, perspectiveOf(schema.schema(), binary(binaryId), perspective).id());
        return replacements.stream().map(r -> insertLink(binaryId, perspective, r.binaryId(), r.properties())).toList();
    }

    /** Removes a link; whether there was one. */
    @Transactional
    public boolean unlink(UUID linkId) {
        return links.delete(linkId);
    }

    private UUID insertLink(UUID binaryId, String perspectiveName, UUID otherBinaryId, Map<String, Object> properties) {
        BinarySchema current = schema.schema();
        BinaryRecord mine = binary(binaryId);
        BinaryRecord other = binary(otherBinaryId);
        if (binaryId.equals(otherBinaryId)) {
            throw new IllegalArgumentException("A binary can't be linked to itself");
        }
        BinaryLinkPerspective perspective = perspectiveOf(current, mine, perspectiveName);
        BinaryLinkType linkType = current.linkTypeOf(perspective);
        BinaryLinkPerspective otherPerspective = linkType.other(perspective);
        BinaryType otherType = current.type(other.binaryTypeId()).orElseThrow();
        if (!current.has(otherType, otherPerspective.entityId())) {
            throw new IllegalArgumentException("'" + perspectiveName + "' links to a binary of "
                    + current.entityName(otherPerspective.entityId()).map(n -> "'" + n + "'").orElse("another type")
                    + ", not '" + otherType.name() + "'");
        }
        Map<UUID, Object> values = valuesById("Link '" + perspectiveName + "'", "property", current.propertiesOf(linkType), properties);
        current.propertiesOf(linkType).stream()
                .filter(p -> p.usage() == PropertyUsage.REQUIRED && !values.containsKey(p.id()))
                .findFirst()
                .ifPresent(p -> {
                    throw new IllegalArgumentException("Link '" + perspectiveName + "' needs property '" + p.name() + "'");
                });
        checkRoom(binaryId, perspective);
        checkRoom(otherBinaryId, otherPerspective);

        return links.insert(linkType.id(), List.of(new End(binaryId, perspective.id()), new End(otherBinaryId, otherPerspective.id())), values);
    }

    private void checkRoom(UUID binaryId, BinaryLinkPerspective perspective) {
        Integer max = perspective.maxCardinality();
        if (max != null && linkReader.count(binaryId, perspective.id()) >= max) {
            throw new IllegalArgumentException("Binary " + binaryId + " already has as many '" + perspective.name()
                    + "' links as it may (" + max + ")");
        }
    }

    private BinaryRecord binary(UUID id) {
        return reader.getBinary(id).orElseThrow(() -> new IllegalArgumentException("There's no binary " + id));
    }

    private static BinaryLinkPerspective perspectiveOf(BinarySchema schema, BinaryRecord binary, String name) {
        BinaryType type = schema.type(binary.binaryTypeId()).orElseThrow();
        return schema.perspective(type, name).orElseThrow(() ->
                new IllegalArgumentException("Binary type '" + type.name() + "' has no perspective '" + name + "'"));
    }

    // Values by name, checked against the properties they're for, as values by property id. Null values are left out.
    private static Map<UUID, Object> valuesById(String owner, String what, Collection<BinaryPropertyDefinition> definitions,
                                                Map<String, Object> values) {
        Map<String, BinaryPropertyDefinition> byName = definitions.stream()
                .collect(Collectors.toMap(BinaryPropertyDefinition::name, Function.identity()));
        Map<UUID, Object> byId = new LinkedHashMap<>();
        values.forEach((name, value) -> {
            BinaryPropertyDefinition property = byName.get(name);
            if (property == null) {
                throw new IllegalArgumentException(owner + " has no " + what + " '" + name + "'");
            }
            if (value == null) return;
            if (!fits(value, property.type())) {
                throw new IllegalArgumentException(capitalized(what) + " '" + name + "' is " + property.type() + ", not "
                        + value.getClass().getSimpleName());
            }
            byId.put(property.id(), value);
        });
        return byId;
    }

    private static String capitalized(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static boolean fits(Object value, PropertyType type) {
        return switch (type) {
            case STRING, DATE, DATETIME -> value instanceof String;
            case INTEGER -> value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof BigInteger;
            case DECIMAL -> value instanceof Number;
            case BOOLEAN -> value instanceof Boolean;
        };
    }
}
