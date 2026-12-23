/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateMachineView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminTransitionView;
import org.ntrloc.graph.configuration.schema.SchemaApplyingEvent;
import org.springframework.context.event.EventListener;
import org.springframework.expression.ParseException;
import org.springframework.expression.spel.SpelNode;
import org.springframework.expression.spel.ast.PropertyOrFieldReference;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A schema change is refused while it removes a property the schema itself still reads by name
 * (docs/ntrloc-schema-evolution-plan.md decision 15): a state machine guard, or a display label pattern. Both name
 * an item type's properties, so a property is read when a type that had it still has a guard or pattern naming it,
 * and no other property of that name has taken its place.
 */
@Component
class PropertyReferenceCheck {

    private final SpelExpressionParser parser = new SpelExpressionParser();

    @EventListener
    public void onSchemaApplying(SchemaApplyingEvent event) {
        Map<UUID, AdminPropertyDefinitionView> removed = event.removedProperties();
        if (removed.isEmpty()) return;
        Map<UUID, AdminItemDefinitionView> before = byId(event.before());
        Map<UUID, AdminItemDefinitionView> after = byId(event.schema());
        Set<String> guards = new TreeSet<>();
        Set<String> labels = new TreeSet<>();
        for (AdminItemDefinitionView type : after.values()) {
            AdminItemDefinitionView was = before.get(type.id());
            Set<String> names = was == null ? Set.of() : removedNames(was, type, removed);
            if (!names.isEmpty()) {
                guards.addAll(guardsReading(type, names));
                labelReading(type, after, names).ifPresent(labels::add);
            }
        }
        if (!guards.isEmpty()) {
            event.refuse("State machine guards still read what this change removes; change them first: " + String.join("; ", guards) + ".");
        }
        if (!labels.isEmpty()) {
            event.refuse("Display labels still name what this change removes; change them first: " + String.join("; ", labels) + ".");
        }
    }

    // The names of the properties the type had and lost, unless another of its properties now goes by that name.
    private static Set<String> removedNames(AdminItemDefinitionView was, AdminItemDefinitionView now, Map<UUID, AdminPropertyDefinitionView> removed) {
        Set<String> current = AdminSchemaView.properties(now).values().stream().map(AdminPropertyDefinitionView::name).collect(Collectors.toSet());
        Set<String> names = new HashSet<>();
        AdminSchemaView.properties(was).keySet().stream().filter(removed::containsKey).map(id -> removed.get(id).name())
                .filter(name -> !current.contains(name)).forEach(names::add);
        return names;
    }

    private static List<String> guardsReading(AdminItemDefinitionView type, Set<String> names) {
        List<AdminStateMachineView> machines = type.stateMachines() == null ? List.of() : type.stateMachines();
        return machines.stream().flatMap(machine -> machine.states().stream().map(AdminStateView::transitions).flatMap(List::stream)
                .flatMap(transition -> read(transition, names).stream()
                        .map(name -> "transition '" + transition.name() + "' in " + type.name() + "'s '" + machine.name() + "' reads '" + name + "'")))
                .toList();
    }

    private static List<String> read(AdminTransitionView transition, Set<String> names) {
        JsonNode guard = transition.guardCondition();
        if (guard == null || guard.isNull()) return List.of();
        return guard.findValues("propertyName").stream().map(JsonNode::asString).filter(names::contains).distinct().sorted().toList();
    }

    // The type's effective pattern is its own or its nearest supertype's; it's named after the type that set it.
    private Optional<String> labelReading(AdminItemDefinitionView type, Map<UUID, AdminItemDefinitionView> types, Set<String> names) {
        AdminItemDefinitionView owner = type;
        while (owner != null && owner.displayLabelPattern() == null) {
            owner = owner.supertypeId() == null ? null : types.get(owner.supertypeId());
        }
        if (owner == null || owner.displayLabelPattern().isBlank()) return Optional.empty();
        Set<String> named = new TreeSet<>(identifiers(owner.displayLabelPattern()));
        named.retainAll(names);
        if (named.isEmpty()) return Optional.empty();
        return Optional.of(owner.name() + "'s display label names " + named.stream().map(n -> "'" + n + "'").collect(Collectors.joining(", ")));
    }

    private Set<String> identifiers(String pattern) {
        Set<String> found = new HashSet<>();
        try {
            collect(parser.parseRaw(pattern).getAST(), found);
        } catch (ParseException _) {
            // A pattern that doesn't parse names nothing; projection already treats it as no label.
        }
        return found;
    }

    private static void collect(SpelNode node, Set<String> found) {
        if (node instanceof PropertyOrFieldReference reference) found.add(reference.getName());
        for (int i = 0; i < node.getChildCount(); i++) collect(node.getChild(i), found);
    }

    private static Map<UUID, AdminItemDefinitionView> byId(AdminSchemaView schema) {
        return schema.items().stream().collect(Collectors.toMap(AdminItemDefinitionView::id, Function.identity()));
    }
}
