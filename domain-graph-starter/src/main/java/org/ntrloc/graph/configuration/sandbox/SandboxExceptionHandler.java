/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import jakarta.servlet.http.HttpServletRequest;
import org.ntrloc.graph.runtime.error.ErrorResponses;
import org.ntrloc.graph.configuration.sandbox.SandboxService.SandboxAccessDeniedException;
import org.ntrloc.graph.configuration.sandbox.SandboxService.SandboxNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** The sandbox registry's refusals, for every controller that works in sandboxes, answered through ErrorResponses. */
@RestControllerAdvice
public class SandboxExceptionHandler {

    private final ErrorResponses responses;

    /**
     * Creates the handler.
     *
     * @param responses renders the responses
     */
    public SandboxExceptionHandler(ErrorResponses responses) {
        this.responses = responses;
    }

    @ExceptionHandler(SandboxNotFoundException.class)
    ResponseEntity<Object> notFound(SandboxNotFoundException e, HttpServletRequest request) {
        return responses.render(request, HttpStatus.NOT_FOUND, e.getMessage(), Map.of(), e);
    }

    @ExceptionHandler(SandboxAccessDeniedException.class)
    ResponseEntity<Object> forbidden(SandboxAccessDeniedException e, HttpServletRequest request) {
        return responses.render(request, HttpStatus.FORBIDDEN, e.getMessage(), Map.of(), e);
    }
}
