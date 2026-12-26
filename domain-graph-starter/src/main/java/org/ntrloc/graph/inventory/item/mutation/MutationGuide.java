/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.MutationValidationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.ValidationError;
import org.ntrloc.graph.configuration.access.lang.predicate.Predicate;
import org.ntrloc.graph.configuration.access.pipeline.CategoryPathFinder;
import org.ntrloc.graph.configuration.access.role.RoleChecks;
import org.ntrloc.graph.configuration.access.role.RoleChecks.CreateProblem;
import org.ntrloc.graph.configuration.access.role.RoleChecks.RoleAssessment;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.configuration.access.role.Role.Kind;
import org.ntrloc.graph.configuration.access.role.Role.RoleLink;
import org.ntrloc.graph.configuration.access.role.RoleStoreReader;
import org.ntrloc.graph.configuration.schema.list.ControlledListService;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.view.TargetEntityView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyGroupView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor.NewItemInfo;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor.RequestState;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationValidationResponse.Requirement;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationValidationResponse.Subject;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationValidationResponse.Way;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * Says what a mutation request, as assembled so far, still needs, from what checking it found: for each new item, the
 * required properties still missing, the link lists short of (or over) their counts, and whatever its creator roles
 * find wrong -- each as a subject and a predicate, with the ways to meet it. A link to a new item that must arrive at a
 * category is followed backwards through that item's pipelines (CategoryPathFinder) to the values that get it there.
 * Refusals it can't yet put that way are passed on as problems.
 */
@Component
public class MutationGuide {

    private static final String THROUGH_QUOTE = " through '";
    private static final String READABLE = "READABLE";
    private static final String ONE_OF = "ONE_OF";
    private static final String VALUES = "values";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String NEW_ITEM = "$new";
    private static final String TYPE = "type";

    private final SchemaService schemaService;
    private final RoleChecks roleChecks;
    private final RoleStoreReader roleReader;
    private final CategoryPathFinder pathFinder;
    private final CategoryStoreReader categoryReader;
    private final ControlledListService controlledLists;

    /**
     * Creates the guide.
     *
     * @param schemaService reads the schema
     * @param roleChecks what roles allow
     * @param roleReader reads roles
     * @param pathFinder finds what a category decision needs
     * @param categoryReader reads categories
     * @param controlledLists reads controlled lists
     */
    public MutationGuide(SchemaService schemaService, RoleChecks roleChecks, RoleStoreReader roleReader, CategoryPathFinder pathFinder,
                         CategoryStoreReader categoryReader, ControlledListService controlledLists) {
        this.schemaService = schemaService;
        this.roleChecks = roleChecks;
        this.roleReader = roleReader;
        this.pathFinder = pathFinder;
        this.categoryReader = categoryReader;
        this.controlledLists = controlledLists;
    }

    MutationValidationResponse guide(RequestState state, NtrlocPrincipal principal) {
        Guidance guidance = new Guidance(state, principal, schemaService.getAdminSchema());
        List<Map.Entry<UUID, NewItemInfo>> items = new ArrayList<>(state.newItems.entrySet());
        items.sort(Comparator.comparing(e -> e.getValue().path()));
        for (var entry : items) guidance.item(entry.getKey(), entry.getValue());
        state.edits.forEach(guidance::edit);
        state.shortfalls.forEach(guidance::shortfall);
        List<ValidationError> problems = new ArrayList<>(state.errors.stream().filter(e -> !guidance.covered.containsKey(e)).toList());
        problems.addAll(guidance.unmeetable);
        List<Requirement> requirements = guidance.requirements();
        List<Requirement> warnings = guidance.warnings(items, requirements);
        return new MutationValidationResponse(requirements.isEmpty() && problems.isEmpty(), requirements, problems, warnings);
    }

    /** One request's guidance, built item by item. */
    private final class Guidance {
        private final RequestState state;
        private final NtrlocPrincipal principal;
        private final AdminSchemaView schema;
        private final List<Requirement> found = new ArrayList<>();
        private final Map<ValidationError, Boolean> covered = new IdentityHashMap<>();
        private final Map<Requirement, Boolean> required = new IdentityHashMap<>();
        private final List<ValidationError> unmeetable = new ArrayList<>();

