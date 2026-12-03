package org.ntrloc.graph.changeset;

import org.ntrloc.graph.db.partition.authorization.AccessFacts;
import org.ntrloc.graph.db.partition.authorization.AccessFacts.Fact;
import org.ntrloc.graph.db.partition.authorization.RoleWarnings;
import org.ntrloc.graph.db.partition.authorization.RoleWarnings.RoleSet;
import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.RoleStoreReader;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

// What applying a changeset would do, in access terms (docs/ntrloc-changesets-plan.md Phase 2): for each person, what
// they'd gain and lose -- their roles, and their groups, as live has them now against as the changeset has them --
// and the configuration warnings it would add or clear. Read-only: nothing here changes anything. Admins see
// everything either way, and are left out.
@Service
public class ChangesetImpactService {

    /** One person's gains and losses, in words. */
    public record PersonImpact(UUID userId, String name, List<String> gains, List<String> losses) {}

    /** Everyone whose access would change, and the warnings that would appear or go. */
    public record Impact(List<PersonImpact> people, List<String> warningsAdded, List<String> warningsCleared) {}

    private final RoleStoreReader liveRoles;
    private final ChangesetRoleService changesetRoles;
    private final ChangesetGroupStoreReader changesetGroups;
    private final UserStore users;
    private final UserGroupStore liveGroups;
    private final AccessFacts accessFacts;
    private final RoleWarnings roleWarnings;

    public ChangesetImpactService(RoleStoreReader liveRoles, ChangesetRoleService changesetRoles, ChangesetGroupStoreReader changesetGroups,
                                  UserStore users, UserGroupStore liveGroups, AccessFacts accessFacts, RoleWarnings roleWarnings) {
        this.liveRoles = liveRoles;
        this.changesetRoles = changesetRoles;
        this.changesetGroups = changesetGroups;
        this.users = users;
        this.liveGroups = liveGroups;
        this.accessFacts = accessFacts;
        this.roleWarnings = roleWarnings;
    }

    public Impact impact(UUID changesetId) {
        RoleSet before = new RoleSet(liveRoles.getAllRoles(), liveRoles.getAllAssignments());
        ChangesetRoles view = changesetRoles.roles(changesetId);
        RoleSet after = new RoleSet(view.roles(), view.assignments());
        ChangesetGroups groupsAfter = changesetGroups.view(changesetId);

        List<PersonImpact> people = new ArrayList<>();
        for (UserStore.UserRow user : users.listUsers()) {
            if (user.isAdmin()) continue;
            Set<Fact> had = accessFacts.of(AccessFacts.held(before, user.id(), liveGroups.getUserGroupIdsForUser(user.id())));
            Set<Fact> has = accessFacts.of(AccessFacts.held(after, user.id(), groupsAfter.effectiveGroupIds(user.id())));
            Set<Fact> gains = new LinkedHashSet<>(has);
            gains.removeAll(had);
            Set<Fact> losses = new LinkedHashSet<>(had);
            losses.removeAll(has);
            if (!gains.isEmpty() || !losses.isEmpty()) {
                people.add(new PersonImpact(user.id(), user.displayName(), accessFacts.describe(gains), accessFacts.describe(losses)));
            }
        }

        // Warnings for the item types whose roles the changeset touches, before and after.
        Set<UUID> touchedTypes = new HashSet<>();
        Set<UUID> touchedRoles = new HashSet<>(view.changed().keySet());
        touchedRoles.addAll(view.assignmentChanged());
        before.roles().stream().filter(r -> touchedRoles.contains(r.id())).forEach(r -> touchedTypes.add(r.itemTypeId()));
        after.roles().stream().filter(r -> touchedRoles.contains(r.id())).forEach(r -> touchedTypes.add(r.itemTypeId()));
        Set<String> warningsBefore = warnings(before, touchedTypes);
        Set<String> warningsAfter = warnings(after, touchedTypes);
        List<String> added = warningsAfter.stream().filter(w -> !warningsBefore.contains(w)).toList();
        List<String> cleared = warningsBefore.stream().filter(w -> !warningsAfter.contains(w)).toList();
        return new Impact(people, added, cleared);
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

    // "Pat", "All 3 members of Cover makers", "1 of 2 members of Cover makers (Pat)".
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
            default -> "the '" + u.linkList() + "' link property " + u.name();
        };
        return "No one sees " + what + (u.unheld() ? " (only roles no one is assigned include it)." : ".");
    }
}
