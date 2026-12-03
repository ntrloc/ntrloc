package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.repository.CategoryStoreReader;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

// Categories in live, read-only: they change only through a changeset (/api/changesets/{id}/categories,
// docs/ntrloc-changesets-plan.md Phase 3). Admins only, like everything under /api/admin (SecurityConfig).
@RestController
@RequestMapping("/api/admin/categories")
public class CategoryAdminController {

    public record CategoryView(UUID id, String name, String description, String scopeKind, UUID scopeId) {}

    private final CategoryStoreReader categoryReader;

    public CategoryAdminController(CategoryStoreReader categoryReader) {
        this.categoryReader = categoryReader;
    }

    @GetMapping
    List<CategoryView> listCategories() {
        return categoryReader.getAllCategories().stream()
                .map(m -> new CategoryView(m.id(), m.name(), m.description(), m.scopeKind(), m.scopeId()))
                .toList();
    }
}
