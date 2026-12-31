/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view;

import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.role.HeldRoles;
import org.ntrloc.graph.configuration.access.role.RolePropertyLeaves;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.configuration.access.role.Role.Kind;
import org.ntrloc.graph.configuration.access.role.Role.RoleBinaryLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleProperty;
import org.ntrloc.graph.configuration.access.role.RoleStoreReader;
import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.configuration.schema.list.AllowedControlledListValue;
import org.ntrloc.graph.configuration.schema.list.ControlledListService;
import org.ntrloc.graph.configuration.schema.list.ControlledListValues;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionBinaryTypeView;
import org.ntrloc.graph.configuration.schema.view.TargetEntityView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryBinaryLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryBinaryLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryTypeView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminLinkView;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyGroupView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminTraitDefinitionView;
import org.ntrloc.graph.inventory.item.conformance.InUse;
import org.ntrloc.graph.inventory.item.conformance.InUseRegister;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.view.user.CreateBinaryLinkView;
import org.ntrloc.graph.configuration.schema.view.user.CreateItemTypeView;
import org.ntrloc.graph.configuration.schema.view.user.CreateLinkView;
import org.ntrloc.graph.configuration.schema.view.user.CreatePropertyGroupView;
import org.ntrloc.graph.configuration.schema.view.user.CreatePropertyView;
import org.ntrloc.graph.configuration.schema.view.user.CreateSchemaView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionBinaryLinkView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionItemTypeView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionLinkView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionPropertyGroupView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionPropertyView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionSchemaView;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.lang.Nullable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The schema as one user sees it, in two parts: what may appear on what they can read (ProjectionSchemaView), and what
 * they may create (CreateSchemaView) -- the admin schema cut down to what their roles reach, by name.
 *
 * <p>What they can read is the union over every category their roles name -- what they could see on some item of a
 * type; what they can see on a particular item is that item's projection to say. A property's cardinality there is the
 * widest any revision in use gives it, and a deprecated property is there while some item still holds it (InUse).
 * What they can set when creating is likewise the union over their creator roles for the type, though a create must
 * still fit within one of them (RoleChecks). Required properties and links can always be set when creating. An admin
 * sees and may set everything.
 */
@Service
public class UserSchemaService {

    private final SchemaService schemaService;
    private final AccessService accessService;
    private final RoleStoreReader roleReader;
    private final ControlledListService controlledLists;
    private final ObjectMapper objectMapper;
    private final InUse inUse;

    /**
     * Creates the service.
     *
     * @param schemaService reads the schema
     * @param accessService reads users' grants
     * @param roleReader reads held roles
     * @param controlledLists reads controlled lists
     * @param objectMapper copies prefills
     * @param inUse what's in use
     */
    public UserSchemaService(SchemaService schemaService, AccessService accessService, RoleStoreReader roleReader,
                             ControlledListService controlledLists, ObjectMapper objectMapper, InUse inUse) {
        this.schemaService = schemaService;
        this.accessService = accessService;
        this.roleReader = roleReader;
        this.controlledLists = controlledLists;
        this.objectMapper = objectMapper;
        this.inUse = inUse;
    }

    /**
     * What may appear on what this user can read.
     *
     * @param user the user
     * @return the view
     */
    @PreAuthorize("#user != null")
    public ProjectionSchemaView getProjectionSchema(NtrlocPrincipal user) {
        return getProjectionSchema(accessService.getUserGrants(user));
    }

    /**
     * What may appear on what the user these grants are for can read.
     *
     * @param grants the user's grants
     * @return the view
     */
    @PreAuthorize("#grants != null")
    public ProjectionSchemaView getProjectionSchema(UserGrantsView grants) {
        AdminSchemaView admin = schemaService.getAdminSchema();
        Build build = new Build(admin, grants, null, Set.of(), (userId, groupIds, itemTypeId, kind) -> List.of());
        Map<UUID, InUseRegister.InUse> used = inUse.all();
        List<ProjectionItemTypeView> items = admin.items().stream()
                .filter(type -> grants.mayReadItemType(type.id()))
                .map(type -> build.projectionType(type, used))
                .toList();
        List<ProjectionBinaryTypeView> binaryTypes = admin.binaryTypes().stream().map(build::projectionBinaryType).toList();
        return new ProjectionSchemaView(items, binaryTypes, admin.schemaRevision());
    }

