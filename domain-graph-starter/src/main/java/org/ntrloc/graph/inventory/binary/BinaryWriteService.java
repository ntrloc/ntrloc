/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.ntrloc.graph.inventory.binary.BinaryBinaryLinkStoreWriter.End;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryLinkPerspective;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryLinkType;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryPropertyDefinition;
import org.ntrloc.graph.configuration.schema.binarytype.BinarySchema;
import org.ntrloc.graph.configuration.schema.binarytype.BinarySchemaService;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryType;
import org.springframework.lang.Nullable;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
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
 * The binary subsystem's write surface: storing content, recording what extraction observed, and linking binaries. Only
 * the system writes links for now.
 */
@Service
public class BinaryWriteService {

    private final BinaryStoreWriter store;
    private final BinaryStoreReader reader;
    private final BinaryBinaryLinkStoreWriter links;
    private final BinaryBinaryLinkStoreReader linkReader;
    private final BinarySchemaService schema;
    private final org.springframework.context.ApplicationEventPublisher events;

    BinaryWriteService(BinaryStoreWriter store, BinaryStoreReader reader, BinaryBinaryLinkStoreWriter links,
                       BinaryBinaryLinkStoreReader linkReader, BinarySchemaService schema, org.springframework.context.ApplicationEventPublisher events) {
        this.store = store;
        this.reader = reader;
        this.links = links;
        this.linkReader = linkReader;
        this.schema = schema;
        this.events = events;
    }

    /**  The tool a binary received from a peer is made by, in its provenance. */
    public static final String PEERING_TOOL = "peering";

    /** The marks a received binary's provenance carries: where it came from, and its id there. */
    private static final String RECEIVED_SOURCE = "peering.source";
    private static final String RECEIVED_ID = "peering.originBinaryId";

    /**
     * Where an original received from a peer came from: the source (as peering names it) and its id there.
     *
     * @param source the source
     * @param originBinaryId its id there
     * @return the provenance
     */
    public static BinaryProvenance receivedFrom(String source, UUID originBinaryId) {
        return new BinaryProvenance.MadeBySystem(PEERING_TOOL, null, null, Map.of(RECEIVED_SOURCE, source, RECEIVED_ID, originBinaryId.toString()), null);
    }

    /**
     * A binary received from a peer that the source made from another: the source's provenance, kept (tool, version,
     * profile, parameters), made from madeFrom here (null if that isn't held here), and marked received.
     *
     * @param source the source
     * @param originBinaryId its id there
     * @param tool the source's tool
     * @param version the tool's version
     * @param profile the profile
     * @param parameters the parameters
     * @param madeFrom what it was made from here; null if that isn't held here
     * @return the provenance
     */
    public static BinaryProvenance receivedFrom(String source, UUID originBinaryId, String tool, @Nullable String version,
                                                @Nullable String profile, Map<String, Object> parameters, @Nullable UUID madeFrom) {
        Map<String, Object> marked = new LinkedHashMap<>(parameters);
        marked.put(RECEIVED_SOURCE, source);
        marked.put(RECEIVED_ID, originBinaryId.toString());
        return new BinaryProvenance.MadeBySystem(tool, version, profile, marked, madeFrom);
    }

    /**
     * The binary received here from that source with that id there, if there is one.
     *
     * @param source the source
     * @param originBinaryId its id there
     * @return the binary, or empty
     */
    public java.util.Optional<UUID> received(String source, UUID originBinaryId) {
        return store.received(source, originBinaryId.toString());
    }

    /**
     * A binary's description, as a peer sends it: its type by name, its known properties by name, the rest as found.
     *
     * @param binaryType its type, by name
     * @param known its known properties, by name
     * @param extracted what was read off the file
     * @param derived what was computed from that
     */
    public record Description(@Nullable String binaryType, Map<String, Object> known, Map<String, Object> extracted, Map<String, Object> derived) {

        /** Treats unset maps as empty. */
        public Description {
            known = known == null ? Map.of() : known;
            extracted = extracted == null ? Map.of() : extracted;
            derived = derived == null ? Map.of() : derived;
        }
    }

    /**
     * Stores content received from a peer, with the description that came with it, and returns its binary's id. It
     * isn't extracted here. Of the binary type named, if this domain has it, else of the type its mime type is
     * recognized as. Content already here is that binary, keeping its type; it takes this description only if it was
     * received too, or has none yet.
     *
     * @param provenance where it came from
     * @param content its bytes
     * @param description its description
     * @return the binary's id
     * @throws IOException when the content can't be stored
     */
    public UUID receive(BinaryProvenance provenance, InputStream content, Description description) throws IOException {
        BinarySchema current = schema.schema();
        var named = description.binaryType() == null ? java.util.Optional.<BinaryType>empty() : current.type(description.binaryType());
        BinaryStoreWriter.Stored stored = store.storeQuietly(provenance, content,
                mimeType -> named.map(BinaryType::id).orElseGet(() -> current.recognize(mimeType).id()));
        if (stored.fresh() || !stored.described() || received(stored.id())) describe(stored.id(), description);
        return stored.id();
    }

    /**
     * A received binary's description, sent again after it changed at its source. Ignored for anything not received.
     *
     * @param binaryId the binary
     * @param description its new description
     */
    public void describeReceived(UUID binaryId, Description description) {
        if (received(binaryId)) describe(binaryId, description);
    }

    /**
     * The root binary with this content, if it's stored here.
     *
     * @param sha256 the content's SHA-256
     * @param md5 its MD5
     * @param length its length
     * @return the root binary, or empty
     */
    public java.util.Optional<UUID> rootWithContent(String sha256, String md5, long length) {
        return store.rootWithContent(sha256, md5, length);
    }

