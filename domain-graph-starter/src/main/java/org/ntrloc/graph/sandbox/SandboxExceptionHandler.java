package org.ntrloc.graph.sandbox;

import org.ntrloc.graph.sandbox.SandboxService.SandboxAccessDeniedException;
import org.ntrloc.graph.sandbox.SandboxService.SandboxNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

// The sandbox registry's refusals, for every controller that works in sandboxes.
@RestControllerAdvice
public class SandboxExceptionHandler {

    @ExceptionHandler(SandboxNotFoundException.class)
    ResponseEntity<Map<String, String>> notFound(SandboxNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler(SandboxAccessDeniedException.class)
    ResponseEntity<Map<String, String>> forbidden(SandboxAccessDeniedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
    }
}
