package org.ntrloc.graph.changeset;

import org.ntrloc.graph.changeset.ChangesetService.ChangesetAccessDeniedException;
import org.ntrloc.graph.changeset.ChangesetService.ChangesetConflictException;
import org.ntrloc.graph.changeset.ChangesetService.ChangesetNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

// The changeset registry's refusals, for every controller that works with changesets.
@RestControllerAdvice
public class ChangesetExceptionHandler {

    @ExceptionHandler(ChangesetNotFoundException.class)
    ResponseEntity<Map<String, String>> notFound(ChangesetNotFoundException e) {
        return error(HttpStatus.NOT_FOUND, e);
    }

    @ExceptionHandler(ChangesetConflictException.class)
    ResponseEntity<Map<String, String>> conflict(ChangesetConflictException e) {
        return error(HttpStatus.CONFLICT, e);
    }

    @ExceptionHandler(ChangesetAccessDeniedException.class)
    ResponseEntity<Map<String, String>> forbidden(ChangesetAccessDeniedException e) {
        return error(HttpStatus.FORBIDDEN, e);
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, RuntimeException e) {
        return ResponseEntity.status(status).body(Map.of("message", e.getMessage()));
    }
}
