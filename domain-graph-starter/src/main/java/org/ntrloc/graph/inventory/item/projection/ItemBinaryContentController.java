/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.binary.BinaryResponses;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.UUID;

/**
 * Binary content by path (docs/ntrloc-binary-space-plan.md §10, 6d): through the item holding it and the binary link it's
 * held through, with the item's and the link's rights (ItemReadService.binaryContent); byte ranges as BinaryResponses
 * serves them. Not found, alike for what isn't there and what the caller may not see.
 */
@RestController
class ItemBinaryContentController {

    private final ItemReadService entityRead;
    private final ExternalPrincipalResolver principalResolver;

    ItemBinaryContentController(ItemReadService entityRead, ExternalPrincipalResolver principalResolver) {
        this.entityRead = entityRead;
        this.principalResolver = principalResolver;
    }

    @GetMapping("/api/items/{itemId}/binary-links/{linkId}/content")
    ResponseEntity<?> held(@PathVariable UUID itemId, @PathVariable UUID linkId, Authentication authentication,
                           @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf,
                           @RequestHeader HttpHeaders headers) throws IOException {
        return content(itemId, linkId, null, authentication, onBehalfOf, headers);
    }

    @GetMapping("/api/items/{itemId}/binary-links/{linkId}/binaries/{binaryId}/content")
    ResponseEntity<?> reached(@PathVariable UUID itemId, @PathVariable UUID linkId, @PathVariable UUID binaryId, Authentication authentication,
                              @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf,
                              @RequestHeader HttpHeaders headers) throws IOException {
        return content(itemId, linkId, binaryId, authentication, onBehalfOf, headers);
    }

    private ResponseEntity<?> content(UUID itemId, UUID linkId, @Nullable UUID binaryId, Authentication authentication,
                                      @Nullable String onBehalfOf, HttpHeaders headers) throws IOException {
        var content = entityRead.binaryContent(itemId, linkId, binaryId, principalResolver.resolveOnBehalf(authentication, onBehalfOf))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such content"));
        return BinaryResponses.content(content, headers);
    }
}
