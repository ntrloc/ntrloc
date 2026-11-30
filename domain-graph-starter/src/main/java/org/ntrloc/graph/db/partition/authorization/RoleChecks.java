package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.Role.Kind;
import org.ntrloc.graph.db.partition.authorization.repository.Role.LinkCover;
import org.ntrloc.graph.db.partition.authorization.repository.Role.PropertyCover;
import org.ntrloc.graph.db.partition.authorization.repository.RoleStoreReader;
import org.ntrloc.graph.db.partition.schema.ControlledListValues;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminLinkView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Whether one of a principal's roles allows a change, whole: a create is authorized by one creator role
 * (docs/ntrloc-roles-plan.md B.2), an edit by one editor role over one of the item's categories (B.3) -- each
 * satisfying all its conditions, never by combining roles. For a create:
 *
 * <ul>
 *   <li>Required properties, required links and required link properties are implied by the schema; optional
 *       ones must be covered by the role (directly or through a property group).</li>
 *   <li>A controlled-list value must be among the role's allowed values, where it names any.</li>
 *   <li>A link must be to an item carrying one of the role's far categories, where it names any, and the
 *       principal must be able to read that item.</li>
 * </ul>
 */
@Component
public class RoleChecks {

    /** A link the new item is created with: on its own side's perspective, to another item. */
    public record ProposedLink(UUID perspectiveId, UUID linkTypeId, UUID farItemId, boolean farItemIsNew, Map<UUID, Object> properties) {}

    /** The item proposed: its type, properties (by id) and links. */
    public record Proposal(UUID itemTypeId, Map<UUID, Object> properties, List<ProposedLink> links) {}

    /**
     * Facts about other items the check needs, from wherever the caller has them: an existing far item's
     * categories, and whether the principal may read it.
     */
    public interface FarItems {
        Set<UUID> categoryIds(UUID itemId);

        boolean readable(UUID itemId);
    }

    /** Empty when some role allows the proposal; otherwise why not (the reasons of the closest role). */
    public record Outcome(boolean allowed, List<String> reasons) {
        static Outcome allow() {
            return new Outcome(true, List.of());
        }
    }

    private final RoleStoreReader roleReader;
    private final SchemaService schemaService;

    public RoleChecks(RoleStoreReader roleReader, SchemaService schemaService) {
        this.roleReader = roleReader;
        this.schemaService = schemaService;
    }

    /**
     * An edit of an existing item's properties (leaf property id -> new value; null clears it): one editor role
     * whose categories include one of the item's must cover every property changed, each value within its
     * allowed values. Unlike a create, nothing is implied: required properties too must be covered to be edited.
     */
    public Outcome checkItemEdit(UUID userId, Set<UUID> groupIds, UUID itemTypeId, Set<UUID> itemCategoryIds, Map<UUID, Object> changes) {
        if (changes.isEmpty()) return Outcome.allow();
        List<Role> roles = heldRoles(userId, groupIds, itemTypeId, Kind.EDITOR).stream()
                .filter(r -> r.categoryIds().stream().anyMatch(itemCategoryIds::contains)).toList();
        if (roles.isEmpty()) return new Outcome(false, List.of("you hold no role that edits this item"));
        AdminItemDefinitionView type = schemaService.getAdminSchema().items().stream().filter(i -> i.id().equals(itemTypeId)).findFirst().orElse(null);
        if (type == null) return new Outcome(false, List.of("no such item type"));
        Map<UUID, AdminPropertyDefinitionView> typeProperties = RoleCoverage.allLeaves(type.properties(), type.groups());

        List<String> closest = null;
        for (Role role : roles) {
            List<String> reasons = new ArrayList<>();
            checkProperties(role.properties(), changes, typeProperties, RoleCoverage.leaves(role.properties(), type.properties(), type.groups()),
                    "", false, reasons);
            if (reasons.isEmpty()) return Outcome.allow();
            if (closest == null || reasons.size() < closest.size()) closest = reasons;
        }
        return closest(roles, closest, "edit");
    }

    public Outcome check(UUID userId, Set<UUID> groupIds, Proposal proposal, FarItems farItems) {
        List<Role> roles = heldRoles(userId, groupIds, proposal.itemTypeId(), Kind.CREATOR);
        if (roles.isEmpty()) return new Outcome(false, List.of("you hold no role that creates this type"));
        AdminSchemaView schema = schemaService.getAdminSchema();
        AdminItemDefinitionView type = schema.items().stream().filter(i -> i.id().equals(proposal.itemTypeId())).findFirst().orElse(null);
        if (type == null) return new Outcome(false, List.of("no such item type"));

        List<String> closest = null;
        for (Role role : roles) {
            List<String> reasons = reasons(role, proposal, type, schema, farItems);
            if (reasons.isEmpty()) return Outcome.allow();
            if (closest == null || reasons.size() < closest.size()) closest = reasons;
        }
        return closest(roles, closest, "create");
    }

    private static Outcome closest(List<Role> roles, List<String> reasons, String action) {
        List<String> result = new ArrayList<>(reasons);
        if (roles.size() > 1) result.addFirst("none of your roles allows this " + action + " on its own; the closest:");
        return new Outcome(false, result);
    }