        Guidance(RequestState state, NtrlocPrincipal principal, AdminSchemaView schema) {
            this.state = state;
            this.principal = principal;
            this.schema = schema;
        }

        void item(UUID itemId, NewItemInfo info) {
            AdminItemDefinitionView type = typeById(info.itemTypeId());
            if (type == null) return;
            String ref = reference(itemId);
            roleRequirements(itemId, info, type, ref);
            linkRequirements(itemId, info, type, ref);
            requiredProperties(itemId, info, type, ref);
        }

        /** A property requirement the creator roles or a category already ask for says more than "required". */
        List<Requirement> requirements() {
            Set<Subject> stronger = new java.util.HashSet<>();
            found.stream().filter(r -> r.subject().property() != null && !required.containsKey(r)).forEach(r -> stronger.add(r.subject()));
            return found.stream().filter(r -> !(required.containsKey(r) && stronger.contains(r.subject()))).toList();
        }

        // --- Edits and deletes of existing items ---

        /** An edit no editor role allows whole: what each would need changed, as for a create. */
        void edit(UUID itemId, MutationRequestProcessor.EditInfo info) {
            AdminItemDefinitionView type = typeById(info.itemTypeId());
            if (principal.isAdmin() || type == null) return;
            List<RoleAssessment> assessments = roleChecks.assessEdit(principal.id(), principal.groupIds(), info.itemTypeId(),
                    info.categoryIds(), info.properties());
            if (assessments.isEmpty() || assessments.stream().anyMatch(a -> a.problems().isEmpty())) return;
            String ref = itemId.toString();
            List<Way> perRole = new ArrayList<>();
            for (RoleAssessment assessment : assessments) {
                List<Requirement> steps = new ArrayList<>();
                assessment.problems().forEach(problem -> steps.addAll(meet(problem, info.properties(), type, ref, assessment.role(), false)));
                perRole.add(Way.steps(assessment.role().name(), steps));
            }
            if (perRole.size() == 1) found.addAll(perRole.getFirst().steps());
            else found.add(new Requirement(Subject.item(ref, type.name()), rolesPredicate(assessments), null,
                    List.of("one of your roles must allow the whole edit"), perRole));
            cover(info.path() + ".properties", "Not permitted to make this edit");
        }

        /**
         * An existing item left short of a list's minimum (by a delete of what it links to, say): link it another, or
         * delete it too, where the user may; if they can't see it, there's nothing for them to do.
         */
        void shortfall(MutationRequestProcessor.Shortfall s) {
            AdminItemDefinitionView type = typeById(s.itemTypeId());
            if (type == null) return;
            String list = listName(type, s.perspectiveId());
            covered.put(s.error(), Boolean.TRUE);
            if (!state.grants.mayReadItem(s::categoryIds)) {
                unmeetable.add(new ValidationError(s.error().path(), "a " + type.name() + " you can't see needs it, through its '" + list + "' list"));
                return;
            }
            AdminItemLinkPerspectiveView end = perspective(type, s.perspectiveId()).orElse(null);
            Integer max = end == null ? null : end.maxCardinality();
            Map<String, Object> predicate = predicate("LINK_COUNT");
            predicate.put("min", s.min());
            if (max != null) predicate.put("max", max);
            List<Way> ways = new ArrayList<>();
            if (end != null) farTypes(end).forEach(t -> ways.add(Way.existing(t.name(), null)));
            if (state.grants.mayDeleteItem(s::categoryIds)) ways.add(Way.delete(type.name()));
            found.add(new Requirement(Subject.link(s.itemId().toString(), type.name(), list), predicate, s.count(),
                    List.of("a " + type.name() + " needs " + range(s.min(), max) + THROUGH_QUOTE + list + "'"), ways));
        }

        // --- What the user won't see once it's saved ---

