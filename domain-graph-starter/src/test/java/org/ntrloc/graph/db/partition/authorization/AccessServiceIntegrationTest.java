package org.ntrloc.graph.db.partition.authorization;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.db.coordinator.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryStore;
import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreReader;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// AccessService writes categories and the grants compiled from roles; each of its methods is one transaction,
// and the grants view is rebuilt once that transaction commits. (Role compilation itself:
// RoleCompilationIntegrationTest.)
class AccessServiceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private AccessService accessService;

    @Autowired
    private GrantStoreReader grants;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private UserStore userStore;

    @Autowired
    private TestRoles roles;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Test
    void deletingACategory_removesItsGrantsWithIt_andTheRoleKeepsItsOtherCategories() {
        UUID deleted = roles.category(fixture.productTypeId());
        UUID kept = roles.category(fixture.productTypeId());
        UUID user = userStore.createUser("User", "as-" + UUID.randomUUID() + "@example.com", false).id();
        roles.viewer(fixture.productTypeId()).categories(deleted, kept).grantToUser(user);

        accessService.deleteCategory(deleted);

        assertThat(categoryStore.getAllCategories()).noneMatch(c -> c.id().equals(deleted));
        assertThat(grants.getGrantedItemReadCategoryIds(user, Set.of())).contains(kept).doesNotContain(deleted);
    }
}