    /**
     * What this user may create.
     *
     * @param user the user
     * @return the view
     */
    @PreAuthorize("#user != null")
    public CreateSchemaView getCreateSchema(NtrlocPrincipal user) {
        return getCreateSchema(accessService.getUserGrants(user), user.id(), user.groupIds(), roleReader::getHeldRoles);
    }

    /**
     * What the user these grants are for may create, with the creator roles held as {@code heldRoles} has them (a changeset's, in a sandbox).
     *
     * @param grants the user's grants
     * @param userId the user
     * @param groupIds the groups they're in
     * @param heldRoles the roles they hold
     * @return the view
     */
    @PreAuthorize("#grants != null")
    public CreateSchemaView getCreateSchema(UserGrantsView grants, UUID userId, Set<UUID> groupIds, HeldRoles heldRoles) {
        AdminSchemaView admin = schemaService.getAdminSchema();
        Build build = new Build(admin, grants, userId, groupIds, heldRoles);
        List<CreateItemTypeView> items = admin.items().stream()
                .filter(type -> !type.abstractType() && grants.mayCreateItemType(type.id()))
                .map(build::createType)
                .toList();
        return new CreateSchemaView(items, admin.schemaRevision());
    }

    /** One user's build: what they can read, by id, worked out once; then each type in turn. */
    private final class Build {

        private final AdminSchemaView admin;
        private final UserGrantsView grants;
        private final UUID userId;
        private final Set<UUID> groupIds;
        private final HeldRoles heldRoles;
        private final Set<UUID> readableProperties;
        private final Set<UUID> readableLinkProperties;
        private final Set<UUID> readablePerspectives;
        // Null for an admin, who reads them all.
        @Nullable
        private final Set<UUID> readableBinaryPerspectives;
        private final Set<UUID> readableBinaryLinkProperties;
        private final Map<UUID, AdminLinkView> linkTypes = new HashMap<>();
        private final Map<String, AdminItemDefinitionView> typesByName = new HashMap<>();
        private final Map<UUID, List<AllowedControlledListValue>> listValues = new HashMap<>();

        Build(AdminSchemaView admin, UserGrantsView grants, UUID userId, Set<UUID> groupIds, HeldRoles heldRoles) {
            this.heldRoles = heldRoles;
            this.admin = admin;
            this.grants = grants;
            this.userId = userId;
            this.groupIds = groupIds;
            this.readableProperties = union(grants.propertyReadGrantsByCategory());
            this.readableLinkProperties = union(grants.linkPropertyReadGrantsByCategory());
            this.readablePerspectives = union(grants.linkPerspectiveReadGrantsByCategory());
            Map<UUID, Set<UUID>> binaryReadThrough = grants.binaryLinkReadThrough();
            this.readableBinaryPerspectives = binaryReadThrough == null ? null : union(binaryReadThrough);
            this.readableBinaryLinkProperties = union(grants.binaryLinks().propertyReadByCategory());
            admin.links().forEach(l -> linkTypes.put(l.id(), l));
            admin.items().forEach(t -> typesByName.put(t.name(), t));
        }

