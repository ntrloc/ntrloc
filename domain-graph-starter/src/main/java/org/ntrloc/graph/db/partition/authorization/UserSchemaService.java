package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.Role.Kind;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleLink;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleProperty;
import org.ntrloc.graph.db.partition.authorization.repository.RoleStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.UserGrantsView;
import org.ntrloc.graph.db.partition.schema.AllowedValue;
import org.ntrloc.graph.db.partition.schema.ControlledListService;
import org.ntrloc.graph.db.partition.schema.ControlledListValues;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.view.SortableFieldView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminLinkView;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyGroupView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminTraitDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.user.UserCreateView;
import org.ntrloc.graph.db.partition.schema.definition.view.user.UserItemTypeView;
import org.ntrloc.graph.db.partition.schema.definition.view.user.UserLinkView;
import org.ntrloc.graph.db.partition.schema.definition.view.user.UserPropertyGroupView;
import org.ntrloc.graph.db.partition.schema.definition.view.user.UserPropertyView;
import org.ntrloc.graph.db.partition.schema.definition.view.user.UserSchemaView;
import org.ntrloc.graph.principal.NtrlocPrincipal;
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
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The schema as one user sees it (UserSchemaView): the admin schema cut down to what their roles reach,
 * by name, with what their creator roles let them set when creating.
 *
 * <p>What they can read is the union over every category their roles name -- what they could see on
 * some item of a type; what they can see on a particular item is that item's projection to say. What
 * they can set when creating is likewise the union over their creator roles for the type, though a
 * create must still fit within one of them (RoleChecks). Required properties and links can always be
 * set when creating. An admin sees and may set everything.
 */
@Service
public class UserSchemaService {

    private final SchemaService schemaService;
    private final AccessService accessService;
    private final RoleStoreReader roleReader;
    private final ControlledListService controlledLists;
    private final ObjectMapper objectMapper;

    public UserSchemaService(SchemaService schemaService, AccessService accessService, RoleStoreReader roleReader,
                             ControlledListService controlledLists, ObjectMapper objectMapper) {
        this.schemaService = schemaService;
        this.accessService = accessService;
        this.roleReader = roleReader;
        this.controlledLists = controlledLists;
        this.objectMapper = objectMapper;
    }

    /** The schema this user sees. */
    @PreAuthorize("#user != null")
    public UserSchemaView getSchema(NtrlocPrincipal user) {
        return getSchema(accessService.getUserGrants(user), user.id(), user.groupIds());
    }

    /**
     * The schema the user these grants are for sees, with the creator roles held by them or the groups
     * given (a draft's groups, in a draft).
     */
    @PreAuthorize("#grants != null")
    public UserSchemaView getSchema(UserGrantsView grants, UUID userId, Set<UUID> groupIds) {
        return getSchema(grants, userId, groupIds, roleReader::getHeldRoles);
    }

    /** As above, with the creator roles held as `heldRoles` has them (a changeset's, in a sandbox). */
    @PreAuthorize("#grants != null")
    public UserSchemaView getSchema(UserGrantsView grants, UUID userId, Set<UUID> groupIds, HeldRoles heldRoles) {
        AdminSchemaView admin = schemaService.getAdminSchema();
        Build build = new Build(admin, grants, userId, groupIds, heldRoles);
        List<UserItemTypeView> items = admin.items().stream()
                .filter(type -> grants.mayReadItemType(type.id()))
                .map(build::itemType)
                .toList();
        return new UserSchemaView(items, admin.schemaRevision());
    }

    // One user's build: what they can read, by id, worked out once; then each type in turn.
    private final class Build {

        private final AdminSchemaView admin;
        private final UserGrantsView grants;
        private final UUID userId;
        private final Set<UUID> groupIds;
        private final HeldRoles heldRoles;
        private final Set<UUID> readableProperties;
        private final Set<UUID> readableLinkProperties;
        private final Set<UUID> readablePerspectives;
        private final Map<UUID, AdminLinkView> linkTypes = new HashMap<>();
        private final Map<String, AdminItemDefinitionView> typesByName = new HashMap<>();
        private final Map<UUID, List<AllowedValue>> listValues = new HashMap<>();