        /**
         * A new item outside every category the user reads, once its values are chosen (or whatever they are, when
         * nothing they could set would bring it into sight); an edited item the change takes out of sight.
         */
        List<Requirement> warnings(List<Map.Entry<UUID, NewItemInfo>> items, List<Requirement> pending) {
            if (principal.isAdmin()) return List.of();
            List<Requirement> warnings = new ArrayList<>();
            for (var entry : items) newItemWarning(entry.getKey(), entry.getValue(), pending).ifPresent(warnings::add);
            state.recategorized.forEach((itemId, change) -> recategorizedWarning(itemId, change).ifPresent(warnings::add));
            return warnings;
        }

        /** None while the user can still choose values that bring it into sight. */
        private java.util.Optional<Requirement> newItemWarning(UUID itemId, NewItemInfo info, List<Requirement> pending) {
            AdminItemDefinitionView type = typeById(info.itemTypeId());
            Set<UUID> categories = state.decidedCategories.getOrDefault(itemId, Set.of());
            if (type == null || readable(categories)) return java.util.Optional.empty();
            String ref = reference(itemId);
            List<Way> ways = waysToSee(type, state.newItemProperties.getOrDefault(itemId, Map.of()), ref);
            boolean undecided = pending.stream().anyMatch(r -> ref.equals(r.subject().item()) && r.subject().property() != null);
            if (!ways.isEmpty() && undecided) return java.util.Optional.empty();
            List<String> because = new ArrayList<>();
            because.add(categories.isEmpty() ? "it would be in no category, and you see a " + type.name() + " only through its categories"
                    : "it would be in " + quoted(categories) + ", which none of your roles let you see");
            because.addAll(linksWith(itemId, type));
            return java.util.Optional.of(new Requirement(Subject.item(ref, type.name()), predicate(READABLE), null, because, ways));
        }

        private java.util.Optional<Requirement> recategorizedWarning(UUID itemId, MutationRequestProcessor.Recategorized change) {
            AdminItemDefinitionView type = typeById(change.itemTypeId());
            if (type == null || !readable(change.before()) || readable(change.after())) return java.util.Optional.empty();
            Set<UUID> left = new java.util.LinkedHashSet<>(change.before());
            left.removeAll(change.after());
            Set<UUID> joined = new java.util.LinkedHashSet<>(change.after());
            joined.removeAll(change.before());
            String because = "it would leave " + quoted(left) + (joined.isEmpty() ? ", the category you see it through"
                    : " for " + quoted(joined) + ", which none of your roles let you see");
            return java.util.Optional.of(new Requirement(Subject.item(itemId.toString(), type.name()), predicate(READABLE), null,
                    List.of(because), List.of()));
        }

        private boolean readable(Set<UUID> categories) {
            return state.grants.mayReadItem(() -> categories);
        }

        /**
         * The values that would bring it into a category the user reads: one choice where they differ only in a value.
         */
        private List<Way> waysToSee(AdminItemDefinitionView type, Map<UUID, Object> values, String ref) {
            List<CategoryPathFinder.Path> paths = paths(type, state.grants.grantedItemReadCategoryIds(), values);
            Requirement oneOf = oneOf(type, paths, ref, null);
            if (oneOf != null) return List.of(Way.steps(null, List.of(oneOf)));
            return paths.stream().map(path -> Way.steps(null, steps(type, path, ref, null))).toList();
        }

        /**
         * The request's links that touch it, which the user won't see either: by its own list (each once, though a link
         * between two new items is proposed from both ends).
         */
        private List<String> linksWith(UUID itemId, AdminItemDefinitionView type) {
            Set<String> words = new java.util.LinkedHashSet<>();
            state.newItemLinks.forEach((nearId, links) -> links.forEach(link -> {
                if (nearId.equals(itemId)) words.add("nor its '" + listName(type, link.perspectiveId()) + "' link");
                else if (link.farItemId().equals(itemId)) words.add("nor its '" + listName(type, link.farPerspectiveId()) + "' link");
            }));
            return List.copyOf(words);
        }

        // --- Required properties ---

