/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import jakarta.servlet.http.HttpServletRequest;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.apache.commons.fileupload2.core.FileItemInput;
import org.apache.commons.fileupload2.core.FileItemInputIterator;
import org.apache.commons.fileupload2.core.FileUploadException;
import org.apache.commons.fileupload2.jakarta.servlet6.JakartaServletFileUpload;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/binary")
public class BinaryController {

    public record UploadResponse(UUID id) {}

    private final BinaryReadService binaryRead;
    private final BinaryWriteService binaryWrite;
    private final ExternalPrincipalResolver principalResolver;

    public BinaryController(BinaryReadService binaryRead, BinaryWriteService binaryWrite, ExternalPrincipalResolver principalResolver) {
        this.binaryRead = binaryRead;
        this.binaryWrite = binaryWrite;
        this.principalResolver = principalResolver;
    }

    // Spring MVC has no multipart handling that doesn't fully parse the request (via
    // request.getParts()) before this method runs -- spring.servlet.multipart.enabled=false
    // (application.yml) turns that off entirely, so this gets the raw, still-unconsumed
    // HttpServletRequest instead. JakartaServletFileUpload's *streaming* API
    // (getItemIterator, not parseRequest) reads bytes directly off the request body as they
    // arrive, one FileItemInput at a time -- the servlet-world equivalent of what
    // Flux<PartEvent> gave under WebFlux, and the reason this library is here at all rather
    // than just MultipartFile. The returned iterator is single-pass: each item's stream must be
    // consumed (or at least advanced past) before the next item becomes available, since both
    // read directly off the one underlying request stream.
    @PostMapping("/upload")
    ResponseEntity<UploadResponse> upload(HttpServletRequest request, Authentication authentication,
                                          @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf)
            throws IOException, FileUploadException {
        if (!JakartaServletFileUpload.isMultipartContent(request)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected a multipart/form-data request");
        }
        // Raw type deliberately, matching Apache Commons' own documented usage: the generic
        // FileItem/FileItemFactory parameters only matter to the non-streaming parseRequest() path
        // (ignored entirely here); FileItemInput/FileItemInputIterator (the streaming types this
        // method actually uses) aren't parameterized by them at all.
        @SuppressWarnings({"rawtypes", "unchecked"})
        JakartaServletFileUpload upload = new JakartaServletFileUpload();
        FileItemInputIterator items = upload.getItemIterator(request);
        while (items.hasNext()) {
            FileItemInput item = items.next();
            if (item.isFormField()) {
                continue;
            }
            // Uploaded by the person the request acts for: with On-Behalf-Of, the user an admin acts for.
            UUID uploader = principalResolver.resolveOnBehalf(authentication, onBehalfOf).id();
            UUID id = binaryWrite.store(BinaryProvenance.uploadedBy(uploader), item.getInputStream());
            return ResponseEntity.created(URI.create("/api/binary/uploads/" + id + "/content"))
                    .body(new UploadResponse(id));
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No file part found in the request");
    }

    // An upload, to its uploader (or an admin) only: what they may see of it before an item holds it, and after. Anyone
    // else reads binaries through the items holding them (ItemBinaryContentController). Not found, alike for what isn't
    // there and what isn't theirs.
    @GetMapping("/uploads/{id}/content")
    ResponseEntity<?> upload(@PathVariable UUID id, Authentication authentication,
                             @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf,
                             @RequestHeader HttpHeaders headers) throws IOException {
        NtrlocPrincipal principal = principalResolver.resolveOnBehalf(authentication, onBehalfOf);
        boolean theirs = binaryRead.binary(id)
                .filter(b -> principal.isAdmin() || b.provenance() instanceof BinaryProvenance.UploadedBy(UUID uploader) && uploader.equals(principal.id()))
                .isPresent();
        var content = theirs ? binaryRead.content(id) : java.util.Optional.<BinaryContentStream>empty();
        return BinaryResponses.content(content.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such upload")), headers);
    }
}
