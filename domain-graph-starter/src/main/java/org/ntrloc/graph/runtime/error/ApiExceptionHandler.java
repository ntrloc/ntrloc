/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.error;

import jakarta.servlet.http.HttpServletRequest;
import org.ntrloc.graph.configuration.access.role.RoleValidator;
import org.ntrloc.graph.configuration.access.role.RoleValidator.InvalidRoleException;
import org.ntrloc.graph.configuration.schema.SchemaConflictException;
import org.ntrloc.graph.inventory.item.mutation.MutationValidationException;
import org.ntrloc.graph.inventory.item.mutation.lang.ValidationError;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * App-wide refusals, answered through ErrorResponses like every other error. IllegalArgumentException is this app's
 * vocabulary for "the request is invalid, here's why" (400, its message the reason), when the app threw it. A
 * mutation's rejection and a role's problems carry their list too, which the admin UI shows field by field; their
 * message is the list's, joined.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private final ErrorResponses responses;

    /**
     * Creates the handler.
     *
     * @param responses renders the responses
     */
    public ApiExceptionHandler(ErrorResponses responses) {
        this.responses = responses;
    }

    /**
     * Only one this app threw: its message is the app's own words. One from a library (or the JDK) would show the
     * library's, so it's a server error, logged and not shown.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Object> handleIllegalArgument(IllegalArgumentException e, HttpServletRequest request) {
        return ErrorResponses.thrownByThisApp(e)
                ? responses.render(request, HttpStatus.BAD_REQUEST, e.getMessage(), Map.of(), e)
                : responses.render(request, HttpStatus.INTERNAL_SERVER_ERROR, null, Map.of(), e);
    }


    /**
     * A path or query value that isn't of its parameter's type (an id that isn't a UUID): the request's fault. Says
     * which parameter, not the value or the conversion's own message.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<Object> handleTypeMismatch(MethodArgumentTypeMismatchException e, HttpServletRequest request) {
        return responses.render(request, HttpStatus.BAD_REQUEST, "Not a valid " + e.getName(), Map.of(), e);
    }

    @ExceptionHandler(SchemaConflictException.class)
    ResponseEntity<Object> handleSchemaConflict(SchemaConflictException e, HttpServletRequest request) {
        return responses.render(request, HttpStatus.CONFLICT, e.getMessage(), Map.of(), e);
    }

    /**
     * Every caller that doesn't handle it itself, e.g. ItemWriteService.startStateMachine/executeTransition via
     * ItemController: a rejection (validation or permission) is a 400 with its errors, never a bare 500.
     */
    @ExceptionHandler(MutationValidationException.class)
    ResponseEntity<Object> handleMutationValidation(MutationValidationException e, HttpServletRequest request) {
        return responses.render(request, HttpStatus.BAD_REQUEST, joined(e.errors().stream().map(ValidationError::message).toList()), Map.of("errors", e.errors()), e);
    }

    @ExceptionHandler(InvalidRoleException.class)
    ResponseEntity<Object> handleInvalidRole(InvalidRoleException e, HttpServletRequest request) {
        return responses.render(request, HttpStatus.BAD_REQUEST, joined(e.problems().stream().map(RoleValidator.Problem::message).toList()), Map.of("problems", e.problems()), e);
    }

    private static String joined(java.util.List<String> messages) {
        return String.join("; ", messages);
    }
}
