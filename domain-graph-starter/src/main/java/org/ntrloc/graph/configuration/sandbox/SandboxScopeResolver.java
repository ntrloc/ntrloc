/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import org.ntrloc.graph.configuration.sandbox.SandboxService.SandboxNotFoundException;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;
import java.util.UUID;

/**
 * Resolves a SandboxScope parameter from the request's {sandboxId}: the sandbox must be open and the user an admin or
 * one of its participants. Anyone else gets a 404, the same as for a sandbox that doesn't exist.
 */
@Component
public class SandboxScopeResolver implements HandlerMethodArgumentResolver {

    private final SandboxService sandboxService;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the resolver.
     *
     * @param sandboxService finds open sandboxes
     * @param principalResolver who is asking
     */
    public SandboxScopeResolver(SandboxService sandboxService, ExternalPrincipalResolver principalResolver) {
        this.sandboxService = sandboxService;
        this.principalResolver = principalResolver;
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == SandboxScope.class;
    }

    @Override
    public SandboxScope resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                      NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        @SuppressWarnings("unchecked")
        var pathVariables = (Map<String, String>) webRequest.getAttribute(
                HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        String sandboxId = pathVariables == null ? null : pathVariables.get("sandboxId");
        if (sandboxId == null) {
            throw new IllegalStateException(parameter.getMethod() + " takes a SandboxScope but its path has no {sandboxId}");
        }
        UUID id;
        try {
            id = UUID.fromString(sandboxId);
        } catch (IllegalArgumentException e) {
            throw new SandboxNotFoundException();
        }
        var user = principalResolver.resolve(SecurityContextHolder.getContext().getAuthentication());
        return new SandboxScope(sandboxService.openSandbox(id, user), user);
    }
}
