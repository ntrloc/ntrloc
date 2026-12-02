package org.ntrloc.graph.db.partition.authorization.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Reading the Role Store: roles and who holds them. Anything may read it. See RoleStore. */
public interface RoleStoreReader {

    Optional<Role> findRole(UUID id);

    List<Role> getRolesForItemType(UUID itemTypeId);

    List<Role> getAllRoles();

    List<Role.Assignment> getAssignments(UUID roleId);

    List<Role.Assignment> getAllAssignments();
}
