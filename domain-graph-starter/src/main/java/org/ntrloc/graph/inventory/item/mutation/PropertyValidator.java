/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.ValidationError;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.ntrloc.graph.configuration.schema.list.ControlledListService;
import org.ntrloc.graph.configuration.schema.type.PropertyValues;
import org.ntrloc.graph.configuration.schema.revision.StructuralDefinitions.Kind;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions.Judgement;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyGroupView;
import org.springframework.stereotype.Component;

// Everything MutationRequestProcessor checks about a mutation's properties payload: resolving names to
// ids, each value's type/cardinality/controlled list/binary content, required
// properties, and per-property write permission. Problems are added to the caller's error list, in
// the processor's accumulate-everything style.
@Component
class PropertyValidator {

    private static final String QUOTE = "'";

    private final SchemaService schemaService;
    private final ControlledListService controlledListService;
    private final ItemRevisions itemRevisions;
    private final LinkRevisions linkRevisions;

    PropertyValidator(SchemaService schemaService, ControlledListService controlledListService, ItemRevisions itemRevisions,
                      LinkRevisions linkRevisions) {
        this.schemaService = schemaService;
        this.controlledListService = controlledListService;
        this.itemRevisions = itemRevisions;
        this.linkRevisions = linkRevisions;
    }

    private PropertyScope itemScope(UUID itemTypeId) {
        return schemaService.getAdminSchema().items().stream()
                .filter(item -> item.id().equals(itemTypeId))
                .findFirst()
                .map(item -> PropertyScope.of(item.properties(), item.groups()))
                .orElse(PropertyScope.of(List.of(), List.of()));
    }

    Map<UUID, Object> resolveItemPropertyIds(UUID itemTypeId, Map<String, Object> propertiesByName, String path, List<ValidationError> errors) {
        return resolvePropertyIds(propertiesByName, itemScope(itemTypeId), path, errors, true, new HashMap<>());
    }

    // An existing item's values are judged by its structural revision, not by the schema as it is now
    // (checkItemWrite), so this only resolves names (which carry across revisions) to ids, noting each one's path.
    Map<UUID, Object> resolveItemUpdatePropertyIds(UUID itemTypeId, Map<String, Object> propertiesByName, String path,
                                                   List<ValidationError> errors, Map<UUID, String> paths) {
        return resolvePropertyIds(propertiesByName, itemScope(itemTypeId), path, errors, false, paths);
    }

    private PropertyScope linkScope(UUID linkTypeId) {
        return schemaService.getAdminSchema().links().stream()
                .filter(link -> link.id().equals(linkTypeId))
                .findFirst()
                .map(link -> PropertyScope.of(link.properties(), link.groups()))
                .orElse(PropertyScope.of(List.of(), List.of()));
    }

    Map<UUID, Object> resolveLinkPropertyIds(UUID linkTypeId, Map<String, Object> propertiesByName, String path, List<ValidationError> errors) {
        return resolvePropertyIds(propertiesByName, linkScope(linkTypeId), path, errors, true, new HashMap<>());
    }

    // Link counterpart to checkRequiredItemProperties, scoped via linkScope.
    void checkRequiredLinkProperties(UUID linkTypeId, Map<String, Object> propertiesByName, String path, List<ValidationError> errors) {
        checkRequiredProperties(linkScope(linkTypeId), propertiesByName, path, errors);
    }

    // As resolveItemUpdatePropertyIds: an existing link's values are judged by its own revision (checkLinkWrite).
    Map<UUID, Object> resolveLinkUpdatePropertyIds(UUID linkTypeId, Map<String, Object> propertiesByName, String path,
                                                   List<ValidationError> errors, Map<UUID, String> paths) {
        return resolvePropertyIds(propertiesByName, linkScope(linkTypeId), path, errors, false, paths);
    }

    private PropertyScope binaryLinkScope(UUID linkTypeId) {
        return schemaService.getAdminSchema().binaryLinks().stream()
                .filter(link -> link.id().equals(linkTypeId))
                .findFirst()
                .map(link -> PropertyScope.of(link.properties(), link.groups()))
                .orElse(PropertyScope.of(List.of(), List.of()));
    }

    // An item–binary link's properties, checked against its type as it is now: these links have no revisions yet, so a
    // change is judged as a create is.
    Map<UUID, Object> resolveBinaryLinkPropertyIds(UUID linkTypeId, Map<String, Object> propertiesByName, String path, List<ValidationError> errors) {
        return resolvePropertyIds(propertiesByName, binaryLinkScope(linkTypeId), path, errors, true, new HashMap<>());
    }

