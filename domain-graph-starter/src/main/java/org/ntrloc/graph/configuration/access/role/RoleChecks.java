/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.ntrloc.graph.configuration.access.role.Role.Kind;
import org.ntrloc.graph.configuration.access.role.Role.RoleLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleProperty;
import org.ntrloc.graph.configuration.schema.list.ControlledListValues;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.springframework.lang.Nullable;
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
 * Whether one of a principal's roles allows a change, whole: a create is authorized by one creator role, an edit by one
 * editor role over one of the item's categories -- each satisfying all its conditions, never by combining roles.
 * For a create:
 *
 * <ul>
 *   <li>Required properties, required links and required link properties are implied by the schema; optional
 *       ones must be included in the role (directly or through a property group).</li>
 *   <li>A controlled-list value must be among the role's allowed values, where it names any.</li>
 *   <li>A link must be to an item carrying one of the role's far categories, where it names any, and the
 *       principal must be able to read that item. A far item created in the same request is judged by the
 *       categories its pipelines decide for it there.</li>
 * </ul>
 */
@Component
public class RoleChecks {

    private static final String PROPERTY_QUOTE = "property '";
    private static final String NOT_SETTABLE = "' can't be set when creating";
    private static final String MUST_BE_ONE_OF = "' must be one of ";

    /**
     * A link the new item is created with: on its own side's perspective, to another item (on its side's perspective).
     *
     * @param perspectiveId its own side's perspective
     * @param linkTypeId the link type
     * @param farItemId the far item
     * @param farItemIsNew whether the far item is new in the same request
     * @param farPerspectiveId the far item's perspective
     * @param properties its properties, by id
     */
    public record ProposedLink(UUID perspectiveId, UUID linkTypeId, UUID farItemId, boolean farItemIsNew, UUID farPerspectiveId,
                               Map<UUID, Object> properties) {}

    /**
     * A binary the new item is created holding, through its binary link's perspective, with the link's properties.
     *
     * @param perspectiveId the perspective
     * @param linkTypeId the link type
     * @param properties the link's properties, by id
     */
    public record ProposedBinaryLink(UUID perspectiveId, UUID linkTypeId, Map<UUID, Object> properties) {}

    /**
     * The item proposed: its type, properties (by id), links and binary links.
     *
     * @param itemTypeId the item type
     * @param properties its properties, by id
     * @param links its links
     * @param binaryLinks its binary links
     */
    public record Proposal(UUID itemTypeId, Map<UUID, Object> properties, List<ProposedLink> links, List<ProposedBinaryLink> binaryLinks) {
        /** Treats unset binary links as none. */
        public Proposal {
            binaryLinks = binaryLinks == null ? List.of() : List.copyOf(binaryLinks);
        }

        /**
         * A proposal with no binary links.
         *
         * @param itemTypeId the item type
         * @param properties its properties, by id
         * @param links its links
         */
        public Proposal(UUID itemTypeId, Map<UUID, Object> properties, List<ProposedLink> links) {
            this(itemTypeId, properties, links, List.of());
        }
    }

    /**
     * Facts about other items the check needs, from wherever the caller has them: a far item's categories (for
     * one new in the same request, those decided for it there), and whether the principal may read an existing one.
     */
    public interface FarItems {
        /**
         * A far item's categories: for one new in the same request, those decided for it there.
         *
         * @param itemId the item
         * @return the categories' ids
         */
        Set<UUID> categoryIds(UUID itemId);

        /**
         * Whether the principal may read an existing item.
         *
         * @param itemId the item
         * @return whether they may
         */
        boolean readable(UUID itemId);

        /**
         * For a far item new in the same request: whether its own creator roles create the link from its side. A link
         * between two new items is allowed by either end, as links between existing ones are, so the other end isn't
         * asked about it.
         *
         * @param farItemId the far item
         * @param farPerspectiveId the far item's perspective
         * @return whether they do
         */
        default boolean createdFromFarSide(UUID farItemId, UUID farPerspectiveId) {
            return false;
        }
    }

    /**
     * Empty when some role allows the proposal; otherwise why not (the reasons of the closest role).
     *
     * @param allowed whether some role allows it
     * @param reasons otherwise, why not
     */
    public record Outcome(boolean allowed, List<String> reasons) {
        static Outcome allow() {
            return new Outcome(true, List.of());
        }
    }

