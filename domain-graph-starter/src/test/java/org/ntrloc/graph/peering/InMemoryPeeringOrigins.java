package org.ntrloc.graph.peering;

import org.ntrloc.graph.peering.exchange.inbound.PeeringOriginWriter;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * The starter's tests' peering origins: in memory, standing in for a peering implementation's tables (PeeringOriginStore
 * stores them for real, and is tested itself). Writes are undone if the transaction they're made in rolls back,
 * as they would be in a table. A removed lent type stays mapped, so it's still known as lent.
 */
@Component
public class InMemoryPeeringOrigins implements PeeringOrigins, PeeringOriginWriter {

    private record TypeOrigin(ForeignOrigin origin, LentKind kind) {
    }

    private final Map<UUID, TypeOrigin> types = new ConcurrentHashMap<>();
    private final Map<UUID, ForeignOrigin> items = new ConcurrentHashMap<>();
    private final Map<UUID, ForeignOrigin> traits = new ConcurrentHashMap<>();
    private final Map<UUID, ForeignOrigin> properties = new ConcurrentHashMap<>();
    private final Map<UUID, ForeignOrigin> links = new ConcurrentHashMap<>();
    private final ObjectProvider<SchemaService> schemaService;

    public InMemoryPeeringOrigins(ObjectProvider<SchemaService> schemaService) {
        this.schemaService = schemaService;
    }

    @Override
    public Optional<ForeignOrigin> typeOrigin(UUID itemTypeId) {
        return Optional.ofNullable(types.get(itemTypeId)).map(TypeOrigin::origin);
    }

    @Override
    public Optional<UUID> localTypeId(ForeignOrigin origin) {
        return types.entrySet().stream().filter(e -> e.getValue().origin().equals(origin)).map(Map.Entry::getKey).findFirst();
    }

    @Override
    public Optional<LentKind> kind(UUID itemTypeId) {
        return Optional.ofNullable(types.get(itemTypeId)).map(TypeOrigin::kind);
    }

    @Override
    public Optional<ForeignOrigin> itemOrigin(UUID itemId) {
        return Optional.ofNullable(items.get(itemId));
    }

    @Override
    public Map<UUID, ForeignOrigin> itemOrigins(Collection<UUID> itemIds) {
        Map<UUID, ForeignOrigin> found = new HashMap<>();
        itemIds.forEach(id -> {
            ForeignOrigin origin = items.get(id);
            if (origin != null) found.put(id, origin);
        });
        return found;
    }

    @Override
    public Optional<UUID> localItemId(ForeignOrigin origin) {
        return items.entrySet().stream().filter(e -> e.getValue().equals(origin)).map(Map.Entry::getKey).findFirst();
    }

    @Override
    public List<UUID> proxiesFrom(String source) {
        return items.entrySet().stream().filter(e -> e.getValue().source().equals(source)).map(Map.Entry::getKey).sorted().toList();
    }

    @Override
    public List<UUID> lentTypesFrom(String source) {
        Map<UUID, String> live = new HashMap<>();
        schemaService.getObject().getAdminSchema().items().forEach(t -> live.put(t.id(), t.name()));
        return types.entrySet().stream()
                .filter(e -> e.getValue().origin().source().equals(source) && live.containsKey(e.getKey()))
                .map(Map.Entry::getKey)
                .sorted(Comparator.comparing(live::get))
                .toList();
    }

    @Override
    public void recordTypeOrigin(UUID itemTypeId, ForeignOrigin origin, LentKind kind) {
        if (types.containsKey(itemTypeId) || localTypeId(origin).isPresent()) {
            throw new IllegalStateException("Type " + itemTypeId + " or origin " + origin + " is already mapped");
        }
        types.put(itemTypeId, new TypeOrigin(origin, kind));
        Rollbacks.onRollback(() -> types.remove(itemTypeId));
    }

    @Override
    public void setTypeKind(UUID itemTypeId, LentKind kind) {
        TypeOrigin before = types.get(itemTypeId);
        if (before == null) return;
        types.put(itemTypeId, new TypeOrigin(before.origin(), kind));
        Rollbacks.onRollback(() -> types.put(itemTypeId, before));
    }