    private List<Role> heldRoles(UUID userId, Set<UUID> groupIds, UUID itemTypeId, Kind kind) {
        Set<UUID> held = new java.util.HashSet<>();
        for (Role.Assignment a : roleReader.getAllAssignments()) {
            boolean mine = "USER".equals(a.principalType()) ? a.principalId().equals(userId) : groupIds.contains(a.principalId());
            if (mine) held.add(a.roleId());
        }
        return roleReader.getRolesForItemType(itemTypeId).stream()
                .filter(r -> r.kind() == kind && held.contains(r.id())).toList();
    }

    private List<String> reasons(Role role, Proposal proposal, AdminItemDefinitionView type, AdminSchemaView schema, FarItems farItems) {
        List<String> reasons = new ArrayList<>();
        Map<UUID, AdminPropertyDefinitionView> typeProperties = RoleCoverage.allLeaves(type.properties(), type.groups());
        checkProperties(role.properties(), proposal.properties(), typeProperties,
                RoleCoverage.leaves(role.properties(), type.properties(), type.groups()), "", true, reasons);

        Map<UUID, AdminItemLinkPerspectiveView> perspectives = new HashMap<>();
        if (type.links() != null) type.links().forEach((name, list) -> list.forEach(p -> perspectives.put(p.id(), p)));
        Map<UUID, String> perspectiveNames = new HashMap<>();
        if (type.links() != null) type.links().forEach((name, list) -> list.forEach(p -> perspectiveNames.put(p.id(), name)));
        Map<UUID, LinkCover> covered = new HashMap<>();
        role.links().forEach(l -> covered.put(l.perspectiveId(), l));
        Map<UUID, AdminLinkView> linkTypes = new HashMap<>();
        schema.links().forEach(l -> linkTypes.put(l.id(), l));

        for (ProposedLink link : proposal.links()) {
            AdminItemLinkPerspectiveView perspective = perspectives.get(link.perspectiveId());
            String name = perspectiveNames.getOrDefault(link.perspectiveId(), "a link");
            LinkCover cover = covered.get(link.perspectiveId());
            boolean required = perspective != null && perspective.minCardinality() != null && perspective.minCardinality() > 0;
            if (cover == null && !required) {
                reasons.add("links through '" + name + "' aren't permitted when creating");
                continue;
            }
            if (!link.farItemIsNew() && !farItems.readable(link.farItemId())) {
                reasons.add("you can't see the item linked through '" + name + "'");
            }
            if (cover != null && !cover.farCategoryIds().isEmpty()) {
                if (link.farItemIsNew()) {
                    reasons.add("the item linked through '" + name + "' is new, so its categories aren't known yet");
                } else if (farItems.categoryIds(link.farItemId()).stream().noneMatch(cover.farCategoryIds()::contains)) {
                    reasons.add("the item linked through '" + name + "' isn't in a category this role links to");
                }
            }
            AdminLinkView linkType = linkTypes.get(link.linkTypeId());
            if (linkType != null) {
                List<PropertyCover> linkCovers = cover == null ? List.of() : cover.properties();
                checkProperties(linkCovers, link.properties(), RoleCoverage.allLeaves(linkType.properties(), linkType.groups()),
                        RoleCoverage.leaves(linkCovers, linkType.properties(), linkType.groups()), "'" + name + "' link ", true, reasons);
            }
        }
        return reasons;
    }

    // Each value set must be covered (or, when creating, required -- the schema implies those); a
    // controlled-list value must be allowed where the role names allowed values for that property.
    private static void checkProperties(List<PropertyCover> covers, Map<UUID, Object> values, Map<UUID, AdminPropertyDefinitionView> properties,
                                        Set<UUID> coveredLeaves, String prefix, boolean creating, List<String> reasons) {
        Map<UUID, Set<String>> allowed = new HashMap<>();
        for (PropertyCover cover : covers) {
            if (cover.propertyId() != null && !cover.allowedValues().isEmpty()) allowed.put(cover.propertyId(), cover.allowedValues());
        }
        values.forEach((propertyId, value) -> {
            AdminPropertyDefinitionView property = properties.get(propertyId);
            if (property == null || (creating && value == null)) return; // a create's null sets nothing; an edit's clears
            boolean implied = creating && property.usage() == PropertyUsage.REQUIRED;
            if (!implied && !coveredLeaves.contains(propertyId)) {
                reasons.add(prefix + "property '" + property.name() + (creating ? "' can't be set when creating" : "' can't be changed"));
                return;
            }
            if (value == null) return;
            Set<String> allowedValues = allowed.get(propertyId);
            if (allowedValues == null) return;
            Set<String> allowedKeys = new java.util.HashSet<>();
            allowedValues.forEach(v -> allowedKeys.add(ControlledListValues.key(property.type(), v)));
            Predicate<Object> ok = v -> allowedKeys.contains(ControlledListValues.key(property.type(), v));
            boolean fits = value instanceof Collection<?> many ? many.stream().allMatch(ok) : ok.test(value);
            if (!fits) reasons.add(prefix + "property '" + property.name() + "' must be one of " + new java.util.TreeSet<>(allowedValues));
        });
    }
}
