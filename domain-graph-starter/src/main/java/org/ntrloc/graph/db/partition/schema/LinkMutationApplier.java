package org.ntrloc.graph.db.partition.schema;

import org.ntrloc.graph.db.partition.schema.definition.PropertyContainerKind;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DeleteLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.UpdatePerspectiveDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.event.SchemaChangeEvent;
import org.ntrloc.graph.db.partition.schema.repository.SchemaStore;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

// Applies link-definition mutations -- split out of SchemaService (see its own history).
@Component
class LinkMutationApplier {

    private final SchemaStore store;
    private final ApplicationEventPublisher eventPublisher;
    private final PropertyMutationApplier propertyMutationApplier;

    LinkMutationApplier(SchemaStore store, ApplicationEventPublisher eventPublisher, PropertyMutationApplier propertyMutationApplier) {
        this.store = store;
        this.eventPublisher = eventPublisher;
        this.propertyMutationApplier = propertyMutationApplier;
    }

    // Flat dispatch by design -- see ItemMutationApplier.apply()'s own comment for why: each
    // instanceof branch used to carry its nested loop/conditional logic inline, which is what
    // pushed this method's Cognitive Complexity to 19 (Sonar's S3776, limit 15). Delegating to a
    // private method per mutation type drops the outer nesting layer everything inside a branch
    // used to inherit.
    // refIdToEntityId: item types and traits created earlier in the batch, by refId, for a perspective's itemRefId.
    boolean apply(DefinitionMutation mutation, Map<String, UUID> refIdToEntityId) {
        switch (mutation) {
            case CreateLinkDefinitionMutation m -> applyCreate(m, refIdToEntityId);
            case DeleteLinkDefinitionMutation m -> applyDelete(m);
            case UpdatePerspectiveDefinitionMutation m -> applyUpdatePerspective(m);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void applyCreate(CreateLinkDefinitionMutation m, Map<String, UUID> refIdToEntityId) {
        UUID linkId = store.createLink();
        propertyMutationApplier.createContents(new SchemaStore.PropertyOwnerRef(PropertyContainerKind.LINK, linkId),
                m.properties(), m.groups(), "this link type");
        var perspectives = m.perspectives();
        List<UUID> itemIds = perspectives.stream().map(p -> resolveItemId(p, refIdToEntityId)).toList();
        // Every perspective is checked before any is written, so a failure leaves no half-built link.
        requireOneOrTwoPerspectives(perspectives, itemIds);
        for (int i = 0; i < perspectives.size(); i++) {
            SchemaMutationValidation.requireKnownItemOrTrait(store, itemIds.get(i));
            SchemaMutationValidation.requirePerspectiveNameAvailable(store, itemIds.get(i), perspectives.get(i).name(), linkId);
        }
        for (int i = 0; i < perspectives.size(); i++) {
            var perspective = perspectives.get(i);
            store.createPerspective(itemIds.get(i), linkId, perspective.name(), perspective.description(),
                    perspective.minCardinality(), perspective.maxCardinality(),
                    minimumOnCreate(perspective.minCardinality(), perspective.minimumOnCreate()),
                    maximumGoingForward(perspective.maxCardinality(), perspective.maximumGoingForward()));
        }
        eventPublisher.publishEvent(new SchemaChangeEvent.LinkTypeCreated(linkId));
    }

    // A link has two perspectives, what each side calls it -- or, when both sides call it the same (Product's
    // relatedProducts), one perspective the two share: a symmetric link. Two perspectives with one name on one
    // type would be that symmetric link in disguise, with a second perspective nothing could ever use.
    private static void requireOneOrTwoPerspectives(List<CreatePerspectiveDefinitionMutation> perspectives, List<UUID> itemIds) {
        if (perspectives.isEmpty() || perspectives.size() > 2) {
            throw new IllegalArgumentException("A link has two perspectives, or one when it's symmetric; got " + perspectives.size());
        }
        if (perspectives.size() == 2 && itemIds.get(0).equals(itemIds.get(1))
                && perspectives.get(0).name().equals(perspectives.get(1).name())) {
            throw new IllegalArgumentException("Both sides of this link call it '" + perspectives.get(0).name()
                    + "': make it a symmetric link, with that one perspective, or give the two sides different names");
        }
    }

    private static UUID resolveItemId(CreatePerspectiveDefinitionMutation perspective, Map<String, UUID> refIdToEntityId) {
        if ((perspective.itemId() == null) == (perspective.itemRefId() == null)) {
            throw new IllegalArgumentException("A link's perspective '" + perspective.name() + "' needs exactly one of itemId and itemRefId");
        }
        if (perspective.itemId() != null) return perspective.itemId();
        UUID itemId = refIdToEntityId.get(perspective.itemRefId());
        if (itemId == null) {
            throw new IllegalArgumentException("Unknown refId: " + perspective.itemRefId());
        }
        return itemId;
    }

    private void applyDelete(DeleteLinkDefinitionMutation m) {
        deleteLink(m.id());
    }

    // Deleting an item type or trait takes every link with an end at it along -- only once it's
    // not in use, so no link of these has any data.
    void deleteLinksTouching(UUID entityId) {
        store.linkIdsTouching(entityId).forEach(this::deleteLink);
    }

    private void deleteLink(UUID linkId) {
        store.deleteLink(linkId);
        eventPublisher.publishEvent(new SchemaChangeEvent.LinkTypeDeleted(linkId));
    }

    private void applyUpdatePerspective(UpdatePerspectiveDefinitionMutation m) {
        var existing = store.findPerspectiveById(m.id());
        if (!existing.name().equals(m.name())) {
            SchemaMutationValidation.requirePerspectiveNameAvailable(store, existing.entityId(), m.name(), m.id());
        }
        store.updatePerspective(m.id(), m.name(), m.description(), m.minCardinality(), m.maxCardinality(),
                minimumOnCreate(m.minCardinality(), m.minimumOnCreate()), maximumGoingForward(m.maxCardinality(), m.maximumGoingForward()));
    }

    // Going forward only means something for a limit that's there: no minimum, or no maximum, has none.
    private static boolean minimumOnCreate(@Nullable Integer min, @Nullable Boolean onCreate) {
        return Boolean.TRUE.equals(onCreate) && min != null && min > 0;
    }

    private static boolean maximumGoingForward(@Nullable Integer max, @Nullable Boolean goingForward) {
        return Boolean.TRUE.equals(goingForward) && max != null;
    }
}
