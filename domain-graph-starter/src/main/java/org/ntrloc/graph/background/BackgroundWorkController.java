package org.ntrloc.graph.background;

import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

// The Operations screen's Background work card, admins only: what the system is working on, and what it couldn't do.
@RestController
public class BackgroundWorkController {

    public record BackgroundWork(List<CategoryRecalculationStore.Pass> recalculations, List<CategoryRecalculationStore.Failure> failures,
                                 List<SandboxWorkReport.SandboxWork> sandboxes) {}

    private final CategoryRecalculations recalculations;
    private final List<SandboxWorkReport> sandboxReports;
    private final ExternalPrincipalResolver principalResolver;

    public BackgroundWorkController(CategoryRecalculations recalculations, List<SandboxWorkReport> sandboxReports,
                                    ExternalPrincipalResolver principalResolver) {
        this.recalculations = recalculations;
        this.sandboxReports = List.copyOf(sandboxReports);
        this.principalResolver = principalResolver;
    }

    @GetMapping("/api/admin/operations/background-work")
    BackgroundWork backgroundWork(Authentication authentication) {
        if (!principalResolver.resolve(authentication).isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can see background work");
        }
        return new BackgroundWork(recalculations.passes(), recalculations.failures(),
                sandboxReports.stream().flatMap(r -> r.sandboxWork().stream()).toList());
    }
}
