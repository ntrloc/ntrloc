package org.ntrloc.graph.projection;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;
import org.ntrloc.graph.db.EntityReadService;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.springframework.lang.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/projection")
public class ProjectionController {

    private final EntityReadService entityReadService;
    private final ExternalPrincipalResolver principalResolver;

    public ProjectionController(EntityReadService entityReadService, ExternalPrincipalResolver principalResolver) {
        this.entityReadService = entityReadService;
        this.principalResolver = principalResolver;
    }

    @PostMapping("/collection")
    ResponseEntity<ProjectionResult> collection(@RequestBody CollectionProjectionSpec spec, HttpServletRequest request, Authentication authentication,
                                                  @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        var principal = principalResolver.resolveOnBehalf(authentication, onBehalfOf);
        String binaryBaseUrl = baseUrl(request);
        return ResponseEntity.ok(entityReadService.project(spec, binaryBaseUrl, principal));
    }

    @PostMapping("/item")
    ResponseEntity<ProjectedItem> item(@RequestBody ItemProjectionSpec spec, HttpServletRequest request, Authentication authentication,
                                                  @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        var principal = principalResolver.resolveOnBehalf(authentication, onBehalfOf);
        String binaryBaseUrl = baseUrl(request);
        return entityReadService.project(spec, binaryBaseUrl, principal)
                .map(ResponseEntity::ok)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such item"));
    }

    /** The items holding a binary that the caller may see holding it (EntityReadService.linkedItems). */
    @PostMapping("/binary/linked-items")
    ResponseEntity<LinkedItemsResult> linkedItems(@RequestBody LinkedItemsSpec spec, Authentication authentication,
                                                  @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        return ResponseEntity.ok(entityReadService.linkedItems(spec, principalResolver.resolveOnBehalf(authentication, onBehalfOf)));
    }

    /** The binaries the caller could attach through an item type's binary link (EntityReadService.attachableBinaries). */
    @PostMapping("/binary/attachable")
    ResponseEntity<AttachableBinariesResult> attachableBinaries(@RequestBody AttachableBinariesSpec spec, HttpServletRequest request,
                                                                Authentication authentication,
                                                                @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        return ResponseEntity.ok(entityReadService.attachableBinaries(spec, baseUrl(request),
                principalResolver.resolveOnBehalf(authentication, onBehalfOf)));
    }

    /** Binary URLs in a projection are absolute, built from this. */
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
