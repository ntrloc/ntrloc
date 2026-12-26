/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import org.ntrloc.graph.configuration.schema.SchemaConflictException;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.mutation.CreateTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.ExpectTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.ImplementTraitMutation;
import org.ntrloc.graph.configuration.schema.mutation.RemoveTraitMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdateTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.SchemaChangeEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

// Applies trait-definition mutations -- split out of SchemaService (see its own history).
@Component
class TraitMutationApplier {

    private static final String ENTITY_KIND_TRAIT = "trait";

    private final SchemaStore store;
    private final ApplicationEventPublisher eventPublisher;
    private final PropertyMutationApplier propertyMutationApplier;
    private final LinkMutationApplier linkMutationApplier;
    private final BinaryLinkMutationApplier binaryLinkMutationApplier;

    TraitMutationApplier(SchemaStore store, ApplicationEventPublisher eventPublisher, PropertyMutationApplier propertyMutationApplier,
                        LinkMutationApplier linkMutationApplier, BinaryLinkMutationApplier binaryLinkMutationApplier) {
        this.store = store;
        this.eventPublisher = eventPublisher;
        this.propertyMutationApplier = propertyMutationApplier;
        this.linkMutationApplier = linkMutationApplier;
        this.binaryLinkMutationApplier = binaryLinkMutationApplier;
    }

    /** refIdToEntityId: a created trait's id, by its refId, for later mutations in the batch. */
    boolean apply(DefinitionMutation mutation, Map<String, UUID> refIdToEntityId) {
        switch (mutation) {
            case CreateTraitDefinitionMutation m -> {
                SchemaMutationValidation.requireTraitNameAvailable(store, m.name(), null);
                var trait = store.createTrait(m.name(), m.description());
                propertyMutationApplier.createContents(new SchemaStore.PropertyOwnerRef(PropertyContainerKind.TRAIT, trait.id()),
                        m.properties(), m.groups(), ENTITY_KIND_TRAIT + " '" + m.name() + "'");
                if (m.refId() != null) {
                    refIdToEntityId.put(m.refId(), trait.id());
                }
                eventPublisher.publishEvent(new SchemaChangeEvent.TraitCreated(trait.id()));
            }
            case UpdateTraitDefinitionMutation m -> {
                SchemaMutationValidation.requireTraitNameAvailable(store, m.name(), m.id());
                store.updateTrait(m.id(), m.name(), m.description());
            }
            case ExpectTraitDefinitionMutation m -> requireUnchanged(m);
            case DeleteTraitDefinitionMutation m -> {
                SchemaMutationValidation.requireTraitNotInUse(store, m.id());
                UUID removal = UUID.randomUUID();
                linkMutationApplier.removeLinksTouching(m.id(), removal);
                binaryLinkMutationApplier.removeBinaryLinksTouching(m.id(), removal);
                store.removeTrait(m.id(), removal);
            }
            case ImplementTraitMutation m -> {
                if (store.getAllTraits().stream().noneMatch(t -> t.id().equals(m.traitId()))) {
                    throw new IllegalArgumentException("Unknown trait: " + m.traitId());
                }
                SchemaMutationValidation.requireTraitMembersAvailable(store, m.itemId(), m.traitId());
                store.implementTrait(m.itemId(), m.traitId());
            }
            case RemoveTraitMutation m -> store.unimplementTrait(m.itemId(), m.traitId());
            default -> {
                return false;
            }
        }
        return true;
    }

    private void requireUnchanged(ExpectTraitDefinitionMutation m) {
        var row = store.lockTrait(m.id())
                .orElseThrow(() -> new SchemaConflictException("This trait was deleted by someone else."));
        boolean unchanged = row.name().equals(m.name()) && Objects.equals(blankToNull(row.description()), blankToNull(m.description()));
        if (!unchanged) {
            throw new SchemaConflictException("Trait " + row.name() + " was changed by someone else while you were editing it.");
        }
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