        private void requiredProperties(UUID itemId, NewItemInfo info, AdminItemDefinitionView type, String ref) {
            Map<UUID, Object> values = state.newItemProperties.getOrDefault(itemId, Map.of());
            for (var leaf : leaves(type.properties(), type.groups(), "").entrySet()) {
                AdminPropertyDefinitionView property = leaf.getValue();
                if (!property.usage().requiredOnCreate() || values.get(property.id()) != null) continue;
                Requirement requirement = new Requirement(Subject.property(ref, type.name(), leaf.getKey()), required(type, property), null,
                        List.of("'" + leaf.getKey() + "' is required for a " + type.name()), List.of());
                found.add(requirement);
                required.put(requirement, Boolean.TRUE);
                cover(info.path() + ".properties." + leaf.getKey(), null);
            }
        }

        /** A value, from a controlled list: one of those the user's creator roles allow. */
        private Map<String, Object> required(AdminItemDefinitionView type, AdminPropertyDefinitionView property) {
            if (property.cardinality() != PropertyCardinality.SINGLE) return predicate("PRESENT");
            List<Object> values = candidates(property).stream().filter(v -> settable(type, property.id(), v)).toList();
            if (values.isEmpty()) return predicate("PRESENT");
            Map<String, Object> oneOf = predicate(ONE_OF);
            oneOf.put(VALUES, values);
            return oneOf;
        }

        private boolean settable(AdminItemDefinitionView type, UUID propertyId, Object value) {
            return principal.isAdmin() || creatorRoles(type.id()).stream().anyMatch(role -> RoleChecks.allows(role, type, propertyId, value));
        }

        // --- Link counts ---

        private void linkRequirements(UUID itemId, NewItemInfo info, AdminItemDefinitionView type, String ref) {
            if (type.links() == null) return;
            type.links().forEach((name, ends) -> ends.forEach(end -> {
                int count = state.linkCount(itemId, end.id());
                int min = end.minCardinality() == null ? 0 : end.minCardinality();
                Integer max = end.maxCardinality();
                if (count >= min && (max == null || count <= max)) return;
                Map<String, Object> predicate = predicate("LINK_COUNT");
                predicate.put("min", min);
                if (max != null) predicate.put("max", max);
                List<Way> ways = count < min ? waysToLink(info.itemTypeId(), end) : List.of(Way.unlink());
                found.add(new Requirement(Subject.link(ref, type.name(), name), predicate, count,
                        List.of("a " + type.name() + " needs " + range(min, max) + THROUGH_QUOTE + name + "'"), ways));
                cover(info.path() + ".links." + name, null);
            }));
        }

        /**
         * Link an existing item (in the categories the creator role asks for, if it asks), or create one that will be.
         */
        private List<Way> waysToLink(UUID itemTypeId, AdminItemLinkPerspectiveView end) {
            Set<UUID> farCategories = farCategoriesAskedFor(itemTypeId, end.id());
            List<Way> ways = new ArrayList<>();
            for (AdminItemDefinitionView farType : farTypes(end)) {
                ways.add(Way.existing(farType.name(), farCategories.isEmpty() ? null : inCategory(farCategories)));
                ways.addAll(waysToCreate(farType, farCategories, Map.of(), NEW_ITEM));
            }
            return ways;
        }

        /**
         * The far categories a create through this link list must arrive at: none when any of the principal's creator
         * roles leaves them open (or they're an admin), otherwise those all their roles name together.
         */
        private Set<UUID> farCategoriesAskedFor(UUID itemTypeId, UUID perspectiveId) {
            if (principal.isAdmin()) return Set.of();
            Set<UUID> categories = new java.util.LinkedHashSet<>();
            for (Role role : roleReader.getHeldRoles(principal.id(), principal.groupIds(), itemTypeId, Kind.CREATOR)) {
                RoleLink link = role.links().stream().filter(l -> l.perspectiveId().equals(perspectiveId)).findFirst().orElse(null);
                if (link == null || link.farCategoryIds().isEmpty()) return Set.of();
                categories.addAll(link.farCategoryIds());
            }
            return categories;
        }