    @Override
    public void remapTypeOrigin(ForeignOrigin origin, UUID itemTypeId, LentKind kind) {
        Optional<UUID> before = localTypeId(origin);
        before.ifPresent(types::remove);
        types.put(itemTypeId, new TypeOrigin(origin, kind));
        Rollbacks.onRollback(() -> {
            types.remove(itemTypeId);
            before.ifPresent(id -> types.put(id, new TypeOrigin(origin, kind)));
        });
    }

    @Override
    public Optional<ForeignOrigin> traitOrigin(UUID traitId) {
        return Optional.ofNullable(traits.get(traitId));
    }

    @Override
    public Optional<UUID> localTraitId(ForeignOrigin origin) {
        return traits.entrySet().stream().filter(e -> e.getValue().equals(origin)).map(Map.Entry::getKey).findFirst();
    }

    @Override
    public List<UUID> lentTraitsFrom(String source) {
        Map<UUID, String> live = new HashMap<>();
        schemaService.getObject().getAdminSchema().traits().forEach(t -> live.put(t.id(), t.name()));
        return traits.entrySet().stream()
                .filter(e -> e.getValue().source().equals(source) && live.containsKey(e.getKey()))
                .map(Map.Entry::getKey)
                .sorted(Comparator.comparing(live::get))
                .toList();
    }

    @Override
    public void recordTraitOrigin(UUID traitId, ForeignOrigin origin) {
        if (traits.containsKey(traitId) || localTraitId(origin).isPresent()) {
            throw new IllegalStateException("Trait " + traitId + " or origin " + origin + " is already mapped");
        }
        traits.put(traitId, origin);
        Rollbacks.onRollback(() -> traits.remove(traitId));
    }

    @Override
    public void remapTraitOrigin(ForeignOrigin origin, UUID traitId) {
        Optional<UUID> before = localTraitId(origin);
        before.ifPresent(traits::remove);
        traits.put(traitId, origin);
        Rollbacks.onRollback(() -> {
            traits.remove(traitId);
            before.ifPresent(id -> traits.put(id, origin));
        });
    }

    @Override
    public Optional<ForeignOrigin> propertyOrigin(UUID propertyId) {
        return Optional.ofNullable(properties.get(propertyId));
    }

    @Override
    public Optional<UUID> localPropertyId(ForeignOrigin origin) {
        return properties.entrySet().stream().filter(e -> e.getValue().equals(origin)).map(Map.Entry::getKey).findFirst();
    }

    @Override
    public void recordPropertyOrigin(UUID propertyId, ForeignOrigin origin) {
        Map<UUID, ForeignOrigin> before = new HashMap<>(properties);
        properties.entrySet().removeIf(e -> e.getValue().equals(origin));
        properties.put(propertyId, origin);
        Rollbacks.onRollback(() -> {
            properties.clear();
            properties.putAll(before);
        });
    }

    @Override
    public Optional<ForeignOrigin> linkOrigin(UUID linkId) {
        return Optional.ofNullable(links.get(linkId));
    }

    @Override
    public Optional<UUID> localLinkId(ForeignOrigin origin) {
        return links.entrySet().stream().filter(e -> e.getValue().equals(origin)).map(Map.Entry::getKey).findFirst();
    }

    @Override
    public void recordLinkOrigin(UUID linkId, ForeignOrigin origin) {
        links.put(linkId, origin);
        Rollbacks.onRollback(() -> links.remove(linkId));
    }

    @Override
    public void forgetLinkOrigin(UUID linkId) {
        ForeignOrigin before = links.remove(linkId);
        if (before != null) Rollbacks.onRollback(() -> links.put(linkId, before));
    }

    @Override
    public void recordItemOrigin(UUID itemId, ForeignOrigin origin) {
        if (items.containsKey(itemId) || localItemId(origin).isPresent()) {
            throw new IllegalStateException("Item " + itemId + " or origin " + origin + " is already mapped");
        }
        items.put(itemId, origin);
        Rollbacks.onRollback(() -> items.remove(itemId));
    }

    @Override
    public void forgetItemOrigin(UUID itemId) {
        ForeignOrigin before = items.remove(itemId);
        if (before != null) Rollbacks.onRollback(() -> items.put(itemId, before));
    }
}
