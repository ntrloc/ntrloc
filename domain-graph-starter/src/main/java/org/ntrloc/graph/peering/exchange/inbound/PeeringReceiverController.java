package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.InboundHandshake;
import org.ntrloc.graph.peering.exchange.PeeringClient;
import org.ntrloc.graph.peering.exchange.PeeringException;
import org.ntrloc.graph.peering.exchange.RequestSigning;
import org.ntrloc.graph.peering.exchange.outbound.PeeringLookups;
import org.ntrloc.graph.configuration.peering.InboundRelationshipRecord;
import java.util.List;
import java.util.Map;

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
//   deliveries messages over an accepted relationship, applied by InboundDeliveryService
@RestController
@ConditionalOnProperty(prefix = "ntrloc.peering", name = "domain")
public class PeeringReceiverController {

    private static final Logger LOG = LoggerFactory.getLogger(PeeringReceiverController.class);

    private final InboundHandshake relationships;
    private final InboundDeliveryService deliveries;
    private final InboundContentService contents;
    private final PeeringLookups lookups;
    private final ObjectMapper objectMapper;
    private final String domainName;

    public PeeringReceiverController(InboundHandshake relationships, InboundDeliveryService deliveries, InboundContentService contents,
                                     PeeringLookups lookups, ObjectMapper objectMapper, String domainName) {
        this.relationships = relationships;
        this.deliveries = deliveries;
        this.contents = contents;
        this.lookups = lookups;
        this.objectMapper = objectMapper;
        this.domainName = domainName;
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
        InboundRelationshipRecord relationship = authenticate(relationshipId, timestamp, body == null ? "" : body, signature);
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
        InboundRelationshipRecord relationship = authenticate(relationshipId, timestamp, body, signature);
        List<Delivery.SentBinary> binaries = objectMapper.readValue(body, new tools.jackson.core.type.TypeReference<List<Delivery.SentBinary>>() {});
        return Map.of("missing", contents.missingContent(relationship, binaries));
    }

    /** A copy's binary's bytes, pushed (§9.10), signed over its description (CONTENT_HEADER). */
    @PostMapping("/peering/v1/contents")
    Map<String, Object> contents(@RequestHeader(RequestSigning.RELATIONSHIP_HEADER) String relationshipId,
                                 @RequestHeader(RequestSigning.TIMESTAMP_HEADER) long timestamp,
                                 @RequestHeader(RequestSigning.SIGNATURE_HEADER) String signature,
                                 @RequestHeader(PeeringClient.CONTENT_HEADER) String descriptionBase64,
                                 jakarta.servlet.http.HttpServletRequest http) throws java.io.IOException {
        String description = new String(java.util.Base64.getDecoder().decode(descriptionBase64), java.nio.charset.StandardCharsets.UTF_8);
        InboundRelationshipRecord relationship = authenticate(relationshipId, timestamp, description, signature);
        Delivery.SentBinary binary = objectMapper.readValue(description, Delivery.SentBinary.class);
        contents.receiveContent(relationship, binary, http.getInputStream());
        return Map.of("binary", binary.binaryId(), "stored", true);
    }

    @PostMapping("/peering/v1/deliveries")
    Delivery.Outcome deliveries(@RequestHeader(RequestSigning.RELATIONSHIP_HEADER) String relationshipId,
                                @RequestHeader(RequestSigning.TIMESTAMP_HEADER) long timestamp,
                                @RequestHeader(RequestSigning.SIGNATURE_HEADER) String signature,
                                @RequestBody String body) {
        InboundRelationshipRecord relationship = authenticate(relationshipId, timestamp, body, signature);
        return deliveries.receive(relationship, objectMapper.readValue(body, Delivery.Batch.class));
    }

    private InboundRelationshipRecord authenticate(String relationshipId, long timestamp, String body, String signature) {
        return relationships.authenticate(relationshipId, timestamp, body, signature)
                .orElseThrow(() -> new PeeringException(401, "Not signed for a relationship this domain knows"));
    }

    @ExceptionHandler(PeeringException.class)
    ResponseEntity<Map<String, String>> refused(PeeringException e) {
        if (e.status() == 401) LOG.warn("Refused a peering request: {}", e.getMessage());
        return ResponseEntity.status(e.status()).body(Map.of("message", e.getMessage()));
    }
}