        /**
         * Creating the far item: once per way it can arrive at the categories (each a set of steps on it), or once with
         * nothing asked when there are none to arrive at. None when the principal can't create one at all.
         */
        private List<Way> waysToCreate(AdminItemDefinitionView farType, Set<UUID> categories, Map<UUID, Object> values, String ref) {
            List<Role> creators = creatorRoles(farType.id());
            if (!principal.isAdmin() && creators.isEmpty()) return List.of();
            if (categories.isEmpty()) return List.of(Way.created(farType.name(), null, List.of()));
            List<CategoryPathFinder.Path> paths = paths(farType, categories, values);
            Requirement oneOf = oneOf(farType, paths, ref, null);
            if (oneOf != null) return List.of(Way.created(farType.name(), null, List.of(oneOf)));
            List<Way> ways = new ArrayList<>();
            for (CategoryPathFinder.Path path : paths) {
                ways.add(Way.created(farType.name(), null, steps(farType, path, ref, null)));
            }
            return ways;
        }

        // --- What the creator roles say ---

        private void roleRequirements(UUID itemId, NewItemInfo info, AdminItemDefinitionView type, String ref) {
            if (principal.isAdmin()) return;
            List<RoleAssessment> assessments = roleChecks.assessCreate(principal.id(), principal.groupIds(), state.proposal(itemId), state.farItems);
            if (assessments.isEmpty() || assessments.stream().anyMatch(a -> a.problems().isEmpty())) return;
            List<Way> perRole = new ArrayList<>();
            for (RoleAssessment assessment : assessments) {
                List<Requirement> steps = new ArrayList<>();
                assessment.problems().forEach(problem -> steps.addAll(meet(problem, state.newItemProperties.getOrDefault(itemId, Map.of()),
                        type, ref, assessment.role(), true)));
                perRole.add(Way.steps(assessment.role().name(), steps));
            }
            if (perRole.size() == 1) found.addAll(perRole.getFirst().steps());
            else found.add(new Requirement(Subject.item(ref, type.name()), rolesPredicate(assessments), null,
                    List.of("one of your roles must allow the whole " + type.name()), perRole));
            cover(info.path(), "Not permitted to create this item");
        }

        /** What a role needs of the item's values ({@code values}, as the request sets them) for a create, or an edit. */
        private List<Requirement> meet(CreateProblem problem, Map<UUID, Object> values, AdminItemDefinitionView type, String ref, Role role,
                                       boolean creating) {
            String because = "role '" + role.name() + "'";
            return switch (problem) {
                case CreateProblem.NotSettable p -> List.of(new Requirement(propertySubject(ref, type, p.propertyId(), p.perspectiveId()),
                        predicate(creating ? "ABSENT" : "UNCHANGED"), p.perspectiveId() == null ? values.get(p.propertyId()) : null,
                        List.of(because + (creating ? " doesn't set it when creating" : " doesn't edit it")), List.of()));
                case CreateProblem.NotAllowed p -> {
                    Map<String, Object> oneOf = predicate(ONE_OF);
                    oneOf.put(VALUES, new TreeSet<>(p.allowedValues()));
                    yield List.of(new Requirement(propertySubject(ref, type, p.propertyId(), p.perspectiveId()), oneOf,
                            p.perspectiveId() == null ? values.get(p.propertyId()) : null, List.of(because + " allows only these"), List.of()));
                }
                case CreateProblem.LinkNotPermitted p -> List.of(new Requirement(Subject.link(ref, type.name(), listName(type, p.perspectiveId())),
                        predicate("NOT_LINKED"), null, List.of(because + " doesn't create links through it"), List.of(Way.unlink())));
                case CreateProblem.FarItemUnreadable p -> List.of(new Requirement(Subject.link(ref, type.name(), listName(type, p.perspectiveId())),
                        predicate(READABLE), null, List.of("you can't see the item it links to"), List.of(Way.unlink())));
                case CreateProblem.FarItemNotInCategories p -> farCategory(p, type, ref, because);
                case CreateProblem.BinaryLinkNotPermitted p -> List.of(new Requirement(
                        Subject.binaryLink(ref, type.name(), binaryLinkName(type, p.perspectiveId()), null),
                        predicate("NOT_LINKED"), null, List.of(because + " doesn't attach binaries through it"), List.of()));
                case CreateProblem.BinaryLinkPropertyNotSettable p -> {
                    Map<String, Object> wanted = predicate(p.allowedValues().isEmpty() ? "ABSENT" : ONE_OF);
                    if (!p.allowedValues().isEmpty()) wanted.put(VALUES, new TreeSet<>(p.allowedValues()));
                    yield List.of(new Requirement(Subject.binaryLink(ref, type.name(), binaryLinkName(type, p.perspectiveId()),
                            binaryLinkPropertyName(p.propertyId())), wanted, null,
                            List.of(because + (p.allowedValues().isEmpty() ? " doesn't set it when creating" : " allows only these")), List.of()));
                }
            };
        }

