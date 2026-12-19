package org.ntrloc.peering;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.LentKind;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.peering.ProxyReceiver;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.ntrloc.peering.PeeringRelationshipStore.Inbound;
import org.ntrloc.peering.PeeringRelationshipStore.InboundStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

// What peers call (§2, §11.7). Every answer is signed, by PeeringResponseSigning. Authenticated by signature alone -- PeeringAutoConfiguration's security chain lets
// /peering/** past the starter's login -- against the public key held for the relationship the request names:
//   requests   ask for a relationship (signed with the key it carries, which proves only that the sender holds it)
//   status     how a relationship stands; any status, so a requester learns of acceptance, rejection or revocation
//   lookups    the target asking for items it may see, signed with its lookup key, if lookups were offered (§11.9)
//   searches   the target searching a type it may see, signed the same way (§11.12)
//   changes    the source proposing new grants for an accepted relationship (§11.13); status answers the decision
//   deliveries messages over an accepted relationship, applied in order, each fully, and only then acknowledged
//              (§11.4): a 200 means "applied". Anything at or below the highest delivery sequence already applied is
//              skipped, so a resend or a replay changes nothing.
@RestController
@ConditionalOnProperty(prefix = "ntrloc.peering", name = "domain")
class PeeringReceiverController {

    private static final String NOT_LENT_OVER = ", which hasn't been lent over ";

    private static final Logger LOG = LoggerFactory.getLogger(PeeringReceiverController.class);

    private final InboundRelationships relationships;
    private final PeeringRelationshipStore store;
    private final ProxyReceiver receiver;
    private final PeeringOrigins origins;
    private final PeerPrincipals peerPrincipals;
    private final ObjectMapper objectMapper;
    private final PeeringLookups lookups;
    private final @org.springframework.lang.Nullable HeldCopies copies;
    private final String domainName;