        ProjectionItemTypeView projectionType(AdminItemDefinitionView type, Map<UUID, InUseRegister.InUse> used) {
            Map<String, ProjectionLinkView> links = new LinkedHashMap<>();
            if (type.links() != null) {
                type.links().forEach((name, ends) -> ends.forEach(end -> {
                    if (!links.containsKey(name)) {
                        ProjectionLinkView link = projectionLink(name, end, used);
                        if (link != null) links.put(name, link);
                    }
                }));
            }
            Set<UUID> readable = grants.isAdmin() ? null : readableProperties;
            Shown<ProjectionPropertyView, ProjectionPropertyGroupView> contents = projectionContents(type.properties(), type.groups(), readable,
                    used.get(type.id()), true);
            Map<String, ProjectionBinaryLinkView> binaryLinks = new TreeMap<>();
            type.binaryLinks().forEach((name, perspective) -> {
                ProjectionBinaryLinkView link = projectionBinaryLink(perspective, used);
                if (link != null) binaryLinks.put(name, link);
            });
            return new ProjectionItemTypeView(type.name(), type.description(), type.abstractType(), supertypeName(type), contents.properties(),
                    contents.groups(), links, binaryLinks, sortable(type, contents));
        }

        CreateItemTypeView createType(AdminItemDefinitionView type) {
            List<Role> creators = creatorRoles(type.id());
            Creation creation = creation(creators.stream().map(Role::properties).toList(), type.properties(), type.groups());
            Map<String, CreateLinkView> links = new LinkedHashMap<>();
            if (type.links() != null) {
                type.links().forEach((name, ends) -> ends.forEach(end -> {
                    if (!links.containsKey(name)) {
                        CreateLinkView link = createLink(name, end, creators);
                        if (link != null) links.put(name, link);
                    }
                }));
            }
            Map<String, CreateBinaryLinkView> binaryLinks = new TreeMap<>();
            type.binaryLinks().forEach((name, perspective) -> {
                CreateBinaryLinkView link = createBinaryLink(perspective, creators);
                if (link != null) binaryLinks.put(name, link);
            });
            Shown<CreatePropertyView, CreatePropertyGroupView> contents = createContents(type.properties(), type.groups(), creation);
            return new CreateItemTypeView(type.name(), type.description(), supertypeName(type), contents.properties(), contents.groups(), links,
                    binaryLinks);
        }

        // A binary link the user may fill when creating: a required one, or one a creator role includes.
        @Nullable
        private CreateBinaryLinkView createBinaryLink(AdminBinaryLinkPerspectiveView perspective, List<Role> creators) {
            List<RoleBinaryLink> roleLinks = creators.stream().flatMap(r -> r.binaryLinks().stream())
                    .filter(c -> c.perspectiveId().equals(perspective.id())).toList();
            int min = perspective.minCardinality() == null ? 0 : perspective.minCardinality();
            if (!grants.isAdmin() && min == 0 && roleLinks.isEmpty()) return null;
            AdminBinaryLinkView linkType = admin.binaryLinks().stream().filter(l -> l.id().equals(perspective.linkId())).findFirst().orElse(null);
            List<AdminPropertyDefinitionView> properties = linkType == null ? List.of() : linkType.properties();
            List<AdminPropertyGroupView> groups = linkType == null ? List.of() : linkType.groups();
            Creation creation = creation(roleLinks.stream().map(RoleBinaryLink::properties).toList(), properties, groups);
            Shown<CreatePropertyView, CreatePropertyGroupView> contents = createContents(properties, groups, creation);
            return new CreateBinaryLinkView(perspective.description(), perspective.accepts(), min, perspective.maxCardinality(),
                    contents.properties(), contents.groups());
        }

        @Nullable
        private String supertypeName(AdminItemDefinitionView type) {
            return admin.items().stream()
                    .filter(t -> t.id().equals(type.supertypeId()) && grants.mayReadItemType(t.id()))
                    .map(AdminItemDefinitionView::name).findFirst().orElse(null);
        }

        private List<Role> creatorRoles(UUID itemTypeId) {
            return heldRoles.held(userId, groupIds, itemTypeId, Kind.CREATOR);
        }