    void checkRequiredBinaryLinkProperties(UUID linkTypeId, Map<String, Object> propertiesByName, String path, List<ValidationError> errors) {
        checkRequiredProperties(binaryLinkScope(linkTypeId), propertiesByName, path, errors);
    }

    // Create only, never called for an update -- an update's own payload is a partial diff (a key
    // absent from it means "leave alone", not "clear"), so there is nothing to enforce there; an
    // explicit null on a REQUIRED property would leave the item invalid too, but that is a separate,
    // not-yet-built concern (PropertyValueValidator.resolvePropertyIds' null branch is the update-clear sentinel and
    // deliberately never type- or presence-checked). Walks the item type's *full* schema shape, not
    // just the payload's own keys the way PropertyValueValidator.resolvePropertyIds does -- that is what lets this notice a
    // REQUIRED property the payload never mentions at all, which resolvePropertyIds structurally
    // cannot (it only ever iterates keys actually present). Recurses into groups the same way
    // resolveGroupValue does, so a REQUIRED property nested inside a group is enforced identically to
    // a top-level one.
    void checkRequiredItemProperties(UUID itemTypeId, Map<String, Object> propertiesByName, String path, List<ValidationError> errors) {
        checkRequiredProperties(itemScope(itemTypeId), propertiesByName, path, errors);
    }

    // Absence only -- a key explicitly present with a null value is a different case (the
    // update-diff "clear this property" sentinel, rejected for a REQUIRED property by
    // PropertyValueValidator.resolvePropertyIds' null branch instead, which this deliberately leaves alone so the two
    // never both fire for the same property at once).
    private void checkRequiredProperties(PropertyScope scope, Map<String, Object> propertiesByName, String path, List<ValidationError> errors) {
        Map<String, Object> values = propertiesByName == null ? Map.of() : propertiesByName;
        for (AdminPropertyDefinitionView property : scope.properties().values()) {
            if (property.usage() == PropertyUsage.DEPRECATED && values.get(property.name()) != null) {
                errors.add(new ValidationError(path + "." + property.name(), QUOTE + property.name() + "' is deprecated and can't be set"));
            }
            if (!property.usage().requiredOnCreate()) continue;
            // An explicit null on a REQUIRED property is refused as it's resolved (resolvePropertyIds).
            boolean missing = property.usage() == PropertyUsage.REQUIRED ? !values.containsKey(property.name()) : values.get(property.name()) == null;
            if (missing) {
                errors.add(new ValidationError(path + "." + property.name(), QUOTE + property.name() + "' is required"));
            }
        }
        for (AdminPropertyGroupView group : scope.groups().values()) {
            Map<String, Object> nested = Map.of();
            if (values.get(group.name()) instanceof Map<?, ?> rawMap) {
                @SuppressWarnings("unchecked")
                Map<String, Object> cast = (Map<String, Object>) rawMap;
                nested = cast;
            }
            checkRequiredProperties(PropertyScope.of(group.properties(), group.groups()), nested, path + "." + group.name(), errors);
        }
    }

    // An existing item's write is judged by its structural revision (docs/ntrloc-schema-evolution-plan.md decision
    // 12): its values with the diff applied must fully conform to its own revision or a later one; the coordinator
    // records the move. Refused otherwise, with every problem against its own revision.
    void checkItemWrite(UUID itemId, Map<UUID, Object> propertiesDiff, Map<UUID, String> paths, String path, List<ValidationError> errors) {
        report(itemRevisions.judgeWrite(itemId, propertiesDiff), propertiesDiff, paths, path, errors);
    }

    // The same for an existing link, by its own revision (decisions 22, 24): never by the revisions of its ends.
    void checkLinkWrite(UUID linkId, Map<UUID, Object> propertiesDiff, Map<UUID, String> paths, String path, List<ValidationError> errors) {
        report(linkRevisions.judgeWrite(linkId, propertiesDiff), propertiesDiff, paths, path, errors);
    }

    private static void report(Judgement judgement, Map<UUID, Object> propertiesDiff, Map<UUID, String> paths, String path, List<ValidationError> errors) {
        judgement.problems().forEach(p -> errors.add(new ValidationError(
                paths.getOrDefault(p.propertyId(), path) + (p.index() == null ? "" : "[" + p.index() + "]"),
                p.kind() == Kind.MISSING && propertiesDiff.containsKey(p.propertyId()) ? p.message() + " and can't be set to null" : p.message())));
    }


