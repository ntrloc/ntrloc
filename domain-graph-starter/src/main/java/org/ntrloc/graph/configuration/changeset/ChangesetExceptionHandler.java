/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import jakarta.servlet.http.HttpServletRequest;
import org.ntrloc.graph.configuration.changeset.ChangesetService.ChangesetAccessDeniedException;
import org.ntrloc.graph.configuration.changeset.ChangesetService.ChangesetConflictException;
import org.ntrloc.graph.configuration.changeset.ChangesetService.ChangesetNotFoundException;
import org.ntrloc.graph.runtime.error.ErrorResponses;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * The changeset registry's refusals, for every controller that works with changesets, answered through ErrorResponses.
 */
@RestControllerAdvice
public class ChangesetExceptionHandler {

    private final ErrorResponses responses;

    /**
     * Creates the handler.
     *
     * @param responses renders the responses
     */
    public ChangesetExceptionHandler(ErrorResponses responses) {
        this.responses = responses;
    }

    @ExceptionHandler(ChangesetNotFoundException.class)
    ResponseEntity<Object> notFound(ChangesetNotFoundException e, HttpServletRequest request) {
        return responses.render(request, HttpStatus.NOT_FOUND, e.getMessage(), Map.of(), e);
    }

    @ExceptionHandler(ChangesetConflictException.class)
    ResponseEntity<Object> conflict(ChangesetConflictException e, HttpServletRequest request) {
        return responses.render(request, HttpStatus.CONFLICT, e.getMessage(), Map.of(), e);
    }

    @ExceptionHandler(ChangesetAccessDeniedException.class)
    ResponseEntity<Object> forbidden(ChangesetAccessDeniedException e, HttpServletRequest request) {
        return responses.render(request, HttpStatus.FORBIDDEN, e.getMessage(), Map.of(), e);
    }
}
