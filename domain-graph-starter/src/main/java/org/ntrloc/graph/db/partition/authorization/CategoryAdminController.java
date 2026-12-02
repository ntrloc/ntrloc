package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.repository.CategoryStoreReader;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;
import java.util.UUID;

// Category CRUD. Categories aren't schema_* tables, so these are direct writes, not staged into the
// schema editor's batched Save. Admins only, like everything under /api/admin (SecurityConfig).
@RestController
@RequestMapping("/api/admin/categories")
public class CategoryAdminController {

    private static final Set<String> VALID_SCOPE_KINDS = Set.of("ITEM_TYPE", "TRAIT", "LINK_PERSPECTIVE");

    public record CategoryView(UUID id, String name, String description, String scopeKind, UUID scopeId) {}

    public record CreateCategoryRequest(String name, String description, String scopeKind, UUID scopeId) {}

    public record UpdateCategoryRequest(String name, String description) {}

    private final CategoryStoreReader categoryReader;
    private final AccessService accessService;

    public CategoryAdminController(CategoryStoreReader categoryReader, AccessService accessService) {
        this.categoryReader = categoryReader;
        this.accessService = accessService;
    }

    @GetMapping
    List<CategoryView> listCategories() {
        return categoryReader.getAllCategories().stream()
                .map(m -> new CategoryView(m.id(), m.name(), m.description(), m.scopeKind(), m.scopeId()))
                .toList();
    }

    @PostMapping
    CategoryView createCategory(@RequestBody CreateCategoryRequest body) {
        if (body.name() == null || body.name().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name is required");
        }
        if (body.scopeKind() == null || !VALID_SCOPE_KINDS.contains(body.scopeKind())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "scopeKind must be one of: " + VALID_SCOPE_KINDS);
        }
        if (body.scopeId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "scopeId is required");
        }
        var category = accessService.createCategory(body.name(), body.description(), body.scopeKind(), body.scopeId());
        return new CategoryView(category.id(), category.name(), category.description(), category.scopeKind(), category.scopeId());
    }

    @PutMapping("/{id}")
    CategoryView updateCategory(@PathVariable UUID id, @RequestBody UpdateCategoryRequest body) {
        if (body.name() == null || body.name().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name is required");
        }
        var category = accessService.updateCategory(id, body.name(), body.description())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This category was deleted by someone else."));
        return new CategoryView(category.id(), category.name(), category.description(), category.scopeKind(), category.scopeId());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteCategory(@PathVariable UUID id) {
        accessService.deleteCategory(id);
    }
}
