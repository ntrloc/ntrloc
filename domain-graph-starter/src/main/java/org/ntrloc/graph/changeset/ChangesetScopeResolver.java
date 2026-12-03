package org.ntrloc.graph.changeset;

import org.ntrloc.graph.changeset.ChangesetService.ChangesetNotFoundException;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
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

// Resolves a ChangesetScope parameter from the request's {changesetId}: the changeset must be open and the user an
// admin. Anyone else gets a 404, the same as for a changeset that doesn't exist.
@Component
public class ChangesetScopeResolver implements HandlerMethodArgumentResolver {

    private final ChangesetService changesetService;
    private final ExternalPrincipalResolver principalResolver;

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
        if (changesetId == null) {
            throw new IllegalStateException(parameter.getMethod() + " takes a ChangesetScope but its path has no {changesetId}");
        }
        UUID id;
        try {
            id = UUID.fromString(changesetId);
        } catch (IllegalArgumentException e) {
            throw new ChangesetNotFoundException();
        }
        var user = principalResolver.resolve(SecurityContextHolder.getContext().getAuthentication());
        return new ChangesetScope(changesetService.openChangeset(id, user), user);
    }
}
