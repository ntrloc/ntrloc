package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.Role.Kind;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleLink;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleProperty;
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
 *       ones must be included in the role (directly or through a property group).</li>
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
     * whose categories include one of the item's must include every property changed, each value within its
     * allowed values. Unlike a create, nothing is implied: required properties too must be included to be edited.
     */
    public Outcome checkItemEdit(UUID userId, Set<UUID> groupIds, UUID itemTypeId, Set<UUID> itemCategoryIds, Map<UUID, Object> changes) {
        if (changes.isEmpty()) return Outcome.allow();
        List<Role> roles = heldRoles(userId, groupIds, itemTypeId, Kind.EDITOR).stream()
                .filter(r -> r.categoryIds().stream().anyMatch(itemCategoryIds::contains)).toList();
        if (roles.isEmpty()) return new Outcome(false, List.of("you hold no role that edits this item"));
        AdminItemDefinitionView type = schemaService.getAdminSchema().items().stream().filter(i -> i.id().equals(itemTypeId)).findFirst().orElse(null);
        if (type == null) return new Outcome(false, List.of("no such item type"));
        Map<UUID, AdminPropertyDefinitionView> typeProperties = RolePropertyLeaves.allLeaves(type.properties(), type.groups());

        List<String> closest = null;
        for (Role role : roles) {
            List<String> reasons = new ArrayList<>();
            checkProperties(role.properties(), changes, typeProperties, RolePropertyLeaves.leaves(role.properties(), type.properties(), type.groups()),
                    "", false, reasons);
            if (reasons.isEmpty()) return Outcome.allow();
            if (closest == null || reasons.size() < closest.size()) closest = reasons;
        }
        return closest(roles, closest, "edit");
    }

    /** What a link change does to the link: adds it, removes it, or sets its properties. */
    public enum LinkChange { ADD, REMOVE, UPDATE }

    /** One end of an existing link, or of one about to be added between existing items. */
    public record LinkEnd(UUID itemId, UUID itemTypeId, UUID perspectiveId, Set<UUID> categoryIds) {}

    /** A change to a link between ends a and b, of this link type: for an add or edit, the link properties set. */
    public record ProposedLinkChange(LinkChange change, LinkEnd a, LinkEnd b, UUID linkTypeId, Map<UUID, Object> properties) {}

    /**
     * A change to a link between existing items (docs/ntrloc-roles-plan.md B.4), allowed from either side: one
     * editor role on an end's type, over that end's categories, including that end's link list -- adding,
     * editing or removing as asked, the other end in its far categories where it names any and readable by the
     * principal, and every link property set included and within its allowed values: by the properties it sets
     * when adding (required ones implied) for an add, by those it edits for an edit.
     */
    public Outcome checkLinkChange(UUID userId, Set<UUID> groupIds, ProposedLinkChange proposed, Predicate<UUID> readable) {
        AdminLinkView linkType = schemaService.getAdminSchema().links().stream()
                .filter(l -> l.id().equals(proposed.linkTypeId())).findFirst().orElse(null);
        List<Role> considered = new ArrayList<>();
        List<String> closest = null;
        for (LinkEnd[] ends : List.of(new LinkEnd[]{proposed.a(), proposed.b()}, new LinkEnd[]{proposed.b(), proposed.a()})) {
            LinkEnd mine = ends[0];
            for (Role role : heldRoles(userId, groupIds, mine.itemTypeId(), Kind.EDITOR)) {
                RoleLink roleLink = linkListOn(role, mine);
                if (roleLink == null) continue;
                considered.add(role);
                List<String> reasons = linkChangeReasons(roleLink, proposed, ends[1], linkType, readable);
                if (reasons.isEmpty()) return Outcome.allow();
                if (closest == null || reasons.size() < closest.size()) closest = reasons;
            }
        }
        if (considered.isEmpty()) return new Outcome(false, List.of("you hold no role that changes these links, on either side"));
        return closest(considered, closest, "link change");
    }

    // The role's link list for this end's perspective, if the role is over one of the end's categories.
    private static RoleLink linkListOn(Role role, LinkEnd end) {
        if (role.categoryIds().stream().noneMatch(end.categoryIds()::contains)) return null;
        return role.links().stream().filter(l -> l.perspectiveId().equals(end.perspectiveId())).findFirst().orElse(null);
    }

    private static List<String> linkChangeReasons(RoleLink roleLink, ProposedLinkChange proposed, LinkEnd far, AdminLinkView linkType,
                                                  Predicate<UUID> readable) {
        List<String> reasons = new ArrayList<>();
        LinkChange change = proposed.change();
        if (change == LinkChange.ADD && !roleLink.canAdd()) reasons.add("this role doesn't add these links");
        if (change == LinkChange.UPDATE && !roleLink.canEdit()) reasons.add("this role doesn't edit these links");
        if (change == LinkChange.REMOVE && !roleLink.canRemove()) reasons.add("this role doesn't remove these links");
        if (!roleLink.farCategoryIds().isEmpty() && far.categoryIds().stream().noneMatch(roleLink.farCategoryIds()::contains)) {
            reasons.add("the item at the other end isn't in a category this role links to");
        }
        if (!readable.test(far.itemId())) reasons.add("you can't see the item at the other end");
        if (linkType != null) {
            boolean adding = change == LinkChange.ADD;
            List<RoleProperty> roleProperties = adding ? roleLink.addProperties() : roleLink.properties();
            checkProperties(roleProperties, proposed.properties(), RolePropertyLeaves.allLeaves(linkType.properties(), linkType.groups()),
                    RolePropertyLeaves.leaves(roleProperties, linkType.properties(), linkType.groups()), "link ",
                    adding, reasons); // a link added carries its required properties, implied
        }
        return reasons;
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
        Map<UUID, AdminPropertyDefinitionView> typeProperties = RolePropertyLeaves.allLeaves(type.properties(), type.groups());
        checkProperties(role.properties(), proposal.properties(), typeProperties,
                RolePropertyLeaves.leaves(role.properties(), type.properties(), type.groups()), "", true, reasons);

        Map<UUID, AdminItemLinkPerspectiveView> perspectives = new HashMap<>();
        if (type.links() != null) type.links().forEach((name, list) -> list.forEach(p -> perspectives.put(p.id(), p)));
        Map<UUID, String> perspectiveNames = new HashMap<>();
        if (type.links() != null) type.links().forEach((name, list) -> list.forEach(p -> perspectiveNames.put(p.id(), name)));
        Map<UUID, RoleLink> linksByPerspective = new HashMap<>();
        role.links().forEach(l -> linksByPerspective.put(l.perspectiveId(), l));
        Map<UUID, AdminLinkView> linkTypes = new HashMap<>();
        schema.links().forEach(l -> linkTypes.put(l.id(), l));

        for (ProposedLink link : proposal.links()) {
            UUID perspectiveId = link.perspectiveId();
            linkReasons(link, perspectives.get(perspectiveId), perspectiveNames.getOrDefault(perspectiveId, "a link"),
                    linksByPerspective.get(perspectiveId), linkTypes.get(link.linkTypeId()), farItems, reasons);
        }
        return reasons;
    }

    private static void linkReasons(ProposedLink link, AdminItemLinkPerspectiveView perspective, String name, RoleLink roleLink,
                                    AdminLinkView linkType, FarItems farItems, List<String> reasons) {
        if (roleLink == null && !isRequired(perspective)) {
            reasons.add("links through '" + name + "' aren't permitted when creating");
            return;
        }
        if (!link.farItemIsNew() && !farItems.readable(link.farItemId())) {
            reasons.add("you can't see the item linked through '" + name + "'");
        }
        String farCategoryProblem = farCategoryProblem(roleLink, link, farItems);
        if (farCategoryProblem != null) reasons.add("the item linked through '" + name + "' " + farCategoryProblem);
        if (linkType != null) {
            List<RoleProperty> linkProperties = roleLink == null ? List.of() : roleLink.properties();
            checkProperties(linkProperties, link.properties(), RolePropertyLeaves.allLeaves(linkType.properties(), linkType.groups()),
                    RolePropertyLeaves.leaves(linkProperties, linkType.properties(), linkType.groups()), "'" + name + "' link ", true, reasons);
        }
    }

    private static boolean isRequired(AdminItemLinkPerspectiveView perspective) {
        return perspective != null && perspective.minCardinality() != null && perspective.minCardinality() > 0;
    }

    // Why the item at a new link's far end doesn't do for the role's far categories, if it doesn't.
    private static String farCategoryProblem(RoleLink roleLink, ProposedLink link, FarItems farItems) {
        if (roleLink == null || roleLink.farCategoryIds().isEmpty()) return null;
        if (link.farItemIsNew()) return "is new, so its categories aren't known yet";
        if (farItems.categoryIds(link.farItemId()).stream().noneMatch(roleLink.farCategoryIds()::contains)) {
            return "isn't in a category this role links to";
        }
        return null;
    }

    // Each value set must be included (or, when creating, required -- the schema implies those); a
    // controlled-list value must be allowed where the role names allowed values for that property.
    private static void checkProperties(List<RoleProperty> roleProperties, Map<UUID, Object> values, Map<UUID, AdminPropertyDefinitionView> properties,
                                        Set<UUID> includedLeaves, String prefix, boolean creating, List<String> reasons) {
        Map<UUID, Set<String>> allowed = allowedValuesByProperty(roleProperties);
        values.forEach((propertyId, value) -> {
            AdminPropertyDefinitionView property = properties.get(propertyId);
            if (property == null || (creating && value == null)) return; // a create's null sets nothing; an edit's clears
            String problem = propertyProblem(property, value, includedLeaves.contains(propertyId), allowed.get(propertyId), creating);
            if (problem != null) reasons.add(prefix + "property '" + property.name() + problem);
        });
    }

    private static Map<UUID, Set<String>> allowedValuesByProperty(List<RoleProperty> roleProperties) {
        Map<UUID, Set<String>> allowed = new HashMap<>();
        for (RoleProperty roleProperty : roleProperties) {
            if (roleProperty.propertyId() != null && !roleProperty.allowedValues().isEmpty()) allowed.put(roleProperty.propertyId(), roleProperty.allowedValues());
        }
        return allowed;
    }

    private static String propertyProblem(AdminPropertyDefinitionView property, Object value, boolean included, Set<String> allowedValues, boolean creating) {
        boolean implied = creating && property.usage() == PropertyUsage.REQUIRED;
        if (!implied && !included) return creating ? "' can't be set when creating" : "' can't be changed";
        if (value != null && !isAllowed(property, value, allowedValues)) return "' must be one of " + new java.util.TreeSet<>(allowedValues);
        return null;
    }

    // A value (or each of a set's values) is among the allowed values, if the role names any.
    private static boolean isAllowed(AdminPropertyDefinitionView property, Object value, Set<String> allowedValues) {
        if (allowedValues == null) return true;
        Set<String> allowedKeys = new java.util.HashSet<>();
        allowedValues.forEach(v -> allowedKeys.add(ControlledListValues.key(property.type(), v)));
        Predicate<Object> ok = v -> allowedKeys.contains(ControlledListValues.key(property.type(), v));
        return value instanceof Collection<?> many ? many.stream().allMatch(ok) : ok.test(value);
    }
}