        private static String binaryLinkName(AdminItemDefinitionView type, UUID perspectiveId) {
            return type.binaryLinks().entrySet().stream().filter(e -> e.getValue().id().equals(perspectiveId))
                    .map(Map.Entry::getKey).findFirst().orElse("?");
        }

        private String binaryLinkPropertyName(UUID propertyId) {
            AdminPropertyDefinitionView property = schemaService.getAdminSchema().allProperties().get(propertyId);
            return property == null ? "?" : property.name();
        }

        /**
         * The far item must arrive at one of the role's far categories. A new one is told the values that get it there,
         * on its own properties; otherwise it's a matter of linking another item that is.
         */
        private List<Requirement> farCategory(CreateProblem.FarItemNotInCategories p, AdminItemDefinitionView type, String ref, String because) {
            String list = listName(type, p.perspectiveId());
            String why = because + " links a " + type.name() + THROUGH_QUOTE + list + "' only to items in " + quoted(p.farCategoryIds());
            UUID farId = p.farItemId();
            AdminItemDefinitionView farType = typeById(p.farItemIsNew() ? state.newItems.get(farId).itemTypeId() : null);
            Set<UUID> current = state.farItems.categoryIds(farId);
            if (farType != null) {
                List<CategoryPathFinder.Path> paths = paths(farType, p.farCategoryIds(), state.newItemProperties.getOrDefault(farId, Map.of()));
                if (paths.size() == 1) return steps(farType, paths.getFirst(), reference(farId), why);
                Requirement oneOf = oneOf(farType, paths, reference(farId), why);
                if (oneOf != null) return List.of(oneOf);
                if (paths.size() > 1) {
                    List<Way> ways = paths.stream().map(path -> Way.steps(null, steps(farType, path, reference(farId), null))).toList();
                    return List.of(new Requirement(Subject.link(ref, type.name(), list), inCategory(p.farCategoryIds()), names(current),
                            List.of(why), ways));
                }
            }
            List<Way> ways = new ArrayList<>();
            perspective(type, p.perspectiveId()).ifPresent(end ->
                    farTypes(end).forEach(t -> ways.add(Way.existing(t.name(), inCategory(p.farCategoryIds())))));
            return List.of(new Requirement(Subject.link(ref, type.name(), list), inCategory(p.farCategoryIds()), names(current), List.of(why), ways));
        }

        // --- Paths to a category, as requirements ---

        private List<CategoryPathFinder.Path> paths(AdminItemDefinitionView type, Set<UUID> categories, Map<UUID, Object> values) {
            Map<UUID, AdminPropertyDefinitionView> properties = new HashMap<>();
            leaves(type.properties(), type.groups(), "").values().forEach(p -> properties.put(p.id(), p));
            Function<UUID, List<Object>> candidates = id -> candidates(properties.get(id));
            BiPredicate<UUID, Object> settable = (id, value) -> settable(type, id, value);
            return pathFinder.pathsTo(type.id(), categories, values, candidates, settable);
        }

        private List<Object> candidates(@Nullable AdminPropertyDefinitionView property) {
            if (property == null || property.controlledListId() == null) return List.of();
            List<Object> values = controlledLists.getValues(property.controlledListId(), property.type()).stream().map(v -> v.value()).toList();
            if (property.cardinality() == PropertyCardinality.SINGLE) return values;
            return values.stream().<Object>map(List::of).toList();
        }

