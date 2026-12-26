/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.problem;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** The Operations screen's Problems card, admins only. */
@RestController
@RequestMapping("/api/admin/operations/problems")
public class OperationalProblemsController {

    /**
     * A problem as sent.
     *
     * @param key the problem's key
     * @param area the area's id
     * @param areaLabel the area as an admin knows it
     * @param kind area and kind ("peering.messageRefused")
     * @param severity an alert or a notice
     * @param since when it started
     * @param actions what an admin can do about it now
     * @param view what any screen can show
     * @param fields the kind's own record components, for a screen with a layout of its own for it
     */
    public record SentProblem(String key, String area, String areaLabel, String kind, OperationalProblem.Severity severity, Instant since,
                              List<ProblemAction> actions, ProblemView view, JsonNode fields) {
    }

    private final OperationalProblemsService problems;
    private final ExternalPrincipalResolver principalResolver;
    private final ObjectMapper objectMapper;

    /**
     * Creates the controller.
     *
     * @param problems every area's problems
     * @param principalResolver who is asking
     * @param objectMapper turns a problem's own fields into JSON
     */
    public OperationalProblemsController(OperationalProblemsService problems, ExternalPrincipalResolver principalResolver, ObjectMapper objectMapper) {
        this.problems = problems;
        this.principalResolver = principalResolver;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    List<SentProblem> problems(Authentication authentication) {
        admin(authentication);
        return problems.current().stream()
                .map(r -> new SentProblem(r.problem().key(), r.area(), r.areaLabel(), r.kind(), r.problem().severity(), r.problem().since(), r.problem().actions(),
                        r.problem().view(), objectMapper.valueToTree(r.problem())))
                .toList();
    }

    @PostMapping("/{key}/actions/{actionId}")
    ResponseEntity<Void> act(@PathVariable String key, @PathVariable String actionId, Authentication authentication) {
        problems.act(key, actionId, admin(authentication));
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(OperationalProblemsService.ProblemChangedException.class)
    ResponseEntity<Map<String, String>> changed(OperationalProblemsService.ProblemChangedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", e.getMessage()));
    }

    private NtrlocPrincipal admin(Authentication authentication) {
        NtrlocPrincipal principal = principalResolver.resolve(authentication);
        if (!principal.isAdmin()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can see the server's problems");
        return principal;
    }
}