    // checkValues false: names only, plus a binary id's existence (its own revision judges the rest).
    private Map<UUID, Object> resolvePropertyIds(Map<String, Object> propertiesByName, PropertyScope scope, String path, List<ValidationError> errors,
                                                 boolean checkValues, Map<UUID, String> paths) {
        Map<UUID, Object> byId = new HashMap<>();
        if (propertiesByName == null) return byId;
        propertiesByName.forEach((name, value) -> {
            String childPath = path + "." + name;
            AdminPropertyGroupView group = scope.groups().get(name);
            if (group != null) {
                resolveGroupValue(childPath, group, value, byId, errors, checkValues, paths);
                return;
            }
            AdminPropertyDefinitionView property = scope.properties().get(name);
            if (property == null) {
                errors.add(new ValidationError(childPath, "Unknown property: " + name));
                return;
            }
            paths.put(property.id(), childPath);
            resolveLeaf(childPath, property, value, byId, errors, checkValues);
        });
        return byId;
    }

    // One leaf's value, put into byId when it's valid (or, with checkValues false, as it is).
    private void resolveLeaf(String path, AdminPropertyDefinitionView property, Object value, Map<UUID, Object> byId, List<ValidationError> errors,
                             boolean checkValues) {
        if (!checkValues) {
            byId.put(property.id(), value);
            return;
        }
        // null is the update-diff "clear this property" sentinel -- never type-checked, but a REQUIRED property can't be
        // cleared this way (it would leave the item invalid). A create payload's explicit null means the same.
        if (value == null) {
            if (property.usage() == PropertyUsage.REQUIRED) {
                errors.add(new ValidationError(path, QUOTE + property.name() + "' is required and can't be set to null"));
            } else {
                byId.put(property.id(), null);
            }
            return;
        }
        int before = errors.size();
        validatePropertyValue(path, property, value, errors);
        if (errors.size() == before) byId.put(property.id(), value);
    }

    // A group is structure, not a value: its payload is a nested object whose keys are resolved
    // against the group's *own* children, which is what lets two properties named the same thing
    // coexist under different groups -- the JSON nesting scopes the lookup. There is deliberately no
    // way to write to the group itself, so null (which would mean "clear everything under it") is a
    // validation error; clear the leaves you mean to clear.
    private void resolveGroupValue(String path, AdminPropertyGroupView group, Object value,
                                   Map<UUID, Object> byId, List<ValidationError> errors, boolean checkValues, Map<UUID, String> paths) {
        if (value == null) {
            errors.add(new ValidationError(path, QUOTE + group.name() + "' is a property group and cannot be set to null; clear its properties individually"));
            return;
        }
        if (!(value instanceof Map<?, ?> rawMap)) {
            errors.add(new ValidationError(path, QUOTE + group.name() + "' is a property group and expects an object value but got: " + describeValue(value)));
            return;
        }
        // JSON object keys are always strings -- Jackson never produces anything else when binding
        // a JSON object into a Map<String, Object>-typed field, the same assumption the top-level
        // ItemCreateMutation/ItemUpdateMutation properties maps already rely on.
        @SuppressWarnings("unchecked")
        Map<String, Object> nested = (Map<String, Object>) rawMap;
        byId.putAll(resolvePropertyIds(nested, PropertyScope.of(group.properties(), group.groups()), path, errors, checkValues, paths));
    }

    private void validatePropertyValue(String path, AdminPropertyDefinitionView property, Object value, List<ValidationError> errors) {
        if (property.cardinality() == PropertyCardinality.SINGLE) {
            validateScalar(path, property, value, errors);
            return;
        }
        if (!(value instanceof List<?> list)) {
            errors.add(new ValidationError(path, QUOTE + property.name() + "' expects a list of values"));
            return;
        }
        if (property.cardinality() == PropertyCardinality.SET) {
            Set<Object> seen = new HashSet<>();
            for (Object element : list) {
                if (!seen.add(element)) {
                    errors.add(new ValidationError(path, QUOTE + property.name() + "' contains a duplicate value: " + element));
                }
            }
        }
        for (int i = 0; i < list.size(); i++) {
            validateScalar(path + "[" + i + "]", property, list.get(i), errors);
        }
    }

    private void validateScalar(String path, AdminPropertyDefinitionView property, Object value, List<ValidationError> errors) {
        if (!PropertyValues.matches(property.type(), value)) {
            errors.add(new ValidationError(path,
                    QUOTE + property.name() + "' expects a " + property.type() + " value but got: " + describeValue(value)));
            return;
        }
        // Applies identically whether this call is validating a SINGLE property's own value or one
        // element of a LIST/SET property's value list -- both route through this one method.
        if (property.controlledListId() != null && !controlledListService.containsValue(property.controlledListId(), property.type(), value)) {
            errors.add(new ValidationError(path,
                    QUOTE + property.name() + "' value is not in its controlled list: " + describeValue(value)));
        }
    }

    private String describeValue(Object value) {
        return value.getClass().getSimpleName() + " (" + value + ")";
    }
}