        // Paths that each set the same one property, differing only in its value, are one choice: that property,
        // one of those values. Null when the paths differ in more than that.
        @Nullable
        private Requirement oneOf(AdminItemDefinitionView type, List<CategoryPathFinder.Path> paths, String ref, @Nullable String why) {
            if (paths.size() < 2 || paths.stream().anyMatch(p -> p.steps().size() != 1)) return null;
            UUID propertyId = paths.getFirst().steps().getFirst().propertyId();
            if (paths.stream().anyMatch(p -> !p.steps().getFirst().propertyId().equals(propertyId))) return null;
            Map<UUID, String> names = new HashMap<>();
            leaves(type.properties(), type.groups(), "").forEach((dotted, p) -> names.put(p.id(), dotted));
            String name = names.getOrDefault(propertyId, "?");
            List<String> because = new ArrayList<>();
            if (why != null) because.add(why);
            List<Object> values = new ArrayList<>();
            for (CategoryPathFinder.Path path : paths) {
                CategoryPathFinder.Step step = path.steps().getFirst();
                if (!values.contains(step.value())) values.add(step.value());
                because.add(quoted(Set.of(path.categoryId())) + " is given to a " + type.name() + " when " + name + " "
                        + words(predicate(step.predicate())));
            }
            AdminPropertyDefinitionView property = leaves(type.properties(), type.groups(), "").values().stream()
                    .filter(p -> p.id().equals(propertyId)).findFirst().orElse(null);
            List<Object> listed = candidates(property);
            values.sort(Comparator.comparingInt(v -> listed.contains(v) ? listed.indexOf(v) : Integer.MAX_VALUE));
            Map<String, Object> predicate = predicate(ONE_OF);
            predicate.put(VALUES, values);
            Object current = ref.equals(NEW_ITEM) ? null : state.newItemProperties.getOrDefault(itemIdOf(ref), Map.of()).get(propertyId);
            return new Requirement(Subject.property(ref, type.name(), name), predicate, current, because, List.of());
        }

        private List<Requirement> steps(AdminItemDefinitionView type, CategoryPathFinder.Path path, String ref, @Nullable String why) {
            Map<UUID, String> names = new HashMap<>();
            leaves(type.properties(), type.groups(), "").forEach((dotted, p) -> names.put(p.id(), dotted));
            String category = quoted(Set.of(path.categoryId()));
            List<Requirement> steps = new ArrayList<>();
            for (CategoryPathFinder.Step step : path.steps()) {
                String name = names.getOrDefault(step.propertyId(), "?");
                Map<String, Object> predicate = predicate(step.predicate());
                List<String> because = new ArrayList<>();
                if (why != null) because.add(why);
                because.add(category + " is given to a " + type.name() + " when " + name + " " + words(predicate));
                Object current = ref.equals(NEW_ITEM) ? null : state.newItemProperties.getOrDefault(itemIdOf(ref), Map.of()).get(step.propertyId());
                steps.add(new Requirement(Subject.property(ref, type.name(), name), predicate, current, because, List.of()));
            }
            return steps;
        }

        // --- Bits ---

        private void cover(String path, @Nullable String messagePrefix) {
            state.errors.stream()
                    .filter(e -> e.path().equals(path) && (messagePrefix == null || e.message().startsWith(messagePrefix)))
                    .forEach(e -> covered.put(e, Boolean.TRUE));
        }

        private List<Role> creatorRoles(UUID itemTypeId) {
            return roleReader.getHeldRoles(principal.id(), principal.groupIds(), itemTypeId, Kind.CREATOR);
        }

        private String reference(UUID itemId) {
            NewItemInfo info = state.newItems.get(itemId);
            if (info == null) return itemId.toString();
            return info.refId() != null ? "$" + info.refId() : info.path();
        }

        @Nullable
        private UUID itemIdOf(String ref) {
            return state.newItems.entrySet().stream().filter(e -> reference(e.getKey()).equals(ref)).map(Map.Entry::getKey).findFirst().orElse(null);
        }

        @Nullable
        private AdminItemDefinitionView typeById(@Nullable UUID id) {
            if (id == null) return null;
            return schema.items().stream().filter(i -> i.id().equals(id)).findFirst().orElse(null);
        }

        private java.util.Optional<AdminItemLinkPerspectiveView> perspective(AdminItemDefinitionView type, UUID perspectiveId) {
            if (type.links() == null) return java.util.Optional.empty();
            return type.links().values().stream().flatMap(List::stream).filter(p -> p.id().equals(perspectiveId)).findFirst();
        }