        // A binary type, as an item type is shown: its properties and its links to other binaries, each with its far end and
        // what that end calls it.
        ProjectionBinaryTypeView projectionBinaryType(AdminBinaryTypeView type) {
            Shown<ProjectionPropertyView, ProjectionPropertyGroupView> contents = projectionContents(type.properties(), type.groups(), null, null, false);
            Map<String, ProjectionLinkView> links = new TreeMap<>();
            type.links().forEach((name, ends) -> ends.stream().findFirst().ifPresent(end -> {
                AdminBinaryBinaryLinkView linkType = admin.binaryBinaryLinks().stream().filter(l -> l.id().equals(end.linkId())).findFirst().orElse(null);
                Shown<ProjectionPropertyView, ProjectionPropertyGroupView> linkContents = linkType == null ? new Shown<>(List.of(), List.of())
                        : projectionContents(linkType.properties(), linkType.groups(), null, null, false);
                links.put(name, new ProjectionLinkView(end.description(), end.targets().stream().map(TargetEntityView::name).toList(),
                        end.symmetric() ? name : binaryReverseName(end), linkContents.properties(), linkContents.groups()));
            }));
            String supertype = admin.binaryTypes().stream().filter(t -> t.id().equals(type.supertypeId())).map(AdminBinaryTypeView::name).findFirst()
                    .orElse(null);
            return new ProjectionBinaryTypeView(type.name(), type.description(), type.abstractType(), supertype, contents.properties(),
                    contents.groups(), links);
        }

        // What the other end of a link between binaries calls it: the other perspective on the same link type.
        private String binaryReverseName(AdminBinaryBinaryLinkPerspectiveView end) {
            return admin.binaryTypes().stream().flatMap(t -> t.links().entrySet().stream())
                    .filter(e -> e.getValue().stream().anyMatch(p -> p.linkId().equals(end.linkId()) && !p.id().equals(end.id())))
                    .map(Map.Entry::getKey).findFirst().orElse("");
        }

        // A binary link the user can read, with what they can read of its properties.
        @Nullable
        private ProjectionBinaryLinkView projectionBinaryLink(AdminBinaryLinkPerspectiveView perspective, Map<UUID, InUseRegister.InUse> used) {
            if (readableBinaryPerspectives != null && !readableBinaryPerspectives.contains(perspective.id())) return null;
            AdminBinaryLinkView linkType = admin.binaryLinks().stream().filter(l -> l.id().equals(perspective.linkId())).findFirst().orElse(null);
            Set<UUID> readableProperties = grants.isAdmin() ? null : readableBinaryLinkProperties;
            Shown<ProjectionPropertyView, ProjectionPropertyGroupView> contents = linkType == null ? new Shown<>(List.of(), List.of())
                    : projectionContents(linkType.properties(), linkType.groups(), readableProperties, used.get(linkType.id()), false);
            return new ProjectionBinaryLinkView(perspective.description(), perspective.accepts(),
                    perspective.minCardinality() == null ? 0 : perspective.minCardinality(), perspective.maxCardinality(), contents.properties(),
                    contents.groups());
        }

        // A link end the user can read, if they can read something at its far end.
        @Nullable
        private ProjectionLinkView projectionLink(String name, AdminItemLinkPerspectiveView end, Map<UUID, InUseRegister.InUse> used) {
            if (!grants.isAdmin() && !readablePerspectives.contains(end.id())) return null;
            List<String> targets = targets(end);
            if (targets.isEmpty()) return null;
            AdminLinkView linkType = linkTypes.get(end.linkId());
            Set<UUID> readable = grants.isAdmin() ? null : readableLinkProperties;
            Shown<ProjectionPropertyView, ProjectionPropertyGroupView> contents = linkType == null ? new Shown<>(List.of(), List.of())
                    : projectionContents(linkType.properties(), linkType.groups(), readable, used.get(linkType.id()), false);
            return new ProjectionLinkView(end.description(), targets, end.symmetric() ? name : reverseName(end), contents.properties(),
                    contents.groups());
        }