        Build(AdminSchemaView admin, UserGrantsView grants, UUID userId, Set<UUID> groupIds, HeldRoles heldRoles) {
            this.heldRoles = heldRoles;
            this.admin = admin;
            this.grants = grants;
            this.userId = userId;
            this.groupIds = groupIds;
            this.readableProperties = union(grants.propertyReadGrantsByCategory());
            this.readableLinkProperties = union(grants.linkPropertyReadGrantsByCategory());
            this.readablePerspectives = union(grants.linkPerspectiveReadGrantsByCategory());
            admin.links().forEach(l -> linkTypes.put(l.id(), l));
            admin.items().forEach(t -> typesByName.put(t.name(), t));
        }

        UserItemTypeView itemType(AdminItemDefinitionView type) {
            boolean creatable = !type.abstractType() && grants.mayCreateItemType(type.id());
            List<Role> creators = creatable ? creatorRoles(type.id()) : List.of();
            Creation creation = creatable ? creation(creators.stream().map(Role::properties).toList(), type.properties(), type.groups()) : null;

            Map<String, UserLinkView> links = new LinkedHashMap<>();
            if (type.links() != null) {
                type.links().forEach((name, ends) -> ends.forEach(end -> {
                    if (!links.containsKey(name)) {
                        UserLinkView link = link(name, end, creatable, creators);
                        if (link != null) links.put(name, link);
                    }
                }));
            }

            Set<UUID> readable = readable(readableProperties, creation);
            Contents contents = contents(type.properties(), type.groups(), readable, creation);
            String supertype = admin.items().stream()
                    .filter(t -> t.id().equals(type.supertypeId()) && grants.mayReadItemType(t.id()))
                    .map(AdminItemDefinitionView::name).findFirst().orElse(null);
            return new UserItemTypeView(type.name(), type.description(), type.abstractType(), supertype, creatable,
                    contents.properties(), contents.groups(), links, sortable(type, readable));
        }

        private List<Role> creatorRoles(UUID itemTypeId) {
            return heldRoles.held(userId, groupIds, itemTypeId, Kind.CREATOR);
        }

        // A link end, if the user can see it and something at its far end: through a role that includes
        // it, or because they may add it when creating.
        @Nullable
        private UserLinkView link(String name, AdminItemLinkPerspectiveView end, boolean creatable, List<Role> creators) {
            List<RoleLink> roleLinks = creators.stream().flatMap(r -> r.links().stream())
                    .filter(c -> c.perspectiveId().equals(end.id())).toList();
            boolean required = end.minCardinality() != null && end.minCardinality() > 0;
            boolean addOnCreate = creatable && (grants.isAdmin() || required || !roleLinks.isEmpty());
            if (!grants.isAdmin() && !readablePerspectives.contains(end.id()) && !addOnCreate) return null;

            List<String> targets = targets(end);
            if (targets.isEmpty()) return null;

            AdminLinkView linkType = linkTypes.get(end.linkId());
            List<AdminPropertyDefinitionView> properties = linkType == null ? List.of() : linkType.properties();
            List<AdminPropertyGroupView> groups = linkType == null ? List.of() : linkType.groups();
            Creation creation = addOnCreate ? creation(roleLinks.stream().map(RoleLink::properties).toList(), properties, groups) : null;
            Contents contents = contents(properties, groups, readable(readableLinkProperties, creation), creation);
            return new UserLinkView(end.description(), targets, end.minCardinality() == null ? 0 : end.minCardinality(),
                    end.maxCardinality(), end.symmetric() ? name : reverseName(end), contents.properties(), contents.groups(), addOnCreate);
        }

        // The item types at the far end the user can see: the type named, or for a trait, each type
        // with it -- directly or through a type above it.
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

        // What the far end calls the link: its other perspective's name.
        private String reverseName(AdminItemLinkPerspectiveView end) {
            return Stream.concat(admin.items().stream().map(AdminItemDefinitionView::links), admin.traits().stream().map(AdminTraitDefinitionView::links))
                    .filter(Objects::nonNull)
                    .flatMap(links -> links.entrySet().stream())
                    .filter(entry -> entry.getValue().stream().anyMatch(other -> other.linkId().equals(end.linkId()) && !other.id().equals(end.id())))
                    .map(Map.Entry::getKey)
                    .findFirst().orElse("");
        }

