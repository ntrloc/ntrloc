/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.configuration.access.category.ChangesetCategoryService;
import org.ntrloc.graph.configuration.access.group.ChangesetGroupStoreReader;
import org.ntrloc.graph.configuration.access.group.ChangesetGroups;
import org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelineService;
import org.ntrloc.graph.configuration.access.role.ChangesetRoleService;
import org.ntrloc.graph.configuration.access.role.ChangesetRoles;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.pipeline.PipelineEvaluator;
import org.ntrloc.graph.configuration.access.AccessFacts;
import org.ntrloc.graph.configuration.access.AccessFacts.Fact;
import org.ntrloc.graph.configuration.access.role.RoleWarnings;
import org.ntrloc.graph.configuration.access.role.RoleWarnings.RoleSet;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * What applying a changeset would do: each person's roles and groups gained and lost, the configuration warnings it
 * adds or clears, and per item type how many items its pipeline would categorize differently. Read-only; admins are
 * left out.
 */
@Service
public class ChangesetImpactService {

    /** Items examined per item type, at most: a type with more is judged by its first ones, and says so. */
    static final int ITEM_SAMPLE = 2000;

    /**
     * One person's gains and losses, in words.
     *
     * @param userId the person
     * @param name their name
     * @param gains what they'd gain
     * @param losses what they'd lose
     */
    public record PersonImpact(UUID userId, String name, List<String> gains, List<String> losses) {}

    /**
     * How many of the examined items the changeset's pipeline would give a category (gains) or take it from (losses).
     *
     * @param category the category
     * @param gains how many items would gain it
     * @param losses how many would lose it
     */
    public record CategoryMove(String category, int gains, int losses) {}

    /**
     * One item type whose pipeline the changeset changes: its items examined (of how many), and the moves.
     *
     * @param itemTypeId the item type
     * @param itemType its name
     * @param examined how many of its items were examined
     * @param total how many it has
     * @param moves the moves
     */
    public record ItemImpact(UUID itemTypeId, String itemType, int examined, long total, List<CategoryMove> moves) {}

    /**
     * Everyone whose access would change, the warnings that would appear or go, and the items that would move.
     *
     * @param people everyone whose access would change
     * @param warningsAdded warnings that would appear
     * @param warningsCleared warnings that would go
     * @param items the items that would move
     */
    public record Impact(List<PersonImpact> people, List<String> warningsAdded, List<String> warningsCleared, List<ItemImpact> items) {}

    private final ChangesetRoleService changesetRoles;
    private final ChangesetCategoryService changesetCategories;
    private final ChangesetPipelineService changesetPipelines;
    private final ChangesetGroupStoreReader changesetGroups;
    private final UserStore users;
    private final UserGroupStore liveGroups;
    private final AccessFacts accessFacts;
    private final RoleWarnings roleWarnings;
    private final RegisterStoreReader register;
    private final SchemaService schemaService;

    /**
     * Creates the service.
     *
     * @param changesetRoles the changeset's roles
     * @param changesetCategories the changeset's categories
     * @param changesetPipelines the changeset's pipelines
     * @param changesetGroups the changeset's groups
     * @param users names people
     * @param liveGroups live's groups
     * @param accessFacts works out who sees what
     * @param roleWarnings role warnings, before and after
     * @param register reads items
     * @param schemaService reads the schema
     */
    public ChangesetImpactService(ChangesetRoleService changesetRoles, ChangesetCategoryService changesetCategories,
                                  ChangesetPipelineService changesetPipelines, ChangesetGroupStoreReader changesetGroups, UserStore users,
                                  UserGroupStore liveGroups, AccessFacts accessFacts, RoleWarnings roleWarnings, RegisterStoreReader register,
                                  SchemaService schemaService) {
        this.changesetRoles = changesetRoles;
        this.changesetCategories = changesetCategories;
        this.changesetPipelines = changesetPipelines;
        this.changesetGroups = changesetGroups;
        this.users = users;
        this.liveGroups = liveGroups;
        this.accessFacts = accessFacts;
        this.roleWarnings = roleWarnings;
        this.register = register;
        this.schemaService = schemaService;
    }

