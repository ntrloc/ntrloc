package org.ntrloc.graph.db.partition.schema;

import org.ntrloc.graph.db.partition.binary.schema.BinarySchema;
import org.ntrloc.graph.db.partition.binary.schema.BinarySchemaService;
import org.ntrloc.graph.db.partition.binary.schema.BinaryTrait;
import org.ntrloc.graph.db.partition.binary.schema.BinaryType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyContainerKind;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateBinaryLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DeleteBinaryLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.UpdateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.event.SchemaChangeEvent;
import org.ntrloc.graph.db.partition.schema.repository.SchemaStore;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * Applies item–binary link definition mutations (docs/ntrloc-binary-space-plan.md §5.3). A link type has one perspective,
 * its item end, which may name the binary type or trait the link accepts (none: any binary).
 */
@Component
class BinaryLinkMutationApplier {

    private final SchemaStore store;
    private final PropertyMutationApplier propertyMutationApplier;
    private final BinarySchemaService binarySchema;
    private final ApplicationEventPublisher eventPublisher;

    BinaryLinkMutationApplier(SchemaStore store, PropertyMutationApplier propertyMutationApplier, BinarySchemaService binarySchema,
                              ApplicationEventPublisher eventPublisher) {
        this.store = store;
        this.propertyMutationApplier = propertyMutationApplier;
        this.binarySchema = binarySchema;
        this.eventPublisher = eventPublisher;
    }

    // refIdToEntityId: item types and traits created earlier in the batch, by refId, for a perspective's itemRefId.
    boolean apply(DefinitionMutation mutation, Map<String, UUID> refIdToEntityId) {
        switch (mutation) {
            case CreateBinaryLinkDefinitionMutation m -> applyCreate(m, refIdToEntityId);
            case UpdateBinaryLinkPerspectiveDefinitionMutation m -> applyUpdate(m);
            case DeleteBinaryLinkDefinitionMutation m -> applyDelete(m);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void applyCreate(CreateBinaryLinkDefinitionMutation m, Map<String, UUID> refIdToEntityId) {
        var perspective = m.perspective();
        if (perspective == null) throw new IllegalArgumentException("A binary link needs its perspective");
        UUID entityId = entityId(perspective, refIdToEntityId);
        SchemaMutationValidation.requireKnownItemOrTrait(store, entityId);
        requireLimits(perspective.name(), perspective.minCardinality(), perspective.maxCardinality());
        UUID acceptsId = accepted(perspective.accepts());
        requireMetByWhatItemsHold(null, entityId, perspective.name(), perspective.minCardinality(), null, null);
        UUID linkId = store.createBinaryLink();
        SchemaMutationValidation.requireBinaryLinkPerspectiveNameAvailable(store, entityId, perspective.name(), linkId);
        propertyMutationApplier.createContents(new SchemaStore.PropertyOwnerRef(PropertyContainerKind.BINARY_LINK, linkId),
                m.properties(), m.groups(), "binary link '" + perspective.name() + "'");
        store.createBinaryLinkPerspective(entityId, linkId, perspective.name(), perspective.description(),
                perspective.minCardinality(), perspective.maxCardinality(), acceptsId);
        eventPublisher.publishEvent(new SchemaChangeEvent.BinaryLinkTypeCreated(linkId));
    }

    private void applyUpdate(UpdateBinaryLinkPerspectiveDefinitionMutation m) {
        var existing = store.findBinaryLinkPerspective(m.id())
                .orElseThrow(() -> new IllegalArgumentException("No binary link perspective " + m.id()));
        if (!existing.name().equals(m.name())) {
            SchemaMutationValidation.requireBinaryLinkPerspectiveNameAvailable(store, existing.entityId(), m.name(), m.id());
        }
        requireLimits(m.name(), m.minCardinality(), m.maxCardinality());
        UUID acceptsId = accepted(m.accepts());
        requireMetByWhatItemsHold(m.id(), existing.entityId(), m.name(), m.minCardinality(), m.maxCardinality(), acceptsId);
        store.updateBinaryLinkPerspective(m.id(), m.name(), m.description(), m.minCardinality(), m.maxCardinality(), acceptsId);
    }

    // Item–binary links have no revisions or going-forward limits yet, so limits and what a binary link accepts change only
    // where every item already meets them (perspectiveId null: a new binary link, which every item holds none through).
    private void requireMetByWhatItemsHold(@Nullable UUID perspectiveId, UUID entityId, String name, Integer min, @Nullable Integer max,
                                           @Nullable UUID acceptsId) {
        long holdingFewer = store.itemsHoldingFewer(SchemaMutationValidation.itemTypesHaving(store, entityId), perspectiveId, min);
        if (holdingFewer > 0) {
            throw new IllegalArgumentException("Binary link '" + name + "' can't need at least " + min + ": " + holdingFewer
                    + " item(s) hold fewer");
        }
        if (perspectiveId == null) return;
        int most = store.mostBinariesHeld(perspectiveId);
        if (max != null && most > max) {
            throw new IllegalArgumentException("Binary link '" + name + "' can't hold at most " + max + ": an item holds " + most);
        }
        if (acceptsId != null) {
            BinarySchema schema = binarySchema.schema();
            boolean all = store.binaryTypesHeld(perspectiveId).stream()
                    .allMatch(typeId -> schema.type(typeId).map(t -> schema.has(t, acceptsId)).orElse(false));
            if (!all) {
                throw new IllegalArgumentException("Binary link '" + name + "' can't take only '" + schema.entityName(acceptsId).orElse("?")
                        + "': items hold other binaries through it");
            }
        }
    }

    private void applyDelete(DeleteBinaryLinkDefinitionMutation m) {
        if (!store.getAllBinaryLinkIds().contains(m.id())) throw new IllegalArgumentException("No binary link " + m.id());
        store.removeBinaryLink(m.id(), UUID.randomUUID());
    }

    // Removing an item type or trait takes every binary link with its end there along, as part of the same removal.
    void removeBinaryLinksTouching(UUID entityId, UUID removal) {
        store.binaryLinkIdsTouching(entityId).forEach(linkId -> store.removeBinaryLink(linkId, removal));
    }

    private static UUID entityId(CreateBinaryLinkPerspectiveDefinitionMutation perspective, Map<String, UUID> refIdToEntityId) {
        if ((perspective.itemId() == null) == (perspective.itemRefId() == null)) {
            throw new IllegalArgumentException("Binary link '" + perspective.name() + "' needs exactly one of itemId and itemRefId");
        }
        if (perspective.itemId() != null) return perspective.itemId();
        UUID entityId = refIdToEntityId.get(perspective.itemRefId());
        if (entityId == null) throw new IllegalArgumentException("Unknown refId: " + perspective.itemRefId());
        return entityId;
    }

    private static void requireLimits(String name, @Nullable Integer min, @Nullable Integer max) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("A binary link needs a name");
        if (min == null || min < 0) throw new IllegalArgumentException("Binary link '" + name + "' needs a minimum of 0 or more");
        if (max != null && max < min) {
            throw new IllegalArgumentException("Binary link '" + name + "' has a maximum (" + max + ") below its minimum (" + min + ")");
        }
    }

    // The binary type or trait a link accepts, by name; none named, any binary.
    private @Nullable UUID accepted(@Nullable String accepts) {
        if (accepts == null || accepts.isBlank()) return null;
        BinarySchema schema = binarySchema.schema();
        return schema.type(accepts).map(BinaryType::id)
                .or(() -> schema.trait(accepts).map(BinaryTrait::id))
                .orElseThrow(() -> new IllegalArgumentException("No binary type or trait '" + accepts + "'"));
    }
}