    private final RoleStoreReader roleReader;
    private final SchemaService schemaService;

    /**
     * Creates the checks.
     *
     * @param roleReader reads roles
     * @param schemaService reads the schema
     */
    public RoleChecks(RoleStoreReader roleReader, SchemaService schemaService) {
        this.roleReader = roleReader;
        this.schemaService = schemaService;
    }

    /**
     * An edit of an existing item's properties (leaf property id -> new value; null clears it): one editor role
     * whose categories include one of the item's must include every property changed, each value within its
     * allowed values. Unlike a create, nothing is implied: required properties too must be included to be edited.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @param itemTypeId the item type
     * @param itemCategoryIds the item's categories
     * @param changes the new values, by leaf property id; null clears one
     * @return the outcome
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

    /** What a link change does to the link. */
    public enum LinkChange {
        /** Adds the link. */
        ADD,

        /** Removes it. */
        REMOVE,

        /** Sets its properties. */
        UPDATE
    }

    /**
     * One end of an existing link, or of one about to be added between existing items.
     *
     * @param itemId the item
     * @param itemTypeId the item type
     * @param perspectiveId the perspective
     * @param categoryIds the item's categories
     */
    public record LinkEnd(UUID itemId, UUID itemTypeId, UUID perspectiveId, Set<UUID> categoryIds) {}

    /**
     * A change to a link between ends a and b, of this link type: for an add or edit, the link properties set.
     *
     * @param change CREATED, UPDATED or DELETED
     * @param a one end
     * @param b the other end
     * @param linkTypeId the link type
     * @param properties for an add or edit, the link properties set
     */
    public record ProposedLinkChange(LinkChange change, LinkEnd a, LinkEnd b, UUID linkTypeId, Map<UUID, Object> properties) {}

    /**
     * A change to an existing item's binary link, of this link type: for an add or edit, the link properties set.
     *
     * @param change CREATED, UPDATED or DELETED
     * @param itemId the item
     * @param itemTypeId the item type
     * @param perspectiveId the binary link perspective
     * @param linkTypeId the link type
     * @param properties for an add or edit, the link properties set
     */
    public record ProposedBinaryLinkChange(LinkChange change, UUID itemId, UUID itemTypeId, UUID perspectiveId, UUID linkTypeId,
                                           Map<UUID, Object> properties) {}

    /**
     * A change to a link between existing items, allowed from either side: one editor role on an end's type, over that
     * end's categories, including that end's link list -- adding, editing or removing as asked, the other end in its
     * far categories where it names any and readable by the principal, and every link property set included and within
     * its allowed values: by the properties it sets when adding (required ones implied) for an add, by those it edits
     * for an edit.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @param proposed the change
     * @param readable whether the principal may read an item
     * @return the outcome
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

    /** The role's link list for this end's perspective, if the role is over one of the end's categories. */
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

    /**
     * A create: whether some creator role the principal holds allows the proposal.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @param proposal the proposal
     * @param farItems facts about other items
     * @return the outcome
     */
    public Outcome check(UUID userId, Set<UUID> groupIds, Proposal proposal, FarItems farItems) {
        List<RoleAssessment> assessments = assessCreate(userId, groupIds, proposal, farItems);
        if (assessments.isEmpty()) return new Outcome(false, List.of("you hold no role that creates this type"));
        AdminItemDefinitionView type = typeOf(proposal.itemTypeId());
        if (type == null) return new Outcome(false, List.of("no such item type"));
        Names names = new Names(type, schemaService.getAdminSchema());

        List<String> closest = null;
        for (RoleAssessment assessment : assessments) {
            if (assessment.problems().isEmpty()) return Outcome.allow();
            List<String> reasons = assessment.problems().stream().map(names::describe).toList();
            if (closest == null || reasons.size() < closest.size()) closest = reasons;
        }
        return closest(assessments.stream().map(RoleAssessment::role).toList(), closest, "create");
    }

    /** Something one creator role finds wrong with a proposed item: what the guidance for a create works from. */
    public sealed interface CreateProblem {
        /**
         * A property (or, with a perspective, a link property) the role doesn't let the creator set.
         *
         * @param propertyId the property
         * @param perspectiveId the perspective, for a link property
         */
        record NotSettable(UUID propertyId, @Nullable UUID perspectiveId) implements CreateProblem {}