    /**
     * What applying a changeset would do.
     *
     * @param changesetId the changeset
     * @return the impact
     */
    public Impact impact(UUID changesetId) {
        RoleSet before = roleWarnings.live();
        RoleSet after = changesetCategories.roleSet(changesetId);
        ChangesetGroups groupsAfter = changesetGroups.view(changesetId);
        Map<UUID, String> categoryNames = names(before, after);

        List<PersonImpact> people = new ArrayList<>();
        for (UserStore.UserRecord user : users.listUsers()) {
            if (user.isAdmin()) continue;
            Set<Fact> had = accessFacts.of(AccessFacts.held(before, user.id(), liveGroups.getUserGroupIdsForUser(user.id())));
            Set<Fact> has = accessFacts.of(AccessFacts.held(after, user.id(), groupsAfter.effectiveGroupIds(user.id())));
            Set<Fact> gains = new LinkedHashSet<>(has);
            gains.removeAll(had);
            Set<Fact> losses = new LinkedHashSet<>(had);
            losses.removeAll(has);
            if (!gains.isEmpty() || !losses.isEmpty()) {
                people.add(new PersonImpact(user.id(), user.displayName(), accessFacts.describe(gains, categoryNames),
                        accessFacts.describe(losses, categoryNames)));
            }
        }

        // Warnings for the item types the changeset touches -- their roles, categories or pipeline -- before and after.
        Set<UUID> touchedTypes = touchedTypes(changesetId, before, after);
        Set<String> warningsBefore = warnings(before, touchedTypes);
        Set<String> warningsAfter = warnings(after, touchedTypes);
        List<String> added = warningsAfter.stream().filter(w -> !warningsBefore.contains(w)).toList();
        List<String> cleared = warningsBefore.stream().filter(w -> !warningsAfter.contains(w)).toList();
        return new Impact(people, added, cleared, items(changesetId, before, after, categoryNames));
    }

    private Set<UUID> touchedTypes(UUID changesetId, RoleSet before, RoleSet after) {
        ChangesetRoles view = changesetRoles.roles(changesetId);
        Set<UUID> touchedRoles = new HashSet<>(view.changed().keySet());
        touchedRoles.addAll(view.assignmentChanged());
        Set<UUID> types = new HashSet<>();
        before.roles().stream().filter(r -> touchedRoles.contains(r.id())).forEach(r -> types.add(r.itemTypeId()));
        after.roles().stream().filter(r -> touchedRoles.contains(r.id())).forEach(r -> types.add(r.itemTypeId()));
        Set<UUID> touchedCategories = changesetCategories.categories(changesetId).changed().keySet();
        before.categories().stream().filter(c -> touchedCategories.contains(c.id()) && "ITEM_TYPE".equals(c.scopeKind())).forEach(c -> types.add(c.scopeId()));
        after.categories().stream().filter(c -> touchedCategories.contains(c.id()) && "ITEM_TYPE".equals(c.scopeKind())).forEach(c -> types.add(c.scopeId()));
        changesetPipelines.changes(changesetId).forEach(p -> types.add(p.itemTypeId()));
        return types;
    }

