/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.runtime.startup.DomainInitializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

// Dedicated fixture for SelfLinkIntegrationTest -- a Person item type linked to itself two ways,
// the two shapes a same-type self-link can take: a "mother"/"children" link (two distinctly-named
// perspectives on the same entity) and a symmetric "sibling" link (one perspective, which both
// siblings share). See LinkMutationApplier and
// SchemaMutationValidation.requireConsistentPerspectiveTarget for what makes both possible now
// that schema_item_item_link_perspective's old UNIQUE(entity_id, link_definition_id) is gone.
@Component
@ConditionalOnProperty(prefix = "graph.test", name = "seed-data", havingValue = "true")
public class SelfLinkTestDomainInitializer implements DomainInitializer, ApplicationRunner {

    private UUID personTypeId;

    private final SchemaService schemaService;

    public SelfLinkTestDomainInitializer(SchemaService schemaService) {
        this.schemaService = schemaService;
    }

    @Override
    public void run(ApplicationArguments args) {
        initSchema(schemaService);
    }

    @Override
    public void initSchema(SchemaService schemaService) {
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(
                "SelfLinkPerson", "SelfLinkIntegrationTest fixture", List.of(), null, false, null)));
        personTypeId = findItem("SelfLinkPerson").id();

        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(personTypeId, "mother", "the mother of this person", 0, 1),
                new CreatePerspectiveDefinitionMutation(personTypeId, "children", "the children of this person", 0, null)))));

        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(personTypeId, "sibling", "the siblings of this person", 0, null)))));
    }

    private AdminItemDefinitionView findItem(String name) {
        return schemaService.getAdminSchema().items().stream()
                .filter(item -> item.name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    public UUID personTypeId() {
        return personTypeId;
    }
}
