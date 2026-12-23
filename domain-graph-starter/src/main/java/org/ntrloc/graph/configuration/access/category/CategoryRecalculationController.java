/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.inventory.item.ledger.CategoryAttribution;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// Recalculating an item's categories on request (admins, under /api/admin): for an item last changed before
// its type's pipelines existed or changed. Answers with the categories added and removed, by name -- both
// empty when the pipelines already agree with what the item carries.
@RestController
@RequestMapping("/api/admin/items")
public class CategoryRecalculationController {

    public record Recalculation(List<String> added, List<String> removed) {}

    private final MutationRequestProcessor processor;
    private final ExternalPrincipalResolver principals;
    private final CategoryStoreReader categories;

    public CategoryRecalculationController(MutationRequestProcessor processor, ExternalPrincipalResolver principals,
                                           CategoryStoreReader categories) {
        this.processor = processor;
        this.principals = principals;
        this.categories = categories;
    }

    @PostMapping("/{itemId}/categories/recalculate")
    public Recalculation recalculate(@PathVariable UUID itemId, Authentication authentication) {
        NtrlocPrincipal principal = principals.resolve(authentication);
        if (!principal.isAdmin()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can recalculate an item's categories");
        return processor.recalculateCategories(itemId, principal)
                .map(this::describe)
                .orElse(new Recalculation(List.of(), List.of()));
    }

    private Recalculation describe(ItemUpdateEntry entry) {
        Map<UUID, String> names = categories.getAllCategories().stream()
                .collect(Collectors.toMap(CategoryStoreReader.CategoryRecord::id, CategoryStoreReader.CategoryRecord::name));
        return new Recalculation(namesOf(entry.categoriesAdded(), names), namesOf(entry.categoriesRemoved(), names));
    }

    private static List<String> namesOf(Set<CategoryAttribution> attributions, Map<UUID, String> names) {
        return attributions.stream().map(a -> names.getOrDefault(a.categoryId(), a.categoryId().toString())).sorted().toList();
    }
}