    /**
     * For each type whose pipeline the changeset changes: its items (the first ITEM_SAMPLE) under live's pipelines and
     * the changeset's, and the categories that differ.
     */
    private List<ItemImpact> items(UUID changesetId, RoleSet before, RoleSet after, Map<UUID, String> categoryNames) {
        Map<UUID, AdminItemDefinitionView> types = new HashMap<>();
        schemaService.getAdminSchema().items().forEach(t -> types.put(t.id(), t));
        List<ItemImpact> impacts = new ArrayList<>();
        for (ChangesetPipelineService.PipelineChange change : changesetPipelines.changes(changesetId)) {
            AdminItemDefinitionView type = types.get(change.itemTypeId());
            if (type == null) continue;
            Optional<Pipeline> was = before.pipelineFor(type.id());
            Optional<Pipeline> will = after.pipelineFor(type.id());
            Map<UUID, int[]> moves = new TreeMap<>();
            List<UUID> itemIds = register.itemIdsOfType(type.id(), ITEM_SAMPLE);
            for (UUID itemId : itemIds) {
                Map<UUID, Object> properties = register.currentPropertiesById(itemId, type.id());
                Set<UUID> had = evaluate(was, properties, itemId);
                Set<UUID> has = evaluate(will, properties, itemId);
                has.stream().filter(c -> !had.contains(c)).forEach(c -> moves.computeIfAbsent(c, k -> new int[2])[0]++);
                had.stream().filter(c -> !has.contains(c)).forEach(c -> moves.computeIfAbsent(c, k -> new int[2])[1]++);
            }
            List<CategoryMove> listed = moves.entrySet().stream()
                    .map(e -> new CategoryMove(categoryNames.getOrDefault(e.getKey(), "?"), e.getValue()[0], e.getValue()[1]))
                    .sorted(java.util.Comparator.comparing(CategoryMove::category)).toList();
            impacts.add(new ItemImpact(type.id(), type.name(), itemIds.size(), register.countItemsOfType(type.id()), listed));
        }
        return impacts;
    }

    private Set<UUID> evaluate(Optional<Pipeline> pipeline, Map<UUID, Object> properties, UUID itemId) {
        Set<UUID> categories = new HashSet<>();
        pipeline.ifPresent(p -> categories.addAll(PipelineEvaluator.evaluate(p, properties, itemId, register)));
        return categories;
    }

    private static Map<UUID, String> names(RoleSet before, RoleSet after) {
        Map<UUID, String> names = new HashMap<>();
        for (CategoryRecord c : before.categories()) names.put(c.id(), c.name());
        for (CategoryRecord c : after.categories()) names.put(c.id(), c.name());
        return names;
    }

    private Set<String> warnings(RoleSet roleSet, Set<UUID> itemTypeIds) {
        Set<String> warnings = new LinkedHashSet<>();
        for (Role role : roleSet.roles()) {
            if (!itemTypeIds.contains(role.itemTypeId())) continue;
            roleWarnings.forRole(role, roleSet).forEach(w -> warnings.add("'" + role.name() + "': " + who(w) + " " + w.message() + "."));
        }
        for (UUID itemTypeId : itemTypeIds) {
            roleWarnings.unseen(itemTypeId, roleSet).forEach(u -> warnings.add(unseen(u)));
        }
        return warnings;
    }

    /** "Pat", "All 3 members of Cover makers", "1 of 2 members of Cover makers (Pat)". */
    private static String who(RoleWarnings.Warning w) {
        if ("USER".equals(w.principalType())) return w.principalName();
        if (w.affected().size() == w.holders()) {
            return w.holders() == 1 ? w.affected().getFirst() + " (in " + w.principalName() + ")" : "All " + w.holders() + " members of " + w.principalName();
        }
        return w.affected().size() + " of " + w.holders() + " members of " + w.principalName() + " (" + String.join(", ", w.affected()) + ")";
    }

    private static String unseen(RoleWarnings.Unseen u) {
        String what = switch (u.kind()) {
            case "CATEGORY" -> "items in '" + u.name() + "'";
            case "PROPERTY" -> "the property " + u.name();
            case "LINK_LIST" -> "the link list '" + u.name() + "'";
            case "BINARY_LINK" -> "the binary link '" + u.name() + "'";
            case "BINARY_LINK_PROPERTY" -> "the '" + u.linkList() + "' binary link property " + u.name();
            default -> "the '" + u.linkList() + "' link property " + u.name();
        };
        return "No one sees " + what + (u.unheld() ? " (only roles no one is assigned include it)." : ".");
    }
}
