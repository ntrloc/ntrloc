/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.configuration.access.grant.GrantStoreReader;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * AccessService writes categories and the grants compiled from roles; each of its methods is one transaction, and the
 * grants view is rebuilt once that transaction commits. (Role compilation itself: RoleCompilationIntegrationTest.)
 */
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
    void deletingACategoryNoRoleUses_removesIt() {
        UUID category = roles.category(fixture.productTypeId());

        accessService.deleteCategory(category);

        assertThat(categoryStore.getAllCategories()).noneMatch(c -> c.id().equals(category));
    }

    // A role's categories decide what its holders get, so one can't go from under it; the role keeps it, and its grants.
    @Test
    void deletingACategoryARoleUses_isRefused_andItsGrantsStay() {
        UUID category = roles.category(fixture.productTypeId());
        UUID user = userStore.createUser("User", "as-" + UUID.randomUUID() + "@example.com", false).id();
        Role viewer = roles.viewer(fixture.productTypeId()).categories(category).grantToUser(user);

        assertThatThrownBy(() -> accessService.deleteCategory(category))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is used by role '" + viewer.name() + "'");
        assertThat(grants.getGrantedItemReadCategoryIds(user, Set.of())).contains(category);
    }

    // Emptying a link list's far categories would let it link to any item, so its last one can't go either.
    @Test
    void deletingALinkListsFarCategory_isRefused() {
        UUID contributorCategory = roles.category(fixture.contributorTypeId());
        Role editor = roles.editor(fixture.productTypeId()).categories(roles.category(fixture.productTypeId()))
                .link(fixture.productPerspectiveId(), true, false, Set.of(contributorCategory)).create();

        assertThatThrownBy(() -> accessService.deleteCategory(contributorCategory))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is used by role '" + editor.name() + "'");
    }
}
