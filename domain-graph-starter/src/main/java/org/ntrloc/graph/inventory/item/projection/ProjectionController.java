/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.AttachableBinariesResult;
import org.ntrloc.graph.inventory.item.projection.lang.AttachableBinariesSpec;
import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.LinkedItemsResult;
import org.ntrloc.graph.inventory.item.projection.lang.LinkedItemsSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectionResult;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.lang.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The projection API: items and collections as the caller may see them, and the binaries items hold. */
@RestController
@RequestMapping("/api/projection")
public class ProjectionController {

    private final ItemReadService itemReadService;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param itemReadService reads items
     * @param principalResolver who is asking
     */
    public ProjectionController(ItemReadService itemReadService, ExternalPrincipalResolver principalResolver) {
        this.itemReadService = itemReadService;
        this.principalResolver = principalResolver;
    }

    @PostMapping("/collection")
    ResponseEntity<ProjectionResult> collection(@RequestBody CollectionProjectionSpec spec, HttpServletRequest request, Authentication authentication,
                                                  @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        var principal = principalResolver.resolveOnBehalf(authentication, onBehalfOf);
        String binaryBaseUrl = baseUrl(request);
        return ResponseEntity.ok(itemReadService.project(spec, binaryBaseUrl, principal));
    }

    @PostMapping("/item")
    ResponseEntity<ProjectedItem> item(@RequestBody ItemProjectionSpec spec, HttpServletRequest request, Authentication authentication,
                                                  @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        var principal = principalResolver.resolveOnBehalf(authentication, onBehalfOf);
        String binaryBaseUrl = baseUrl(request);
        return itemReadService.project(spec, binaryBaseUrl, principal)
                .map(ResponseEntity::ok)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such item"));
    }

    /** The items holding a binary that the caller may see holding it (ItemReadService.linkedItems). */
    @PostMapping("/binary/linked-items")
    ResponseEntity<LinkedItemsResult> linkedItems(@RequestBody LinkedItemsSpec spec, Authentication authentication,
                                                  @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        return ResponseEntity.ok(itemReadService.linkedItems(spec, principalResolver.resolveOnBehalf(authentication, onBehalfOf)));
    }

    /** The binaries the caller could attach through an item type's binary link (ItemReadService.attachableBinaries). */
    @PostMapping("/binary/attachable")
    ResponseEntity<AttachableBinariesResult> attachableBinaries(@RequestBody AttachableBinariesSpec spec, HttpServletRequest request,
                                                                Authentication authentication,
                                                                @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        return ResponseEntity.ok(itemReadService.attachableBinaries(spec, baseUrl(request),
                principalResolver.resolveOnBehalf(authentication, onBehalfOf)));
    }

    /**
     * Binary URLs in a projection are absolute, built from this.
     *
     * @param request the request
     * @return the base URL, as the client reached this server
     */
    public static String baseUrl(HttpServletRequest request) {
        String scheme = request.getScheme();
        String host = request.getServerName();
        int port = request.getServerPort();
        if (port == -1 || ("https".equals(scheme) && port == 443) || ("http".equals(scheme) && port == 80)) {
            return scheme + "://" + host;
        }
        return scheme + "://" + host + ":" + port;
    }
}