    private boolean received(UUID binaryId) {
        return reader.getBinary(binaryId).map(b -> b.provenance() instanceof BinaryProvenance.MadeBySystem made
                && (PEERING_TOOL.equals(made.tool()) || made.parameters().containsKey(RECEIVED_ID))).orElse(false);
    }

    /** Known properties this binary's type doesn't have here are left out: the two ends' modules may differ. */
    private void describe(UUID binaryId, Description description) {
        BinaryRecord binary = reader.getBinary(binaryId).orElseThrow();
        BinarySchema current = schema.schema();
        Map<UUID, Object> known = new LinkedHashMap<>();
        current.propertiesOf(current.type(binary.binaryTypeId()).orElseThrow()).forEach(p -> {
            if (description.known().containsKey(p.name())) known.put(p.id(), description.known().get(p.name()));
        });
        store.updateMetadata(binaryId, known, description.extracted(), description.derived());
        events.publishEvent(new org.ntrloc.graph.inventory.binary.BinaryDescribed(binaryId));
    }

    /**
     * A binary to link to, and the link's properties by name.
     *
     * @param binaryId the binary
     * @param properties the link's properties, by name
     */
    public record LinkTo(UUID binaryId, Map<String, Object> properties) {

        /** Copies the properties. */
        public LinkTo {
            properties = Map.copyOf(properties);
        }
    }

    /**
     * Stores content, returning its binary's id. A root (a person's upload, or anything made from nothing) whose bytes
     * were stored before is that binary, keeping its type and provenance. Anything else is a new binary with this
     * provenance, of the binary type its detected mime type is recognized as.
     *
     * @param provenance where it came from
     * @param content its bytes
     * @return the binary's id
     * @throws IOException when the content can't be stored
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
     * @param binaryId the binary
     * @param known its known properties, by name
     * @param extracted what was read off the file
     * @param derived what was computed from that
     */
    public void writeProperties(UUID binaryId, Map<String, Object> known, Map<String, Object> extracted,
                                Map<String, Object> derived) {
        BinaryRecord binary = reader.getBinary(binaryId).orElse(null);
        if (binary == null) return;
        BinarySchema current = schema.schema();
        BinaryType type = current.type(binary.binaryTypeId()).orElseThrow();
        store.updateMetadata(binaryId, valuesById("Binary type '" + type.name() + "'", "known property",
                current.propertiesOf(type), known), extracted, derived);
        events.publishEvent(new org.ntrloc.graph.inventory.binary.BinaryDescribed(binaryId));
    }

    /**
     * Links a binary, through one of its perspectives, to another: {@code link(video, "keyframes", frame, offset)}.
     * Returns the link's id.
     *
     * @throws IllegalArgumentException if either binary doesn't exist, they're the same binary, the first's type has no
     *                                  such perspective, the other isn't of the type or trait at the link's other end,
     *                                  a property is unknown, of the wrong type or missing though required, or either
     *                                  end would have more such links than its perspective allows
     * @param binaryId the binary
     * @param perspective its perspective
     * @param otherBinaryId the binary to link to
     * @param properties the link's properties, by name
     * @return the link's id
     */
    @Transactional
    public UUID link(UUID binaryId, String perspective, UUID otherBinaryId, Map<String, Object> properties) {
        store.lock(List.of(binaryId, otherBinaryId));
        return insertLink(binaryId, perspective, otherBinaryId, properties);
    }

    /**
     * Replaces every link a binary sees through one of its perspectives with these, as when what they lead to is made
     * again. Returns the new links' ids, in order. Checked as {@link #link} is; nothing changes if any is refused.
     *
     * @param binaryId the binary
     * @param perspective its perspective
     * @param replacements the new links
     * @return the new links' ids
     */
    @Transactional
    public List<UUID> replaceLinks(UUID binaryId, String perspective, List<LinkTo> replacements) {
        List<UUID> locked = new ArrayList<>(List.of(binaryId));
        replacements.forEach(r -> locked.add(r.binaryId()));
        store.lock(locked);
        BinarySchema current = schema.schema();
        BinaryLinkPerspective replaced = perspectiveOf(current, binary(binaryId), perspective);
        List<UUID> gone = linkReader.links(binaryId, replaced.id(), current.linkTypeOf(replaced).id()).stream()
                .map(BinaryBinaryLinkStoreReader.StoredLink::id).toList();
        links.deleteLinks(binaryId, replaced.id());
        gone.forEach(id -> events.publishEvent(new org.ntrloc.graph.inventory.binary.BinaryUnlinked(id)));
        return replacements.stream().map(r -> insertLink(binaryId, perspective, r.binaryId(), r.properties())).toList();
    }

    /**
     * Removes a link; whether there was one.
     *
     * @param linkId the link
     * @return whether there was one
     */
    @Transactional
    public boolean unlink(UUID linkId) {
        boolean was = links.delete(linkId);
        if (was) events.publishEvent(new org.ntrloc.graph.inventory.binary.BinaryUnlinked(linkId));
        return was;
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

        UUID linkId = links.insert(linkType.id(), List.of(new End(binaryId, perspective.id()), new End(otherBinaryId, otherPerspective.id())), values);
        events.publishEvent(new org.ntrloc.graph.inventory.binary.BinaryLinked(linkId, binaryId, otherBinaryId));
        return linkId;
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

    /**
     * Values by name, checked against the properties they're for, as values by property id. Null values are left out.
     */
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