        // What may be set when creating, from what the creator roles include (or what a link in
        // them includes): each included property, plus every required one; the values allowed, unless some role
        // allows any; and the roles' prefill, unless they disagree on it. Null when nothing may be created.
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

        // One creator role's say on each property it may set: the values it allows (none: any), and its prefill.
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

        // What's shown: what's readable, or settable when creating; null (everything) for an admin.
        @Nullable
        private Set<UUID> readable(Set<UUID> readableHere, @Nullable Creation creation) {
            if (grants.isAdmin()) return null;
            Set<UUID> result = new HashSet<>(readableHere);
            if (creation != null) result.addAll(creation.settable());
            return result;
        }

        // The properties and groups shown: those readable (null: all), each saying what may be set when
        // creating; a group only when something in it is shown.
        private Contents contents(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups,
                                  @Nullable Set<UUID> readable, @Nullable Creation creation) {
            List<UserPropertyView> shown = properties.stream()
                    .filter(p -> readable == null || readable.contains(p.id()))
                    .map(p -> property(p, creation))
                    .toList();
            List<UserPropertyGroupView> shownGroups = new ArrayList<>();
            for (AdminPropertyGroupView group : groups) {
                Contents inside = contents(group.properties(), group.groups(), readable, creation);
                if (!inside.properties().isEmpty() || !inside.groups().isEmpty()) {
                    shownGroups.add(new UserPropertyGroupView(group.name(), group.description(), inside.properties(), inside.groups()));
                }
            }
            return new Contents(shown, shownGroups);
        }

        private UserPropertyView property(AdminPropertyDefinitionView p, @Nullable Creation creation) {
            List<AllowedValue> values = p.controlledListId() == null ? null
                    : listValues.computeIfAbsent(p.controlledListId(), id -> controlledLists.getValues(id, p.type()));
            UserCreateView create = null;
            if (creation != null && creation.settable().contains(p.id())) {
                List<AllowedValue> choices = null;
                if (values != null && !creation.unrestricted().contains(p.id())) {
                    Set<String> keys = new HashSet<>();
                    creation.allowed().getOrDefault(p.id(), Set.of()).forEach(v -> keys.add(ControlledListValues.key(p.type(), v)));
                    Predicate<AllowedValue> ok = v -> keys.contains(ControlledListValues.key(p.type(), v.value()));
                    choices = values.stream().filter(ok).toList();
                }
                create = new UserCreateView(choices, creation.prefill().get(p.id()));
            }
            return new UserPropertyView(p.name(), p.description(), p.type(), p.cardinality(), p.usage().requiredOnCreate(),
                    p.usage() == PropertyUsage.DEPRECATED, values, create);
        }

        // The type's sortable fields over what's shown: the system ones, and those of a readable property
        // (a binary property's metadata fields go with it).
        private List<SortableFieldView> sortable(AdminItemDefinitionView type, @Nullable Set<UUID> readable) {
            if (readable == null) return type.sortableFields();
            List<String> readablePaths = new ArrayList<>();
            collectPaths(type.properties(), type.groups(), "", readable, readablePaths);
            return type.sortableFields().stream()
                    .filter(f -> f.system() || readablePaths.stream().anyMatch(path -> f.name().equals(path) || f.name().startsWith(path + ".")))
                    .toList();
        }

        private void collectPaths(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups, String prefix,
                                  Set<UUID> readable, List<String> paths) {
            properties.stream().filter(p -> readable.contains(p.id())).forEach(p -> paths.add(prefix + p.name()));
            groups.forEach(g -> collectPaths(g.properties(), g.groups(), prefix + g.name() + ".", readable, paths));
        }
    }

    private static Set<UUID> union(Map<UUID, Set<UUID>> byCategory) {
        Set<UUID> all = new HashSet<>();
        byCategory.values().forEach(all::addAll);
        return all;
    }

    // What may be set when creating: the properties, the values allowed for those a role restricts
    // (unless another doesn't), prefills, and the properties roles prefill differently (left blank).
    private record Creation(Set<UUID> settable, Map<UUID, Set<String>> allowed, Set<UUID> unrestricted, Map<UUID, Object> prefill,
                            Set<UUID> disputed) {
    }

    private record Contents(List<UserPropertyView> properties, List<UserPropertyGroupView> groups) {
    }
}