        /**
         * A value outside the role's allowed values for that property.
         *
         * @param propertyId the property
         * @param perspectiveId the perspective, for a link property
         * @param allowedValues the values allowed
         */
        record NotAllowed(UUID propertyId, @Nullable UUID perspectiveId, Set<String> allowedValues) implements CreateProblem {}

        /**
         * A link through a list the role doesn't permit when creating.
         *
         * @param perspectiveId the perspective
         */
        record LinkNotPermitted(UUID perspectiveId) implements CreateProblem {}

        /**
         * A link to an item the creator can't see.
         *
         * @param perspectiveId the perspective
         * @param farItemId the far item
         */
        record FarItemUnreadable(UUID perspectiveId, UUID farItemId) implements CreateProblem {}

        /**
         * A link to an item in none of the role's far categories; for a new far item, as decided for it in this request.
         *
         * @param perspectiveId the perspective
         * @param farItemId the far item
         * @param farItemIsNew whether the far item is new in the same request
         * @param farCategoryIds the role's far categories
         */
        record FarItemNotInCategories(UUID perspectiveId, UUID farItemId, boolean farItemIsNew, Set<UUID> farCategoryIds)
                implements CreateProblem {}

        /**
         * A binary held through a binary link the role doesn't attach through when creating.
         *
         * @param perspectiveId the perspective
         */
        record BinaryLinkNotPermitted(UUID perspectiveId) implements CreateProblem {}

        /**
         * A binary link property the role doesn't let the creator set, or a value outside its allowed values (allowedValues).
         *
         * @param propertyId the property
         * @param perspectiveId the perspective
         * @param allowedValues the values allowed
         */
        record BinaryLinkPropertyNotSettable(UUID propertyId, UUID perspectiveId, Set<String> allowedValues) implements CreateProblem {}
    }

    /**
     * One held creator role, and what it finds wrong with the proposal (nothing: it allows it).
     *
     * @param role the role
     * @param problems the problems
     */
    public record RoleAssessment(Role role, List<CreateProblem> problems) {}

    /**
     * Each creator role the principal holds for the proposal's type, with its problems; empty when they hold none.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @param proposal the proposal
     * @param farItems facts about other items
     * @return the assessments
     */
    public List<RoleAssessment> assessCreate(UUID userId, Set<UUID> groupIds, Proposal proposal, FarItems farItems) {
        List<Role> roles = heldRoles(userId, groupIds, proposal.itemTypeId(), Kind.CREATOR);
        AdminItemDefinitionView type = typeOf(proposal.itemTypeId());
        if (type == null) return roles.stream().map(r -> new RoleAssessment(r, List.of())).toList();
        AdminSchemaView schema = schemaService.getAdminSchema();
        return roles.stream().map(role -> new RoleAssessment(role, problems(role, proposal, type, schema, farItems))).toList();
    }

    /**
     * Each editor role the principal holds over one of the item's categories, with what it finds wrong with an edit of
     * its properties (as {@link #checkItemEdit} judges it); empty when they hold none.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @param itemTypeId the item type
     * @param itemCategoryIds the item's categories
     * @param changes the new values, by leaf property id; null clears one
     * @return the assessments
     */
    public List<RoleAssessment> assessEdit(UUID userId, Set<UUID> groupIds, UUID itemTypeId, Set<UUID> itemCategoryIds, Map<UUID, Object> changes) {
        List<Role> roles = heldRoles(userId, groupIds, itemTypeId, Kind.EDITOR).stream()
                .filter(r -> r.categoryIds().stream().anyMatch(itemCategoryIds::contains)).toList();
        AdminItemDefinitionView type = typeOf(itemTypeId);
        if (type == null) return roles.stream().map(r -> new RoleAssessment(r, List.of())).toList();
        Map<UUID, AdminPropertyDefinitionView> typeProperties = RolePropertyLeaves.allLeaves(type.properties(), type.groups());
        return roles.stream().map(role -> {
            List<CreateProblem> problems = new ArrayList<>();
            propertyProblems(role.properties(), changes, typeProperties, RolePropertyLeaves.leaves(role.properties(), type.properties(), type.groups()),
                    false, null, problems);
            return new RoleAssessment(role, problems);
        }).toList();
    }