    PeeringReceiverController(InboundRelationships relationships, PeeringRelationshipStore store, ProxyReceiver receiver, PeeringOrigins origins,
                              PeerPrincipals peerPrincipals, ObjectMapper objectMapper, PeeringLookups lookups,
                              @org.springframework.lang.Nullable HeldCopies copies, String domainName) {
        this.copies = copies;
        this.domainName = domainName;
        this.lookups = lookups;
        this.relationships = relationships;
        this.store = store;
        this.receiver = receiver;
        this.origins = origins;
        this.peerPrincipals = peerPrincipals;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/peering/v1/requests")
    ResponseEntity<Delivery.RelationshipResponse> request(@RequestHeader(RequestSigning.TIMESTAMP_HEADER) long timestamp,
                                                          @RequestHeader(RequestSigning.SIGNATURE_HEADER) String signature,
                                                          @RequestBody String body, jakarta.servlet.http.HttpServletRequest http) {
        return ResponseEntity.status(201).body(relationships.receiveRequest(body, timestamp, signature, http));
    }

    @PostMapping("/peering/v1/status")
    Map<String, String> status(@RequestHeader(RequestSigning.RELATIONSHIP_HEADER) String relationshipId,
                               @RequestHeader(RequestSigning.TIMESTAMP_HEADER) long timestamp,
                               @RequestHeader(RequestSigning.SIGNATURE_HEADER) String signature,
                               @RequestBody(required = false) String body) {
        Inbound relationship = authenticate(relationshipId, timestamp, body == null ? "" : body, signature);
        String holds = Boolean.toString(relationships.holdsCopies());
        if (relationship.proposal() == null) return Map.of("status", relationship.status().name(), "holdsCopies", holds);
        return Map.of("status", relationship.status().name(), "changeId", relationship.proposal().id().toString(),
                "change", relationship.proposal().status().name(), "holdsCopies", holds);
    }

    // Anyone may ask, before any relationship: unsigned, so only a hint for the asker's screen (Delivery.About).
    @org.springframework.web.bind.annotation.GetMapping("/peering/v1/about")
    Delivery.About about() {
        return new Delivery.About(domainName, relationships.holdsCopies());
    }

    @PostMapping("/peering/v1/changes")
    ResponseEntity<Map<String, String>> changes(@RequestHeader(RequestSigning.RELATIONSHIP_HEADER) String relationshipId,
                                                @RequestHeader(RequestSigning.TIMESTAMP_HEADER) long timestamp,
                                                @RequestHeader(RequestSigning.SIGNATURE_HEADER) String signature,
                                                @RequestBody String body) {
        relationships.receiveChange(authenticate(relationshipId, timestamp, body, signature), body);
        return ResponseEntity.status(202).body(Map.of("change", "PENDING"));
    }

    @PostMapping("/peering/v1/lookups")
    Delivery.LookupResult lookups(@RequestHeader(RequestSigning.RELATIONSHIP_HEADER) String relationshipId,
                                  @RequestHeader(RequestSigning.TIMESTAMP_HEADER) long timestamp,
                                  @RequestHeader(RequestSigning.SIGNATURE_HEADER) String signature,
                                  @RequestBody String body) {
        return lookups.answer(relationshipId, timestamp, body, signature);
    }

    @PostMapping("/peering/v1/searches")
    Delivery.SearchResult searches(@RequestHeader(RequestSigning.RELATIONSHIP_HEADER) String relationshipId,
                                   @RequestHeader(RequestSigning.TIMESTAMP_HEADER) long timestamp,
                                   @RequestHeader(RequestSigning.SIGNATURE_HEADER) String signature,
                                   @RequestBody String body) {
        return lookups.search(relationshipId, timestamp, body, signature);
    }

    @PostMapping("/peering/v1/binaries")
    ResponseEntity<byte[]> binaries(@RequestHeader(RequestSigning.RELATIONSHIP_HEADER) String relationshipId,
                                    @RequestHeader(RequestSigning.TIMESTAMP_HEADER) long timestamp,
                                    @RequestHeader(RequestSigning.SIGNATURE_HEADER) String signature,
                                    @RequestBody String body) {
        PeeringLookups.Binary binary = lookups.binary(relationshipId, timestamp, body, signature);
        return ResponseEntity.ok().contentType(org.springframework.http.MediaType.parseMediaType(binary.mimeType())).body(binary.content());
    }

    /** Which of these binaries' content this domain lacks (§9.10), by their ids at the source. */
    @PostMapping("/peering/v1/content-needed")
    Map<String, Object> contentNeeded(@RequestHeader(RequestSigning.RELATIONSHIP_HEADER) String relationshipId,
                                      @RequestHeader(RequestSigning.TIMESTAMP_HEADER) long timestamp,
                                      @RequestHeader(RequestSigning.SIGNATURE_HEADER) String signature,
                                      @RequestBody String body) {
        String source = accepted(authenticate(relationshipId, timestamp, body, signature)).id().toString();
        List<Delivery.SentBinary> binaries = objectMapper.readValue(body, new tools.jackson.core.type.TypeReference<List<Delivery.SentBinary>>() {});
        HeldCopies held = copies();
        return Map.of("missing", binaries.stream().filter(b -> !held.holdsContent(source, b)).map(Delivery.SentBinary::binaryId).toList());
    }

    /**
     * A copy's binary's bytes, pushed (§9.10). Signed over its description (CONTENT_HEADER), which names their hash and
     * length: they're checked against it as they're read, and kept only if they match.
     */
    @PostMapping("/peering/v1/contents")
    Map<String, Object> contents(@RequestHeader(RequestSigning.RELATIONSHIP_HEADER) String relationshipId,
                                 @RequestHeader(RequestSigning.TIMESTAMP_HEADER) long timestamp,
                                 @RequestHeader(RequestSigning.SIGNATURE_HEADER) String signature,
                                 @RequestHeader(PeeringClient.CONTENT_HEADER) String descriptionBase64,
                                 jakarta.servlet.http.HttpServletRequest http) throws java.io.IOException {
        String description = new String(java.util.Base64.getDecoder().decode(descriptionBase64), java.nio.charset.StandardCharsets.UTF_8);
        Inbound relationship = accepted(authenticate(relationshipId, timestamp, description, signature));
        Delivery.SentBinary binary = objectMapper.readValue(description, Delivery.SentBinary.class);
        HeldCopies held = copies();
        // Readable by this process alone, wherever the temporary directory is.
        java.nio.file.Path file = java.nio.file.Files.createTempFile("peering-content-", ".bin",
                java.nio.file.attribute.PosixFilePermissions.asFileAttribute(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
        try {
            // Length and SHA-256 identify the content; storing it computes its other hashes from the bytes themselves.
            java.security.MessageDigest sha256 = java.security.MessageDigest.getInstance("SHA-256");
            long length;
            try (var in = new java.security.DigestInputStream(http.getInputStream(), sha256)) {
                length = java.nio.file.Files.copy(in, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            if (length != binary.length() || !java.util.HexFormat.of().formatHex(sha256.digest()).equalsIgnoreCase(binary.sha256())) {
                throw new PeeringException(400, "The content doesn't match its description");
            }
            try (var in = java.nio.file.Files.newInputStream(file)) {
                held.receiveContent(relationship.id().toString(), binary, in);
            }
            return Map.of("binary", binary.binaryId(), "stored", true);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } finally {
            java.nio.file.Files.deleteIfExists(file);
        }
    }

    private static Inbound accepted(Inbound relationship) {
        if (relationship.status() != InboundStatus.ACCEPTED) throw new PeeringException(403, "This relationship isn't accepted");
        return relationship;
    }

    @PostMapping("/peering/v1/deliveries")
    Map<String, Object> deliveries(@RequestHeader(RequestSigning.RELATIONSHIP_HEADER) String relationshipId,
                                   @RequestHeader(RequestSigning.TIMESTAMP_HEADER) long timestamp,
                                   @RequestHeader(RequestSigning.SIGNATURE_HEADER) String signature,
                                   @RequestBody String body) {
        Inbound relationship = authenticate(relationshipId, timestamp, body, signature);
        if (relationship.status() != InboundStatus.ACCEPTED) {
            throw new PeeringException(403, "This relationship is " + relationship.status().name().toLowerCase());
        }
        Delivery.Batch batch = objectMapper.readValue(body, Delivery.Batch.class);
        NtrlocPrincipal peer = peerPrincipals.forRelationship(relationship);
        long applied = relationship.lastAppliedSequence();
        int skipped = 0;
        for (Delivery.Message message : batch.messages()) {
            if (message.sequence() <= applied) {
                skipped++;
                continue;
            }
            // Revoked while this batch was being applied: stop, and give back anything applied alongside the release.
            Inbound current = store.inbound(relationship.id()).orElseThrow();
            if (current.status() != InboundStatus.ACCEPTED) {
                relationships.release(current, peer);
                throw new PeeringException(403, "This relationship is " + current.status().name().toLowerCase());
            }
            apply(relationship.id(), message, peer);
            store.recordApplied(relationship.id(), message.sequence());
            applied = message.sequence();
        }
        store.recordReceived(relationship.id());
        LOG.info("Received {} message(s) from '{}' over {} ({} already applied)", batch.messages().size(), relationship.requesterName(),
                relationship.id(), skipped);
        return Map.of("applied", batch.messages().size() - skipped, "skipped", skipped);
    }

    private Inbound authenticate(String relationshipId, long timestamp, String body, String signature) {
        return relationships.authenticate(relationshipId, timestamp, body, signature)
                .orElseThrow(() -> new PeeringException(401, "Not signed for a relationship this domain knows"));
    }

    // Everything received over a relationship is recorded as coming from it: its id is the origin's source.
    private void apply(UUID relationshipId, Delivery.Message message, NtrlocPrincipal peer) {
        String source = relationshipId.toString();
        ForeignOrigin typeOrigin = new ForeignOrigin(source, message.originTypeId());
        switch (message.kind()) {
            case TYPE_LENT -> lendFlat(typeOrigin, message.type(), LentKind.PLACEHOLDER);
            case TYPE_MATERIALIZED -> copies().receiveType(typeOrigin, message.type(), peer);
            case TYPE_REACHABLE -> lendFlat(typeOrigin, message.type(), LentKind.REFERENCED);
            case TYPE_REDEFINED -> redefine(relationshipId, typeOrigin, message.type(), peer);
            case TYPE_WITHDRAWN -> withdraw(typeOrigin, message, peer);
            case LINK_TYPE_LENT -> lendLinkType(source, message);
            case ITEM_CREATED -> receiver.receive(new ForeignOrigin(source, message.originItemId()), itemType(typeOrigin, message), Map.of(), peer);
            case ITEM_COPIED -> copies().receive(new ForeignOrigin(source, message.originItemId()), itemType(typeOrigin, message), values(message), peer);
            case ITEM_UPDATED -> copies().update(new ForeignOrigin(source, message.originItemId()), values(message), peer);
            case ITEM_RECLAIMED -> receiver.reclaim(new ForeignOrigin(source, message.originItemId()), peer);
            case LINK_MADE -> copies().receiveLink(new ForeignOrigin(source, message.originItemId()),
                    new ForeignOrigin(source, message.link().itemA()), message.link().perspectiveA(),
                    new ForeignOrigin(source, message.link().itemB()), message.link().perspectiveB(), peer);
            // Gone here already if an end went before it: nothing to do.
            case LINK_REMOVED -> receiver.removeLink(new ForeignOrigin(source, message.originItemId()), peer);
            // A copy's binaries (§9.10); one gone at the source by the time this was sent has nothing to link.
            case BINARY_LINKED -> receiveBinaryLink(source, message, peer);
            case BINARY_UNLINKED -> receiver.removeBinaryLink(new ForeignOrigin(source, message.originItemId()), peer);
            case BINARY_DESCRIBED -> {
                if (message.binary() != null) copies().describe(source, message.binary());
            }
            case DERIVED_LINKED -> receiveDerivation(source, message, peer);
            case DERIVED_UNLINKED -> copies().removeDerivation(new ForeignOrigin(source, message.originItemId()));
        }
    }

    private void withdraw(ForeignOrigin typeOrigin, Delivery.Message message, NtrlocPrincipal peer) {
        String keptAs = message.withdrawal() == null ? null : message.withdrawal().keptAs();
        var removed = receiver.withdraw(typeOrigin, keptAs == null ? null : LentKind.valueOf(keptAs), peer);
        LOG.info("Type {} withdrawn over {}{}: removed {} proxies, {} links{}", message.originTypeId(), typeOrigin.source(),
                keptAs == null ? "" : " (kept as referenced)", removed.proxies(), removed.links(),
                removed.types().isEmpty() ? "" : ", type " + removed.types());
    }

    private void lendLinkType(String source, Delivery.Message message) {
        receiver.receiveLentLinkType(new CreateLinkDefinitionMutation(List.of(), message.linkType().perspectives().stream()
                .map(p -> new CreatePerspectiveDefinitionMutation(origins.localTypeId(new ForeignOrigin(source, p.originTypeId()))
                        .orElseThrow(() -> new IllegalStateException("Link type " + message.originTypeId() + " joins type " + p.originTypeId()
                                + NOT_LENT_OVER + source)),
                        p.name(), p.description(), p.minCardinality(), p.maxCardinality()))
                .toList()));
    }

    // The local type of an item sent over the relationship: its type has been lent over it first.
    private UUID itemType(ForeignOrigin typeOrigin, Delivery.Message message) {
        return origins.localTypeId(typeOrigin).orElseThrow(() -> new IllegalStateException(
                "Item " + message.originItemId() + " is of type " + message.originTypeId() + NOT_LENT_OVER + typeOrigin.source()));
    }

    private static Map<String, Object> values(Delivery.Message message) {
        return message.values() == null ? Map.of() : message.values();
    }

    private void receiveBinaryLink(String source, Delivery.Message message, NtrlocPrincipal peer) {
        if (message.binary() == null) return;
        copies().receiveBinaryLink(new ForeignOrigin(source, message.originItemId()), new ForeignOrigin(source, message.binary().itemId()),
                message.binary(), peer);
    }

    private void receiveDerivation(String source, Delivery.Message message, NtrlocPrincipal peer) {
        if (message.derivation() != null) copies().receiveDerivation(new ForeignOrigin(source, message.originItemId()), message.derivation(), peer);
    }

    // As it's held here: what's sent of its items doesn't change (§9.8). One no longer here has nothing to update.
    private void redefine(UUID relationshipId, ForeignOrigin typeOrigin, Delivery.LentType type, NtrlocPrincipal peer) {
        var kind = origins.localTypeId(typeOrigin).flatMap(origins::kind).orElse(null);
        if (kind == null) return;
        List<String> changes = kind == LentKind.MATERIALIZED ? copies().receiveType(typeOrigin, type, peer) : lendFlat(typeOrigin, type, kind);
        if (!changes.isEmpty()) {
            store.recordChanges(relationshipId, changes);
            LOG.info("Type {} changed at its source, over {}: {}", type.name(), typeOrigin.source(), changes);
        }
    }

    // A type lent flat (placeholders, referenced): made, or brought up to date if its properties carry their ids (§9.8).
    private List<String> lendFlat(ForeignOrigin typeOrigin, Delivery.LentType type, LentKind kind) {
        return receiver.lendType(typeOrigin, LentDefinitions.itemDefinition(type), kind, LentDefinitions.propertyOrigins(type.properties())).changes();
    }

    // Copies are held only where something can hold them (HeldCopies); nothing else here ever keeps a peer's values.
    private HeldCopies copies() {
        if (copies == null) throw new PeeringException(422, "This domain can't hold copies of what's lent to it");
        return copies;
    }

    @ExceptionHandler(PeeringException.class)
    ResponseEntity<Map<String, String>> refused(PeeringException e) {
        if (e.status() == 401) LOG.warn("Refused a peering request: {}", e.getMessage());
        return ResponseEntity.status(e.status()).body(Map.of("message", e.getMessage()));
    }
}
