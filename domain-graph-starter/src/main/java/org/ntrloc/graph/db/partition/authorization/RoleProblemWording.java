package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.RoleValidator.Problem;
import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleBinaryLink;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleLink;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleProperty;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyGroupView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminStateMachineView;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A role's problem in the words an admin knows, for refusing a schema change: the role, then the part of it the
 * problem is in, named from the schema as it was before the change (where the thing removed still has a name).
 */
final class RoleProblemWording {

    private static final Pattern PATH = Pattern.compile("(properties|links|binaryLinks)\\[(\\d+)](?:\\.(properties|addProperties)\\[(\\d+)])?(?:\\.(\\w+))?");
    private static final Pattern ID = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private final Map<UUID, String> typeNames = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();

    RoleProblemWording(AdminSchemaView before) {
        for (AdminItemDefinitionView type : before.items()) {
            typeNames.put(type.id(), type.name());
            name(type.properties(), type.groups());
            if (type.links() != null) type.links().forEach((name, ends) -> ends.forEach(end -> names.put(end.id(), name)));
            type.binaryLinks().forEach((name, end) -> names.put(end.id(), name));
            if (type.stateMachines() != null) type.stateMachines().forEach(this::name);
        }
        before.traits().forEach(trait -> {
            name(trait.properties(), trait.groups());
            if (trait.links() != null) trait.links().forEach((name, ends) -> ends.forEach(end -> names.put(end.id(), name)));
            trait.binaryLinks().forEach((name, end) -> names.put(end.id(), name));
        });
        before.links().forEach(link -> name(link.properties(), link.groups()));
        before.binaryLinks().forEach(link -> name(link.properties(), link.groups()));
    }

    /** "'Trade Cover Author' (Cover creator), property 'note': no such property here". */
    String describe(Role role, Problem problem) {
        String type = typeNames.getOrDefault(role.itemTypeId(), "?");
        String where = where(role, problem.path());
        return "'" + role.name() + "' (" + type + " " + role.kind().name().toLowerCase() + ")" + (where.isEmpty() ? "" : ", " + where)
                + ": " + withNames(problem.message());
    }

    private String where(Role role, String path) {
        Matcher m = PATH.matcher(path);
        if (!m.matches()) return path;
        int index = Integer.parseInt(m.group(2));
        if (m.group(1).equals("properties")) {
            return index < role.properties().size() ? property(role.properties().get(index)) : path;
        }
        if (m.group(1).equals("binaryLinks")) {
            if (index >= role.binaryLinks().size()) return path;
            RoleBinaryLink link = role.binaryLinks().get(index);
            return linkPart("binary link '" + names.getOrDefault(link.perspectiveId(), "?") + "'", m,
                    m.group(3) != null && m.group(3).equals("addProperties") ? link.addProperties() : link.properties());
        }
        if (index >= role.links().size()) return path;
        RoleLink link = role.links().get(index);
        String list = "link list '" + names.getOrDefault(link.perspectiveId(), "?") + "'";
        if (m.group(3) == null) return "farCategories".equals(m.group(5)) ? list + ", its far categories" : list;
        return linkPart(list, m, m.group(3).equals("addProperties") ? link.addProperties() : link.properties());
    }

    // The link list or binary link named, or one of its properties.
    private String linkPart(String list, Matcher m, List<RoleProperty> properties) {
        if (m.group(3) == null) return list;
        int at = Integer.parseInt(m.group(4));
        return at < properties.size() ? list + ", link " + property(properties.get(at)) : list;
    }

    private String property(RoleProperty property) {
        return property.propertyId() != null
                ? "property '" + names.getOrDefault(property.propertyId(), "?") + "'"
                : "property group '" + names.getOrDefault(property.propertyGroupId(), "?") + "'";
    }

    // An id in a message ("no such transition on this item type: <id>") becomes the name it had.
    private String withNames(String message) {
        return ID.matcher(message).replaceAll(r -> {
            String name = names.get(UUID.fromString(r.group()));
            return Matcher.quoteReplacement(name == null ? r.group() : "'" + name + "'");
        });
    }

    private void name(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
        properties.forEach(p -> names.put(p.id(), p.name()));
        for (AdminPropertyGroupView group : groups) {
            names.put(group.id(), group.name());
            name(group.properties(), group.groups());
        }
    }

    private void name(AdminStateMachineView machine) {
        names.put(machine.id(), machine.name());
        machine.states().forEach(state -> state.transitions().forEach(t -> names.put(t.id(), t.name())));
    }
}