        // A link end the user may add when creating -- a required one, or one a creator role includes -- if they can read
        // something at its far end.
        @Nullable
        private CreateLinkView createLink(String name, AdminItemLinkPerspectiveView end, List<Role> creators) {
            List<RoleLink> roleLinks = creators.stream().flatMap(r -> r.links().stream())
                    .filter(c -> c.perspectiveId().equals(end.id())).toList();
            int min = end.minCardinality() == null ? 0 : end.minCardinality();
            if (!grants.isAdmin() && min == 0 && roleLinks.isEmpty()) return null;
            List<String> targets = targets(end);
            if (targets.isEmpty()) return null;
            AdminLinkView linkType = linkTypes.get(end.linkId());
            List<AdminPropertyDefinitionView> properties = linkType == null ? List.of() : linkType.properties();
            List<AdminPropertyGroupView> groups = linkType == null ? List.of() : linkType.groups();
            Creation creation = creation(roleLinks.stream().map(RoleLink::properties).toList(), properties, groups);
            Shown<CreatePropertyView, CreatePropertyGroupView> contents = createContents(properties, groups, creation);
            return new CreateLinkView(end.description(), targets, min, end.maxCardinality(),
                    contents.properties(), contents.groups());
        }

        /**
         * The item types at the far end the user can see: the type named, or for a trait, each type with it -- directly
         * or through a type above it.
         */
        private List<String> targets(AdminItemLinkPerspectiveView end) {
            Set<String> names = new LinkedHashSet<>();
            for (var target : end.targets()) {
                if ("trait".equals(target.kind())) {
                    admin.items().stream().filter(t -> hasTrait(t, target.name())).map(AdminItemDefinitionView::name).forEach(names::add);
                } else {
                    names.add(target.name());
                }
            }
            return names.stream().filter(n -> {
                AdminItemDefinitionView t = typesByName.get(n);
                return t != null && grants.mayReadItemType(t.id());
            }).toList();
        }

        private boolean hasTrait(AdminItemDefinitionView type, String traitName) {
            for (AdminItemDefinitionView t = type; t != null; t = supertypeOf(t)) {
                if (t.traits().stream().anyMatch(r -> r.name().equals(traitName))) return true;
            }
            return false;
        }

        @Nullable
        private AdminItemDefinitionView supertypeOf(AdminItemDefinitionView type) {
            if (type.supertypeId() == null) return null;
            return admin.items().stream().filter(t -> t.id().equals(type.supertypeId())).findFirst().orElse(null);
        }

        /** What the far end calls the link: its other perspective's name. */
        private String reverseName(AdminItemLinkPerspectiveView end) {
            return Stream.concat(admin.items().stream().map(AdminItemDefinitionView::links), admin.traits().stream().map(AdminTraitDefinitionView::links))
                    .filter(Objects::nonNull)
                    .flatMap(links -> links.entrySet().stream())
                    .filter(entry -> entry.getValue().stream().anyMatch(other -> other.linkId().equals(end.linkId()) && !other.id().equals(end.id())))
                    .map(Map.Entry::getKey)
                    .findFirst().orElse("");
        }

        /**
         * What may be set when creating, from what the creator roles include (or what a link in them includes): each
         * included property, plus every required one; the values allowed, unless some role allows any; and the roles'
         * prefill, unless they disagree on it. Null when nothing may be created.
         */
        private Creation creation(List<List<RoleProperty>> propertiesByRole, List<AdminPropertyDefinitionView> properties,
                                  List<AdminPropertyGroupView> groups) {
            Map<UUID, AdminPropertyDefinitionView> leaves = RolePropertyLeaves.allLeaves(properties, groups);
            Creation creation = new Creation(new HashSet<>(), new HashMap<>(), new HashSet<>(), new HashMap<>(), new HashSet<>());
            leaves.values().stream().filter(p -> p.usage().requiredOnCreate()).forEach(p -> creation.settable().add(p.id()));
            if (grants.isAdmin()) {
                creation.settable().addAll(leaves.keySet());
                creation.unrestricted().addAll(leaves.keySet());
            }
            for (List<RoleProperty> roleProperties : propertiesByRole) {
                Set<UUID> included = RolePropertyLeaves.leaves(roleProperties, properties, groups);
                creation.settable().addAll(included);
                addRole(creation, roleProperties, included, leaves);
            }
            // A deprecated property can't be set, whatever a role includes.
            leaves.values().stream().filter(p -> p.usage() == PropertyUsage.DEPRECATED).forEach(p -> creation.settable().remove(p.id()));
            leaves.keySet().stream().filter(creation.settable()::contains).filter(id -> !creation.allowed().containsKey(id))
                    .forEach(creation.unrestricted()::add);
            creation.disputed().forEach(creation.prefill()::remove);
            return creation;
        }

