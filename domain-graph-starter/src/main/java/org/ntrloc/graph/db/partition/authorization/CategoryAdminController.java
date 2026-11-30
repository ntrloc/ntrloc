package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryStoreReader;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// Category CRUD -- deliberately its own controller, separate from AccessAdminController (which
// covers type-level grants only), since the category/grant admin surface is expected to keep growing
// (see docs/ntrloc-marker-admin-ui-design-notes.md). Categories live outside the schema-mutation batch
// system entirely (authorization_category isn't a schema_* table, CategoryStore.createCategory
// is a direct, immediate INSERT) -- so unlike
// item types/traits, category creation here is a direct write, not staged into
// schemaViewModel.collectMutations()'s batched Save.
@RestController
@RequestMapping("/api/admin/categories")
public class CategoryAdminController {

    private static final Set<String> VALID_SCOPE_KINDS = Set.of("ITEM_TYPE", "TRAIT", "LINK_PERSPECTIVE");

    public record CategoryView(UUID id, String name, String description, String scopeKind, UUID scopeId) {}

    public record CreateCategoryRequest(String name, String description, String scopeKind, UUID scopeId) {}

    public record UpdateCategoryRequest(String name, String description) {}

    public record PrincipalRef(UUID id, String name) {}

    public record CategoryGrantPrincipalsView(List<PrincipalRef> groups, List<PrincipalRef> users) {}

    private final CategoryStoreReader categoryReader;
    private final GrantStoreReader grantReader;
    private final AccessService accessService;
    private final UserStore userStore;
    private final UserGroupStore userGroupStore;
    private final ExternalPrincipalResolver principalResolver;

    public CategoryAdminController(CategoryStoreReader categoryReader, GrantStoreReader grantReader, AccessService accessService,
                                  UserStore userStore, UserGroupStore userGroupStore, ExternalPrincipalResolver principalResolver) {
        this.categoryReader = categoryReader;
        this.grantReader = grantReader;
        this.accessService = accessService;
        this.userStore = userStore;
        this.userGroupStore = userGroupStore;
        this.principalResolver = principalResolver;
    }

    @GetMapping
    List<CategoryView> listCategories(Authentication authentication) {
        requireAdmin(authentication);
        return categoryReader.getAllCategories().stream()
                .map(m -> new CategoryView(m.id(), m.name(), m.description(), m.scopeKind(), m.scopeId()))
                .toList();
    }

    @PostMapping
    CategoryView createCategory(@RequestBody CreateCategoryRequest body, Authentication authentication) {
        requireAdmin(authentication);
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
    CategoryView updateCategory(@PathVariable UUID id, @RequestBody UpdateCategoryRequest body, Authentication authentication) {
        requireAdmin(authentication);
        if (body.name() == null || body.name().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name is required");
        }
        var category = accessService.updateCategory(id, body.name(), body.description())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This category was deleted by someone else."));
        return new CategoryView(category.id(), category.name(), category.description(), category.scopeKind(), category.scopeId());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteCategory(@PathVariable UUID id, Authentication authentication) {
        requireAdmin(authentication);
        accessService.deleteCategory(id);
    }

    // Which groups and users have their own category_grant row for this category -- a row exists the
    // moment any of the six grant categories is first set on a principal (see ensureCategoryGrant),
    // regardless of what's actually granted under it, so this is exactly "who to show in the Item
    // Type perspective's UserGroup grants / User grants trees" (a connector-only group pulled in for
    // hierarchy has no row here; it still renders, just with nothing of its own to show).
    @GetMapping("/{categoryId}/grants")
    CategoryGrantPrincipalsView getCategoryGrantPrincipals(@PathVariable UUID categoryId,
                                                        Authentication authentication) {
        requireAdmin(authentication);
        var groupNames = userGroupStore.listUserGroups().stream()
                .collect(Collectors.toMap(g -> g.id(), g -> g.name()));
        var userNames = userStore.listUsers().stream()
                .collect(Collectors.toMap(UserStore.UserRow::id, UserStore.UserRow::displayName));

        List<PrincipalRef> groups = new ArrayList<>();
        List<PrincipalRef> users = new ArrayList<>();
        for (var grant : grantReader.getAllCategoryGrants()) {
            if (!grant.categoryId().equals(categoryId)) continue;
            if ("USER_GROUP".equals(grant.principalType()) && groupNames.containsKey(grant.principalId())) {
                groups.add(new PrincipalRef(grant.principalId(), groupNames.get(grant.principalId())));
            } else if ("USER".equals(grant.principalType()) && userNames.containsKey(grant.principalId())) {
                users.add(new PrincipalRef(grant.principalId(), userNames.get(grant.principalId())));
            }
        }
        return new CategoryGrantPrincipalsView(groups, users);
    }

    private void requireAdmin(Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        if (!principal.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can manage categories");
        }
    }
}
