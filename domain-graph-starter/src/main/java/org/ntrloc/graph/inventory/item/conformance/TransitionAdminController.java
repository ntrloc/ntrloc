/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/** An item type's open transitions and how far each has come, for the Schema screen; admins only. */
@RestController
public class TransitionAdminController {

    private final TransitionProgress progress;
    private final SchemaService schemaService;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param progress how far each transition has come
     * @param schemaService reads the schema
     * @param principalResolver who is asking
     */
    public TransitionAdminController(TransitionProgress progress, SchemaService schemaService, ExternalPrincipalResolver principalResolver) {
        this.progress = progress;
        this.schemaService = schemaService;
        this.principalResolver = principalResolver;
    }

    @GetMapping("/api/admin/schema/item-types/{itemTypeId}/transitions")
    List<TransitionProgress.Progress> transitions(@PathVariable UUID itemTypeId, Authentication authentication) {
        if (!principalResolver.resolve(authentication).isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can see an item type's transitions");
        }
        if (schemaService.getAdminSchema().items().stream().noneMatch(t -> t.id().equals(itemTypeId))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such item type");
        }
        return progress.forType(itemTypeId);
    }
}
