/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.configuration.changeset.ChangesetService.ChangesetNotFoundException;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import jakarta.servlet.http.HttpServletRequest;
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
 * Resolves a ChangesetScope parameter from the request's {changesetId}, or from {sandboxId} for the changeset attached
 * to that sandbox: the changeset must be open and the user an admin. Anyone else gets a 404, the same as for a
 * changeset that doesn't exist. A change to an attached changeset addressed from live is refused (409): it's made in
 * its sandbox.
 */
@Component
public class ChangesetScopeResolver implements HandlerMethodArgumentResolver {

    private final ChangesetService changesetService;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the resolver.
     *
     * @param changesetService the registry
     * @param principalResolver who is asking
     */
    public ChangesetScopeResolver(ChangesetService changesetService, ExternalPrincipalResolver principalResolver) {
        this.changesetService = changesetService;
        this.principalResolver = principalResolver;
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == ChangesetScope.class;
    }

    @Override
    public ChangesetScope resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                      NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        @SuppressWarnings("unchecked")
        var pathVariables = (Map<String, String>) webRequest.getAttribute(
                HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        String changesetId = pathVariables == null ? null : pathVariables.get("changesetId");
        String sandboxId = pathVariables == null ? null : pathVariables.get("sandboxId");
        if (changesetId == null && sandboxId == null) {
            throw new IllegalStateException(parameter.getMethod() + " takes a ChangesetScope but its path has no {changesetId} or {sandboxId}");
        }
        var user = principalResolver.resolve(SecurityContextHolder.getContext().getAuthentication());
        if (sandboxId != null) {
            UUID sandbox = id(sandboxId);
            if (!user.isAdmin()) throw new ChangesetNotFoundException();
            UUID attached = changesetService.changesetIn(sandbox).orElseThrow(ChangesetNotFoundException::new);
            return new ChangesetScope(changesetService.openChangeset(attached, user), user, sandbox);
        }
        var scope = new ChangesetScope(changesetService.openChangeset(id(changesetId), user), user, null);
        if (!"GET".equals(((HttpServletRequest) webRequest.getNativeRequest()).getMethod())) {
            changesetService.requireWorkableFrom(scope.changeset(), null);
        }
        return scope;
    }

    private static UUID id(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new ChangesetNotFoundException();
        }
    }
}
