package org.ntrloc.graph.db.partition.authorization;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.db.coordinator.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.Role.Kind;
import org.ntrloc.graph.db.partition.authorization.repository.RoleStoreReader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// The roles someone holds, asked on every create and edit, come from memory (docs/ntrloc-roles-plan.md, C.3
// server gaps); each change to roles or who holds them shows in the very next answer.
class HeldRolesIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private RoleStoreReader roleReader;

    @Autowired
    private RoleService roleService;

    @Autowired
    private TestRoles roles;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private TransactionTemplate transactions;

    private final UUID user = UUID.randomUUID();
    private final UUID group = UUID.randomUUID();

    private List<Role> held() {
        return roleReader.getHeldRoles(user, Set.of(group), fixture.productTypeId(), Kind.CREATOR);
    }

    @Test
    void aRoleHeldDirectlyOrThroughAGroup_isHeld_untilItsTakenAway() {
        Role direct = roles.creator(fixture.productTypeId()).grantToUser(user);
        Role throughGroup = roles.creator(fixture.productTypeId()).grantToGroup(group);
        assertThat(held()).extracting(Role::id).containsExactlyInAnyOrder(direct.id(), throughGroup.id());

        roleService.unassign(direct.id(), "USER", user);
        roleService.deleteRole(throughGroup.id());

        assertThat(held()).isEmpty();
    }

    @Test
    void onlyRolesOfTheKindAndTypeAsked_areHeld() {
        roles.viewer(fixture.productTypeId()).categories(roles.category(fixture.productTypeId())).grantToUser(user);
        roles.creator(fixture.contributorTypeId()).grantToUser(user);

        assertThat(held()).isEmpty();
    }

    @Test
    void anAssignmentRolledBack_isNeverHeld() {
        Role role = roles.creator(fixture.productTypeId()).create();

        assertThatThrownBy(() -> transactions.executeWithoutResult(_ -> {
            roleService.assign(role.id(), "USER", user);
            assertThat(held()).extracting(Role::id).containsExactly(role.id()); // inside, the transaction sees its own write
            throw new IllegalStateException("roll back");
        })).hasMessage("roll back");

        assertThat(held()).isEmpty();
    }
}