    /**
     * Whether some creator role the principal holds for the type creates links through this list (or the schema requires them).
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @param itemTypeId the item type
     * @param perspectiveId the perspective
     * @return whether one does
     */
    public boolean createsLink(UUID userId, Set<UUID> groupIds, UUID itemTypeId, UUID perspectiveId) {
        AdminItemDefinitionView type = typeOf(itemTypeId);
        if (type == null) return false;
        boolean required = type.links() != null && type.links().values().stream().flatMap(List::stream)
                .anyMatch(p -> p.id().equals(perspectiveId) && isRequired(p));
        return heldRoles(userId, groupIds, itemTypeId, Kind.CREATOR).stream()
                .anyMatch(role -> required || role.links().stream().anyMatch(l -> l.perspectiveId().equals(perspectiveId)));
    }

    @Nullable
    private AdminItemDefinitionView typeOf(UUID itemTypeId) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.id().equals(itemTypeId)).findFirst().orElse(null);
    }

    private static Outcome closest(List<Role> roles, List<String> reasons, String action) {
        List<String> result = new ArrayList<>(reasons);
        if (roles.size() > 1) result.addFirst("none of your roles allows this " + action + " on its own; the closest:");
        return new Outcome(false, result);
    }

    private List<Role> heldRoles(UUID userId, Set<UUID> groupIds, UUID itemTypeId, Kind kind) {
        return roleReader.getHeldRoles(userId, groupIds, itemTypeId, kind);
    }

    private List<CreateProblem> problems(Role role, Proposal proposal, AdminItemDefinitionView type, AdminSchemaView schema, FarItems farItems) {
        List<CreateProblem> problems = new ArrayList<>();
        Map<UUID, AdminPropertyDefinitionView> typeProperties = RolePropertyLeaves.allLeaves(type.properties(), type.groups());
        propertyProblems(role.properties(), proposal.properties(), typeProperties,
                RolePropertyLeaves.leaves(role.properties(), type.properties(), type.groups()), true, null, problems);

        Map<UUID, AdminItemLinkPerspectiveView> perspectives = new HashMap<>();
        if (type.links() != null) type.links().forEach((name, list) -> list.forEach(p -> perspectives.put(p.id(), p)));
        Map<UUID, RoleLink> linksByPerspective = new HashMap<>();
        role.links().forEach(l -> linksByPerspective.put(l.perspectiveId(), l));
        Map<UUID, AdminLinkView> linkTypes = new HashMap<>();
        schema.links().forEach(l -> linkTypes.put(l.id(), l));

        for (ProposedLink link : proposal.links()) {
            UUID perspectiveId = link.perspectiveId();
            linkProblems(link, perspectives.get(perspectiveId), linksByPerspective.get(perspectiveId), linkTypes.get(link.linkTypeId()),
                    farItems, problems);
        }
        binaryLinkProblems(role, proposal, type, schema, problems);
        return problems;
    }

    /**
     * Each binary the new item is created holding: through a binary link the role includes (or the schema requires),
     * with only the link properties the role sets (required ones implied), as for item links.
     */
    private static void binaryLinkProblems(Role role, Proposal proposal, AdminItemDefinitionView type, AdminSchemaView schema,
                                           List<CreateProblem> problems) {
        for (ProposedBinaryLink link : proposal.binaryLinks()) {
            binaryLinkProblems(role, link, type, schema, problems);
        }
    }

    private static void binaryLinkProblems(Role role, ProposedBinaryLink link, AdminItemDefinitionView type, AdminSchemaView schema,
                                           List<CreateProblem> problems) {
        AdminBinaryLinkPerspectiveView perspective = type.binaryLinks().values().stream()
                .filter(p -> p.id().equals(link.perspectiveId())).findFirst().orElse(null);
        Role.RoleBinaryLink roleLink = role.binaryLinks().stream()
                .filter(l -> l.perspectiveId().equals(link.perspectiveId())).findFirst().orElse(null);
        boolean required = perspective != null && perspective.minCardinality() != null && perspective.minCardinality() > 0;
        if (roleLink == null && !required) {
            problems.add(new CreateProblem.BinaryLinkNotPermitted(link.perspectiveId()));
            return;
        }
        AdminBinaryLinkView linkType = schema.binaryLinks().stream().filter(l -> l.id().equals(link.linkTypeId())).findFirst().orElse(null);
        if (linkType == null) return;
        List<RoleProperty> roleProperties = roleLink == null ? List.of() : roleLink.properties();
        List<CreateProblem> propertyProblems = new ArrayList<>();
        propertyProblems(roleProperties, link.properties(), RolePropertyLeaves.allLeaves(linkType.properties(), linkType.groups()),
                RolePropertyLeaves.leaves(roleProperties, linkType.properties(), linkType.groups()), true, null, propertyProblems);
        for (CreateProblem p : propertyProblems) {
            problems.add(switch (p) {
                case CreateProblem.NotSettable n -> new CreateProblem.BinaryLinkPropertyNotSettable(n.propertyId(), link.perspectiveId(), Set.of());
                case CreateProblem.NotAllowed n -> new CreateProblem.BinaryLinkPropertyNotSettable(n.propertyId(), link.perspectiveId(),
                        n.allowedValues());
                default -> p;
            });
        }
    }

    /**
     * A change to an existing item's binary link, as for an item link from the item's side: one editor role over one of
     * the item's categories, including the binary link, adding, editing or removing as asked, with every link property
     * set included and within its allowed values (required ones implied for an add).
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @param proposed the change
     * @param itemCategoryIds the item's categories
     * @return the outcome
     */
    public Outcome checkBinaryLinkChange(UUID userId, Set<UUID> groupIds, ProposedBinaryLinkChange proposed, Set<UUID> itemCategoryIds) {
        AdminBinaryLinkView linkType = schemaService.getAdminSchema().binaryLinks().stream()
                .filter(l -> l.id().equals(proposed.linkTypeId())).findFirst().orElse(null);
        List<Role> considered = new ArrayList<>();
        List<String> closest = null;
        for (Role role : heldRoles(userId, groupIds, proposed.itemTypeId(), Kind.EDITOR)) {
            Role.RoleBinaryLink roleLink = binaryLinkOn(role, proposed.perspectiveId(), itemCategoryIds);
            if (roleLink == null) continue;
            considered.add(role);
            List<String> reasons = binaryLinkChangeReasons(roleLink, proposed, linkType);
            if (reasons.isEmpty()) return Outcome.allow();
            if (closest == null || reasons.size() < closest.size()) closest = reasons;
        }
        if (considered.isEmpty()) return new Outcome(false, List.of("you hold no role that changes this item's binaries"));
        return closest(considered, closest, "binary link change");
    }

    /** The role's binary link for this perspective, if the role is over one of the item's categories. */
    private static Role.RoleBinaryLink binaryLinkOn(Role role, UUID perspectiveId, Set<UUID> itemCategoryIds) {
        if (role.categoryIds().stream().noneMatch(itemCategoryIds::contains)) return null;
        return role.binaryLinks().stream().filter(l -> l.perspectiveId().equals(perspectiveId)).findFirst().orElse(null);
    }

    private static List<String> binaryLinkChangeReasons(Role.RoleBinaryLink roleLink, ProposedBinaryLinkChange proposed,
                                                        AdminBinaryLinkView linkType) {
        List<String> reasons = new ArrayList<>();
        LinkChange change = proposed.change();
        if (change == LinkChange.ADD && !roleLink.canAdd()) reasons.add("this role doesn't attach binaries through it");
        if (change == LinkChange.UPDATE && !roleLink.canEdit()) reasons.add("this role doesn't edit these binary links");
        if (change == LinkChange.REMOVE && !roleLink.canRemove()) reasons.add("this role doesn't detach binaries from it");
        if (linkType != null && change != LinkChange.REMOVE) {
            boolean adding = change == LinkChange.ADD;
            List<RoleProperty> roleProperties = adding ? roleLink.addProperties() : roleLink.properties();
            checkProperties(roleProperties, proposed.properties(), RolePropertyLeaves.allLeaves(linkType.properties(), linkType.groups()),
                    RolePropertyLeaves.leaves(roleProperties, linkType.properties(), linkType.groups()), "link ", adding, reasons);
        }
        return reasons;
    }

    private static void linkProblems(ProposedLink link, AdminItemLinkPerspectiveView perspective, RoleLink roleLink,
                                     AdminLinkView linkType, FarItems farItems, List<CreateProblem> problems) {
        UUID perspectiveId = link.perspectiveId();
        if (roleLink == null && !isRequired(perspective)) {
            if (!(link.farItemIsNew() && farItems.createdFromFarSide(link.farItemId(), link.farPerspectiveId()))) {
                problems.add(new CreateProblem.LinkNotPermitted(perspectiveId));
            }
            return;
        }
        if (!link.farItemIsNew() && !farItems.readable(link.farItemId())) {
            problems.add(new CreateProblem.FarItemUnreadable(perspectiveId, link.farItemId()));
        }
        if (roleLink != null && !roleLink.farCategoryIds().isEmpty()
                && farItems.categoryIds(link.farItemId()).stream().noneMatch(roleLink.farCategoryIds()::contains)) {
            problems.add(new CreateProblem.FarItemNotInCategories(perspectiveId, link.farItemId(), link.farItemIsNew(), roleLink.farCategoryIds()));
        }
        if (linkType != null) {
            List<RoleProperty> linkProperties = roleLink == null ? List.of() : roleLink.properties();
            propertyProblems(linkProperties, link.properties(), RolePropertyLeaves.allLeaves(linkType.properties(), linkType.groups()),
                    RolePropertyLeaves.leaves(linkProperties, linkType.properties(), linkType.groups()), true, perspectiveId, problems);
        }
    }

    private static boolean isRequired(AdminItemLinkPerspectiveView perspective) {
        return perspective != null && perspective.minCardinality() != null && perspective.minCardinality() > 0;
    }

    /** A create's problems in words, the item's own type naming its properties and link lists. */
    private static final class Names {
        private final Map<UUID, String> perspectives = new HashMap<>();
        private final Map<UUID, String> properties = new HashMap<>();

        Names(AdminItemDefinitionView type, AdminSchemaView schema) {
            RolePropertyLeaves.allLeaves(type.properties(), type.groups()).forEach((id, p) -> properties.put(id, p.name()));
            schema.links().forEach(l -> RolePropertyLeaves.allLeaves(l.properties(), l.groups()).forEach((id, p) -> properties.put(id, p.name())));
            if (type.links() != null) type.links().forEach((name, list) -> list.forEach(p -> perspectives.put(p.id(), name)));
            type.binaryLinks().forEach((name, p) -> perspectives.put(p.id(), name));
            schema.binaryLinks().forEach(l -> RolePropertyLeaves.allLeaves(l.properties(), l.groups()).forEach((id, p) -> properties.put(id, p.name())));
        }

        String describe(CreateProblem problem) {
            return switch (problem) {
                case CreateProblem.NotSettable p -> prefix(p.perspectiveId()) + PROPERTY_QUOTE + properties.get(p.propertyId()) + NOT_SETTABLE;
                case CreateProblem.NotAllowed p -> prefix(p.perspectiveId()) + PROPERTY_QUOTE + properties.get(p.propertyId()) + MUST_BE_ONE_OF
                        + new java.util.TreeSet<>(p.allowedValues());
                case CreateProblem.LinkNotPermitted p -> "links through '" + list(p.perspectiveId()) + "' aren't permitted when creating";
                case CreateProblem.FarItemUnreadable p -> "you can't see the item linked through '" + list(p.perspectiveId()) + "'";
                case CreateProblem.FarItemNotInCategories p -> "the item linked through '" + list(p.perspectiveId()) + "' isn't in a category this role links to";
                case CreateProblem.BinaryLinkNotPermitted p -> "binaries through '" + list(p.perspectiveId()) + "' aren't permitted when creating";
                case CreateProblem.BinaryLinkPropertyNotSettable p -> p.allowedValues().isEmpty()
                        ? "'" + list(p.perspectiveId()) + "' binary link property '" + properties.get(p.propertyId()) + NOT_SETTABLE
                        : "'" + list(p.perspectiveId()) + "' binary link property '" + properties.get(p.propertyId()) + MUST_BE_ONE_OF
                                + new java.util.TreeSet<>(p.allowedValues());
            };
        }

        private String list(UUID perspectiveId) {
            return perspectives.getOrDefault(perspectiveId, "a link");
        }

        private String prefix(@Nullable UUID perspectiveId) {
            return perspectiveId == null ? "" : "'" + list(perspectiveId) + "' link ";
        }
    }

    /**
     * Each value set must be included (or, when creating, required -- the schema implies those); a controlled-list
     * value must be allowed where the role names allowed values for that property.
     */
    private static void checkProperties(List<RoleProperty> roleProperties, Map<UUID, Object> values, Map<UUID, AdminPropertyDefinitionView> properties,
                                        Set<UUID> includedLeaves, String prefix, boolean creating, List<String> reasons) {
        List<CreateProblem> problems = new ArrayList<>();
        propertyProblems(roleProperties, values, properties, includedLeaves, creating, null, problems);
        for (CreateProblem problem : problems) {
            switch (problem) {
                case CreateProblem.NotSettable p -> reasons.add(prefix + PROPERTY_QUOTE + properties.get(p.propertyId()).name()
                        + (creating ? NOT_SETTABLE : "' can't be changed"));
                case CreateProblem.NotAllowed p -> reasons.add(prefix + PROPERTY_QUOTE + properties.get(p.propertyId()).name()
                        + MUST_BE_ONE_OF + new java.util.TreeSet<>(p.allowedValues()));
                default -> throw new IllegalStateException("not a property problem: " + problem);
            }
        }
    }

    private static void propertyProblems(List<RoleProperty> roleProperties, Map<UUID, Object> values, Map<UUID, AdminPropertyDefinitionView> properties,
                                         Set<UUID> includedLeaves, boolean creating, @Nullable UUID perspectiveId, List<CreateProblem> problems) {
        Map<UUID, Set<String>> allowed = allowedValuesByProperty(roleProperties);
        values.forEach((propertyId, value) -> {
            AdminPropertyDefinitionView property = properties.get(propertyId);
            if (property == null || (creating && value == null)) return; // a create's null sets nothing; an edit's clears
            boolean implied = creating && property.usage().requiredOnCreate();
            if (!implied && !includedLeaves.contains(propertyId)) {
                problems.add(new CreateProblem.NotSettable(propertyId, perspectiveId));
            } else if (value != null && !isAllowed(property, value, allowed.get(propertyId))) {
                problems.add(new CreateProblem.NotAllowed(propertyId, perspectiveId, allowed.get(propertyId)));
            }
        });
    }

    private static Map<UUID, Set<String>> allowedValuesByProperty(List<RoleProperty> roleProperties) {
        Map<UUID, Set<String>> allowed = new HashMap<>();
        for (RoleProperty roleProperty : roleProperties) {
            if (roleProperty.propertyId() != null && !roleProperty.allowedValues().isEmpty()) allowed.put(roleProperty.propertyId(), roleProperty.allowedValues());
        }
        return allowed;
    }

    /**
     * Whether a creator role lets this value be set on the property (included or required, and among its allowed values).
     *
     * @param role the role
     * @param type the item type
     * @param propertyId the property
     * @param value the value
     * @return whether it does
     */
    public static boolean allows(Role role, AdminItemDefinitionView type, UUID propertyId, Object value) {
        Map<UUID, AdminPropertyDefinitionView> properties = RolePropertyLeaves.allLeaves(type.properties(), type.groups());
        List<CreateProblem> problems = new ArrayList<>();
        propertyProblems(role.properties(), java.util.Collections.singletonMap(propertyId, value), properties,
                RolePropertyLeaves.leaves(role.properties(), type.properties(), type.groups()), true, null, problems);
        return problems.isEmpty();
    }

    /** A value (or each of a set's values) is among the allowed values, if the role names any. */
    private static boolean isAllowed(AdminPropertyDefinitionView property, Object value, Set<String> allowedValues) {
        if (allowedValues == null) return true;
        Set<String> allowedKeys = new java.util.HashSet<>();
        allowedValues.forEach(v -> allowedKeys.add(ControlledListValues.key(property.type(), v)));
        Predicate<Object> ok = v -> allowedKeys.contains(ControlledListValues.key(property.type(), v));
        return value instanceof Collection<?> many ? many.stream().allMatch(ok) : ok.test(value);
    }
}
