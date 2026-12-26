/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.error;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * /error, in place of Spring Boot's: every error not answered on the spot (an exception no handler took, a status sent
 * with sendError, from a controller, Spring or the security filters) is rendered here, by ErrorResponses.
 */
@Controller
public class ErrorPageController implements ErrorController {

    private final ErrorResponses responses;

    /**
     * Creates the controller.
     *
     * @param responses renders the responses
     */
    public ErrorPageController(ErrorResponses responses) {
        this.responses = responses;
    }

    @RequestMapping("/error")
    ResponseEntity<Object> error(HttpServletRequest request) {
        Throwable exception = exception(request);
        String reason = exception instanceof ResponseStatusException e ? e.getReason() : (String) request.getAttribute(ErrorResponses.REASON);
        return responses.render(request, status(request), reason, Map.of(), exception);
    }

    private static HttpStatus status(HttpServletRequest request) {
        Object code = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        HttpStatus status = code instanceof Integer i ? HttpStatus.resolve(i) : null;
        return status == null ? HttpStatus.INTERNAL_SERVER_ERROR : status;
    }

    private static Throwable exception(HttpServletRequest request) {
        Object e = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
        if (e == null) e = request.getAttribute(DispatcherServlet.EXCEPTION_ATTRIBUTE);
        return e instanceof Throwable t ? t : null;
    }
}
