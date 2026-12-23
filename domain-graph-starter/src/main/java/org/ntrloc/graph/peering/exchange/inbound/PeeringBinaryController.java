package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.PeeringClient;
import org.ntrloc.graph.peering.exchange.PeeringException;
import org.ntrloc.graph.peering.exchange.RequestSigning;
import org.ntrloc.graph.configuration.peering.InboundRelationshipRecord;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.ObjectMapper;

// The display binary of an item looked up at a source (§11.10) -- a cover image, a barcode -- fetched from the source by
// this domain, signed with the relationship's lookup key, and passed on. Projections point display binaries here
// (PeeringProxyResolver), so a user's browser only ever talks to this domain: the source answers this domain alone,
// checks the item is one the target may see, and serves only the binary the item holds through its display binary
// link. Admins only, as lookups are (§11.6).
@RestController
@ConditionalOnProperty(prefix = "ntrloc.peering", name = "domain")
public class PeeringBinaryController {

    static final String PATH = "/api/peering/binaries";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final PeeringRelationshipService store;
    private final PeeringClient client;
    private final ObjectMapper objectMapper;
    private final ExternalPrincipalResolver principalResolver;

    public PeeringBinaryController(PeeringRelationshipService store, PeeringClient client, ObjectMapper objectMapper, ExternalPrincipalResolver principalResolver) {
        this.store = store;
        this.client = client;
        this.objectMapper = objectMapper;
        this.principalResolver = principalResolver;
    }

    @GetMapping(PATH + "/{relationshipId}/{itemId}/{binaryId}")
    ResponseEntity<byte[]> binary(@PathVariable UUID relationshipId, @PathVariable UUID itemId, @PathVariable UUID binaryId,
                                  Authentication authentication) {
        NtrlocPrincipal principal = principalResolver.resolve(authentication);
        if (!principal.isAdmin()) throw new PeeringException(403, "Looked-up values are for admins only, for now");
        InboundRelationshipRecord relationship = store.inbound(relationshipId).filter(InboundRelationshipRecord::mayLookUp)
                .orElseThrow(() -> new PeeringException(404, "Nothing can be looked up over relationship " + relationshipId));
        PeeringClient.Bytes answer;
        try {
            answer = client.postForBytes(relationship.sourceUrl(), "/peering/v1/binaries", relationshipId.toString(),
                    RequestSigning.decodePrivateKey(store.targetPrivateKey(relationship)), RequestSigning.decodePublicKey(relationship.publicKey()),
                    objectMapper.writeValueAsString(new Delivery.BinaryRequest(itemId, binaryId)), TIMEOUT);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PeeringException(503, "Interrupted");
        } catch (Exception e) {
            throw new PeeringException(502, "Couldn't reach " + relationship.requesterName() + " (" + PeeringClient.describe(e) + ")");
        }
        if (!answer.ok()) throw new PeeringException(answer.status() == 404 ? 404 : 502, relationship.requesterName() + " answered HTTP " + answer.status());
        return ResponseEntity.ok()
                .contentType(answer.contentType() == null ? MediaType.APPLICATION_OCTET_STREAM : MediaType.parseMediaType(answer.contentType()))
                .cacheControl(CacheControl.maxAge(5, TimeUnit.MINUTES).cachePrivate())
                .body(answer.body());
    }

    @ExceptionHandler(PeeringException.class)
    ResponseEntity<String> failed(PeeringException e) {
        return ResponseEntity.status(e.status()).contentType(MediaType.TEXT_PLAIN).body(e.getMessage());
    }
}