        private List<AdminItemDefinitionView> farTypes(AdminItemLinkPerspectiveView end) {
            List<AdminItemDefinitionView> types = new ArrayList<>();
            for (TargetEntityView target : end.targets()) {
                if (!"item".equals(target.kind())) continue;
                schema.items().stream().filter(i -> i.name().equals(target.name()) && !i.abstractType()).findFirst().ifPresent(types::add);
            }
            return types;
        }

        private Subject propertySubject(String ref, AdminItemDefinitionView type, UUID propertyId, @Nullable UUID perspectiveId) {
            if (perspectiveId == null) {
                String name = leaves(type.properties(), type.groups(), "").entrySet().stream()
                        .filter(e -> e.getValue().id().equals(propertyId)).map(Map.Entry::getKey).findFirst().orElse("?");
                return Subject.property(ref, type.name(), name);
            }
            String list = listName(type, perspectiveId);
            String name = schema.links().stream().map(AdminLinkView::properties).flatMap(List::stream)
                    .filter(p -> p.id().equals(propertyId)).map(AdminPropertyDefinitionView::name).findFirst().orElse("?");
            return new Subject(ref, type.name(), name, list);
        }

        private Map<String, Object> inCategory(Set<UUID> categories) {
            Map<String, Object> predicate = predicate("IN_CATEGORY");
            predicate.put("categories", new TreeSet<>(categoryReader.getCategoryNames(categories).values()));
            return predicate;
        }

        private List<String> names(Set<UUID> categories) {
            return new ArrayList<>(new TreeSet<>(categoryReader.getCategoryNames(categories).values()));
        }

        private String quoted(Set<UUID> categories) {
            return String.join(" or ", names(categories).stream().map(n -> "'" + n + "'").toList());
        }

        private Map<String, Object> rolesPredicate(List<RoleAssessment> assessments) {
            Map<String, Object> predicate = predicate("ALLOWED_BY_ROLE");
            predicate.put("roles", assessments.stream().map(a -> a.role().name()).toList());
            return predicate;
        }
    }

    /** The type's leaf properties by dotted name (a group's name, then the property's). */
    private static Map<String, AdminPropertyDefinitionView> leaves(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups,
                                                                  String prefix) {
        Map<String, AdminPropertyDefinitionView> leaves = new LinkedHashMap<>();
        properties.forEach(p -> leaves.put(prefix + p.name(), p));
        groups.forEach(g -> leaves.putAll(leaves(g.properties(), g.groups(), prefix + g.name() + ".")));
        return leaves;
    }

    private static String listName(AdminItemDefinitionView type, UUID perspectiveId) {
        if (type.links() == null) return "?";
        return type.links().entrySet().stream()
                .filter(e -> e.getValue().stream().anyMatch(p -> p.id().equals(perspectiveId)))
                .map(Map.Entry::getKey).findFirst().orElse("?");
    }

    private static String range(int min, @Nullable Integer max) {
        if (max != null && max == min) return "exactly " + min;
        if (max == null) return "at least " + min;
        return "between " + min + " and " + max;
    }

    private static Map<String, Object> predicate(String type) {
        Map<String, Object> predicate = new LinkedHashMap<>();
        predicate.put(TYPE, type);
        return predicate;
    }

    /** A pipeline predicate in validation's terms: the same object, its subject given by the requirement instead. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> predicate(Predicate predicate) {
        Map<String, Object> map = new LinkedHashMap<>(JSON.convertValue(predicate, Map.class));
        map.remove("subject");
        return map;
    }

    /** "STRING_EQUALS 'Trade'": a predicate's type and its values, for a reason a person reads. */
    private static String words(Map<String, Object> predicate) {
        List<String> parts = new ArrayList<>();
        parts.add(String.valueOf(predicate.get(TYPE)));
        predicate.forEach((key, value) -> {
            if (!TYPE.equals(key) && value != null) parts.add(value instanceof String s ? "'" + s + "'" : String.valueOf(value));
        });
        return String.join(" ", parts);
    }
}
