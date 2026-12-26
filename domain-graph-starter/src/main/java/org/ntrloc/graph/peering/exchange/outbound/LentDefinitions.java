/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateTraitDefinitionMutation;
import org.springframework.lang.Nullable;

/**
 * A lent type or trait, as it arrives (Delivery.LentType, Delivery.LentTrait), in the terms the starter makes schema in.
 * For whatever receives what's lent: peering itself, and a HeldCopies.
 */
public final class LentDefinitions {

    private LentDefinitions() {
    }

    /**
     * A type as lent flat (placeholders, referenced): every property it lends is its own here.
     *
     * @param type the type, as lent
     * @return its definition here
     */
    public static CreateItemDefinitionMutation itemDefinition(Delivery.LentType type) {
        return new CreateItemDefinitionMutation(type.name(), type.description(), properties(type.properties()), null, false, null);
    }

    /**
     * A type as lent with its structure: its own properties and display-label pattern, on the local supertype and
     * traits it's built on. abstractType: sent as another type's supertype, not in its own right, so it's structure
     * only here.
     *
     * @param type the type, as lent
     * @param supertypeId its local supertype
     * @param traitIds its local traits
     * @param abstractType whether it's structure only here
     * @return its definition here
     */
    public static CreateItemDefinitionMutation itemDefinition(Delivery.LentType type, @Nullable UUID supertypeId, List<UUID> traitIds,
                                                              boolean abstractType) {
        return new CreateItemDefinitionMutation(type.name(), type.description(), properties(type.properties()), supertypeId, abstractType,
                type.displayLabelPattern(), traitIds);
    }

    /**
     * A trait as lent, as a definition here.
     *
     * @param trait the trait, as lent
     * @return its definition here
     */
    public static CreateTraitDefinitionMutation traitDefinition(Delivery.LentTrait trait) {
        return new CreateTraitDefinitionMutation(trait.name(), trait.description(), properties(trait.properties()));
    }

    /**
     * Each property's id at the source, by name: what lets a type already here be brought up to date. Null if any
     * property came without one (a peer too old to send them), so the type is only added to, as before.
     *
     * @param properties the properties, as lent
     * @return their ids at the source, by name, or null
     */
    public static @Nullable Map<String, UUID> propertyOrigins(List<Delivery.LentProperty> properties) {
        if (properties.stream().anyMatch(p -> p.originId() == null)) return null;
        Map<String, UUID> origins = new HashMap<>();
        properties.forEach(p -> origins.put(p.name(), p.originId()));
        return origins;
    }

    private static List<CreatePropertyDefinitionMutation> properties(List<Delivery.LentProperty> properties) {
        return properties.stream()
                .map(p -> new CreatePropertyDefinitionMutation(p.name(), p.description(), PropertyType.valueOf(p.type()),
                        PropertyCardinality.valueOf(p.cardinality()), PropertyUsage.valueOf(p.usage()), false))
                .toList();
    }
}