        /** One creator role's say on each property it may set: the values it allows (none: any), and its prefill. */
        private void addRole(Creation creation, List<RoleProperty> roleProperties, Set<UUID> included,
                             Map<UUID, AdminPropertyDefinitionView> leaves) {
            Map<UUID, RoleProperty> byProperty = new HashMap<>();
            roleProperties.stream().filter(c -> c.propertyId() != null).forEach(c -> byProperty.put(c.propertyId(), c));
            for (var leaf : leaves.entrySet()) {
                UUID id = leaf.getKey();
                if (!included.contains(id) && !leaf.getValue().usage().requiredOnCreate()) continue;
                RoleProperty roleProperty = byProperty.get(id);
                if (roleProperty == null || roleProperty.allowedValues().isEmpty()) creation.unrestricted().add(id);
                else creation.allowed().computeIfAbsent(id, k -> new HashSet<>()).addAll(roleProperty.allowedValues());
                if (roleProperty != null && roleProperty.prefillJson() != null) {
                    Object value = parse(roleProperty.prefillJson());
                    Object earlier = creation.prefill().putIfAbsent(id, value);
                    if (earlier != null && !earlier.equals(value)) creation.disputed().add(id);
                }
            }
        }

        private Object parse(String json) {
            try {
                return objectMapper.readValue(json, Object.class);
            } catch (JacksonException e) {
                throw new IllegalStateException("A role's prefill isn't JSON: " + json, e);
            }
        }

        /**
         * The properties and groups readable (null: all), each as it may appear: a deprecated one only
         * while some item or link still holds it; a group only when something in it is shown. {@code used}: what's in use for
         * their owner; null while not worked out yet (then as the latest has them). {@code countable}: whether this owner's
         * properties can be facets at all (an item type's can; a link's can't).
         */
        private Shown<ProjectionPropertyView, ProjectionPropertyGroupView> projectionContents(List<AdminPropertyDefinitionView> properties,
                                                                                              List<AdminPropertyGroupView> groups,
                                                                                              @Nullable Set<UUID> readable,
                                                                                              @Nullable InUseRegister.InUse used,
                                                                                              boolean countable) {
            List<ProjectionPropertyView> shown = properties.stream()
                    .filter(p -> readable == null || readable.contains(p.id()))
                    .filter(p -> p.usage() != PropertyUsage.DEPRECATED || used == null || used.deprecatedHeld().contains(p.id()))
                    .map(p -> new ProjectionPropertyView(p.name(), p.description(), p.type(), widest(p, used), p.usage() == PropertyUsage.DEPRECATED,
                            values(p), countable && p.usableAsFacet()))
                    .toList();
            List<ProjectionPropertyGroupView> shownGroups = new ArrayList<>();
            for (AdminPropertyGroupView group : groups) {
                var inside = projectionContents(group.properties(), group.groups(), readable, used, countable);
                if (!inside.properties().isEmpty() || !inside.groups().isEmpty()) {
                    shownGroups.add(new ProjectionPropertyGroupView(group.name(), group.description(), inside.properties(), inside.groups()));
                }
            }
            return new Shown<>(shown, shownGroups);
        }

        /** The properties and groups that may be set when creating, each with the values allowed and its prefill. */
        private Shown<CreatePropertyView, CreatePropertyGroupView> createContents(List<AdminPropertyDefinitionView> properties,
                                                                                  List<AdminPropertyGroupView> groups, Creation creation) {
            List<CreatePropertyView> shown = properties.stream()
                    .filter(p -> creation.settable().contains(p.id()))
                    .map(p -> new CreatePropertyView(p.name(), p.description(), p.type(), p.cardinality(), p.usage().requiredOnCreate(),
                            choices(p, creation), creation.prefill().get(p.id())))
                    .toList();
            List<CreatePropertyGroupView> shownGroups = new ArrayList<>();
            for (AdminPropertyGroupView group : groups) {
                var inside = createContents(group.properties(), group.groups(), creation);
                if (!inside.properties().isEmpty() || !inside.groups().isEmpty()) {
                    shownGroups.add(new CreatePropertyGroupView(group.name(), group.description(), inside.properties(), inside.groups()));
                }
            }
            return new Shown<>(shown, shownGroups);
        }

        @Nullable
        private List<AllowedControlledListValue> values(AdminPropertyDefinitionView p) {
            return p.controlledListId() == null ? null
                    : listValues.computeIfAbsent(p.controlledListId(), id -> controlledLists.getValues(id, p.type()));
        }

        // A controlled list's values a creator may choose: those their roles allow, or all of them.
        @Nullable
        private List<AllowedControlledListValue> choices(AdminPropertyDefinitionView p, Creation creation) {
            List<AllowedControlledListValue> values = values(p);
            if (values == null || creation.unrestricted().contains(p.id())) return values;
            Set<String> keys = new HashSet<>();
            creation.allowed().getOrDefault(p.id(), Set.of()).forEach(v -> keys.add(ControlledListValues.key(p.type(), v)));
            Predicate<AllowedControlledListValue> ok = v -> keys.contains(ControlledListValues.key(p.type(), v.value()));
            return values.stream().filter(ok).toList();
        }

        /**
         * The type's sortable fields over what's shown: the system ones, and those of a property shown that no item may
         * hold as a list.
         */
        private List<SortableFieldView> sortable(AdminItemDefinitionView type, Shown<ProjectionPropertyView, ProjectionPropertyGroupView> shown) {
            List<String> shownPaths = new ArrayList<>();
            collectPaths(shown.properties(), shown.groups(), "", shownPaths);
            return type.sortableFields().stream()
                    .filter(f -> f.system() || shownPaths.stream().anyMatch(path -> f.name().equals(path) || f.name().startsWith(path + ".")))
                    .toList();
        }

        private void collectPaths(List<ProjectionPropertyView> properties, List<ProjectionPropertyGroupView> groups, String prefix,
                                  List<String> paths) {
            properties.stream().filter(p -> p.cardinality() == PropertyCardinality.SINGLE).forEach(p -> paths.add(prefix + p.name()));
            groups.forEach(g -> collectPaths(g.properties(), g.groups(), prefix + g.name() + ".", paths));
        }
    }

    private static Set<UUID> union(Map<UUID, Set<UUID>> byCategory) {
        Set<UUID> all = new HashSet<>();
        byCategory.values().forEach(all::addAll);
        return all;
    }

    /**
     * What may be set when creating: the properties, the values allowed for those a role restricts (unless another
     * doesn't), prefills, and the properties roles prefill differently (left blank).
     */
    private record Creation(Set<UUID> settable, Map<UUID, Set<String>> allowed, Set<UUID> unrestricted, Map<UUID, Object> prefill,
                            Set<UUID> disputed) {
    }

    private record Shown<P, G>(List<P> properties, List<G> groups) {
    }

    /** The cardinality to read a property by: the latest's, or a set or list some revision in use still gives it. */
    private static PropertyCardinality widest(AdminPropertyDefinitionView p, @Nullable InUseRegister.InUse used) {
        if (p.cardinality() != PropertyCardinality.SINGLE || used == null) return p.cardinality();
        Set<PropertyCardinality> inUse = used.cardinalities().getOrDefault(p.id(), Set.of());
        if (inUse.contains(PropertyCardinality.LIST)) return PropertyCardinality.LIST;
        if (inUse.contains(PropertyCardinality.SET)) return PropertyCardinality.SET;
        return PropertyCardinality.SINGLE;
    }
}
