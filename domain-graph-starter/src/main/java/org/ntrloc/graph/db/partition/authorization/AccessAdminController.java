package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreReader;
import org.ntrloc.graph.db.partition.schema.repository.SchemaStore;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/admin")
public class AccessAdminController {

    private static final String GROUP_PRINCIPAL_TYPE = "USER_GROUP";
    private static final String USER_PRINCIPAL_TYPE = "USER";
    private static final String GROUP_NOT_FOUND = "UserGroup not found";

    // --- Request/response records ---

    public record UserGroupPermissionView(String itemTypeName, UUID itemTypeId, List<String> operations) {}

    public record PermissionRequest(UUID itemTypeId, String operation) {}

    public record OperationWithVia(String operation, List<String> via) {}

    public record UserPermissionView(String itemTypeName, UUID itemTypeId, List<OperationWithVia> operations) {}

    public record UserGroupMembershipView(UUID id, String name) {}

    public record ItemTypeView(UUID id, String name) {}

    public record PrincipalRef(UUID id, String name) {}

    public record ItemTypeGrantPrincipalsView(List<PrincipalRef> groups, List<PrincipalRef> users) {}

    public record CategoryPropertyGrantView(UUID propertyId, boolean canRead, boolean canWrite) {}

    public record CategoryPropertyGrantRequest(boolean canRead, boolean canWrite) {}

    public record LinkPerspectiveGrantView(UUID perspectiveId, boolean canCreate, boolean canRead, boolean canDelete) {}

    public record LinkPerspectiveGrantRequest(boolean canCreate, boolean canRead, boolean canDelete) {}

    public record CategoryItemGrantView(boolean canRead, boolean canDelete) {}

    public record CategoryItemGrantRequest(boolean canRead, boolean canDelete) {}

    // --- Dependencies ---

    private final GrantStoreReader accessReader;
    private final AccessService accessService;
    private final UserStore userStore;
    private final UserGroupStore userGroupStore;
    private final SchemaStore schemaStore;
    private final ExternalPrincipalResolver principalResolver;

    public AccessAdminController(GrantStoreReader accessReader, AccessService accessService, UserStore userStore, UserGroupStore userGroupStore,
                                 SchemaStore schemaStore, ExternalPrincipalResolver principalResolver) {
        this.accessReader = accessReader;
        this.accessService = accessService;
        this.userStore = userStore;
        this.userGroupStore = userGroupStore;
        this.schemaStore = schemaStore;
        this.principalResolver = principalResolver;
    }

    // --- Type-level item-type:read/create grants -- one endpoint trio per principal kind, thin
    // wrappers over shared helpers, same pattern as the category-scoped grants below. ---

    @GetMapping("/user-groups/{groupId}/permissions")
    List<UserGroupPermissionView> getUserGroupPermissions(@PathVariable("groupId") UUID groupId,
                                                  Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        return getOwnPermissions(GROUP_PRINCIPAL_TYPE, groupId);
    }

    @PostMapping("/user-groups/{groupId}/permissions")
    ResponseEntity<Void> grantUserGroupPermission(@PathVariable("groupId") UUID groupId,
                                               @RequestBody PermissionRequest body,
                                               Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        requireValidPermissionRequest(body);
        accessService.grantItemType(body.itemTypeId(), GROUP_PRINCIPAL_TYPE, groupId, body.operation());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/user-groups/{groupId}/permissions")
    ResponseEntity<Void> revokeUserGroupPermission(@PathVariable("groupId") UUID groupId,
                                                @RequestBody PermissionRequest body,
                                                Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        revokePermission(GROUP_PRINCIPAL_TYPE, groupId, body);
        return ResponseEntity.noContent().build();
    }

    // GET .../permissions is already taken by the aggregated, via-group effective view below
    // (getUserEffectivePermissions, used by the old Access screen) -- "own" distinguishes this
    // user's own direct grants only, the shape the Item Type perspective's detail pane needs.
    @GetMapping("/users/{userId}/permissions/own")
    List<UserGroupPermissionView> getUserOwnPermissions(@PathVariable("userId") UUID userId,
                                                    Authentication authentication) {
        requireAdmin(authentication);
        return getOwnPermissions(USER_PRINCIPAL_TYPE, userId);
    }

    @PostMapping("/users/{userId}/permissions")
    ResponseEntity<Void> grantUserPermission(@PathVariable("userId") UUID userId,
                                             @RequestBody PermissionRequest body,
                                             Authentication authentication) {
        requireAdmin(authentication);
        requireValidPermissionRequest(body);
        accessService.grantItemType(body.itemTypeId(), USER_PRINCIPAL_TYPE, userId, body.operation());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/users/{userId}/permissions")
    ResponseEntity<Void> revokeUserPermission(@PathVariable("userId") UUID userId,
                                              @RequestBody PermissionRequest body,
                                              Authentication authentication) {
        requireAdmin(authentication);
        revokePermission(USER_PRINCIPAL_TYPE, userId, body);
        return ResponseEntity.noContent().build();
    }

    private List<UserGroupPermissionView> getOwnPermissions(String principalType, UUID principalId) {
        var grants = accessReader.getItemTypeGrantsForPrincipal(principalType, principalId);
        Map<UUID, UserGroupPermissionView> byItemType = new LinkedHashMap<>();
        for (var g : grants) {
            byItemType.compute(g.itemTypeId(), (_, existing) -> {
                if (existing == null) {
                    var ops = new ArrayList<String>();
                    ops.add(g.permission());
                    return new UserGroupPermissionView(g.itemTypeName(), g.itemTypeId(), ops);
                } else {
                    existing.operations().add(g.permission());
                    return existing;
                }
            });
        }
        return new ArrayList<>(byItemType.values());
    }

    private void revokePermission(String principalType, UUID principalId, PermissionRequest body) {
        requireValidPermissionRequest(body);
        if (!accessService.revokeItemType(body.itemTypeId(), principalType, principalId, body.operation())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Grant not found");
        }
    }

    // --- Which groups and users have any type-level grant (read or create) on one item type --
    // the Item Type perspective's own detail pane needs this to build its UserGroup grants / User
    // grants lists, mirroring CategoryAdminController.getCategoryGrantPrincipals exactly, just over
    // authorization_item_type_grant instead of category_grant. ---

    @GetMapping("/schema/item-types/{itemTypeId}/grants")
    ItemTypeGrantPrincipalsView getItemTypeGrantPrincipals(@PathVariable("itemTypeId") UUID itemTypeId,
                                                            Authentication authentication) {
        requireAdmin(authentication);
        var groupNames = userGroupStore.listUserGroups().stream()
                .collect(Collectors.toMap(g -> g.id(), g -> g.name()));
        var userNames = userStore.listUsers().stream()
                .collect(Collectors.toMap(UserStore.UserRow::id, UserStore.UserRow::displayName));

        Set<UUID> groupIds = new LinkedHashSet<>();
        Set<UUID> userIds = new LinkedHashSet<>();
        for (var grant : accessReader.getAllItemTypeGrants()) {
            if (!grant.itemTypeId().equals(itemTypeId)) continue;
            if (GROUP_PRINCIPAL_TYPE.equals(grant.principalType()) && groupNames.containsKey(grant.principalId())) {
                groupIds.add(grant.principalId());
            } else if (USER_PRINCIPAL_TYPE.equals(grant.principalType()) && userNames.containsKey(grant.principalId())) {
                userIds.add(grant.principalId());
            }
        }
        var groups = groupIds.stream().map(id -> new PrincipalRef(id, groupNames.get(id))).toList();
        var users = userIds.stream().map(id -> new PrincipalRef(id, userNames.get(id))).toList();
        return new ItemTypeGrantPrincipalsView(groups, users);
    }

    /* Which categories a group has its own grant row for, regardless of what's actually granted
       under it, same "has a row" semantics as CategoryAdminController.getCategoryGrantPrincipals().
       Used by the UserGroup perspective's own Permissions tab to build its default "Granted categories"
       list without walking every category in the schema one at a time. */
    @GetMapping("/user-groups/{groupId}/categories")
    List<UUID> getUserGroupGrantedCategoryIds(@PathVariable("groupId") UUID groupId,
                                         Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        return accessReader.getAllCategoryGrants().stream()
                .filter(g -> GROUP_PRINCIPAL_TYPE.equals(g.principalType()) && g.principalId().equals(groupId))
                .map(g -> g.categoryId())
                .distinct()
                .toList();
    }

    // Mirrors getUserGroupGrantedCategoryIds above -- the User perspective's own Permissions tab needs
    // the same reverse index for a user principal.
    @GetMapping("/users/{userId}/categories")
    List<UUID> getUserGrantedCategoryIds(@PathVariable("userId") UUID userId,
                                        Authentication authentication) {
        requireAdmin(authentication);
        return accessReader.getAllCategoryGrants().stream()
                .filter(g -> USER_PRINCIPAL_TYPE.equals(g.principalType()) && g.principalId().equals(userId))
                .map(g -> g.categoryId())
                .distinct()
                .toList();
    }

    // =========================================================================================
    // Category-scoped grants -- one REST endpoint pair per (grant category) x (principal kind).
    // Each pair is a thin wrapper: validate the principal (a group must exist; a user id is
    // trusted as-is, matching every other user-scoped endpoint in this class), then delegate to a
    // shared private helper keyed by principalType so the six grant categories' actual query/
    // update logic is written exactly once regardless of which kind of principal it's for.
    // =========================================================================================

    // --- Category-scoped property grants (Read/Write per property) ---

    @GetMapping("/user-groups/{groupId}/categories/{categoryId}/properties")
    List<CategoryPropertyGrantView> getGroupCategoryPropertyGrants(@PathVariable("groupId") UUID groupId,
                                                                @PathVariable("categoryId") UUID categoryId,
                                                                Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        return getCategoryPropertyGrants(GROUP_PRINCIPAL_TYPE, groupId, categoryId);
    }

    @PutMapping("/user-groups/{groupId}/categories/{categoryId}/properties/{propertyId}")
    ResponseEntity<Void> setGroupCategoryPropertyGrant(@PathVariable("groupId") UUID groupId,
                                                      @PathVariable("categoryId") UUID categoryId,
                                                      @PathVariable("propertyId") UUID propertyId,
                                                      @RequestBody CategoryPropertyGrantRequest body,
                                                      Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        setCategoryPropertyGrant(GROUP_PRINCIPAL_TYPE, groupId, categoryId, propertyId, body);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/users/{userId}/categories/{categoryId}/properties")
    List<CategoryPropertyGrantView> getUserCategoryPropertyGrants(@PathVariable("userId") UUID userId,
                                                               @PathVariable("categoryId") UUID categoryId,
                                                               Authentication authentication) {
        requireAdmin(authentication);
        return getCategoryPropertyGrants(USER_PRINCIPAL_TYPE, userId, categoryId);
    }

    @PutMapping("/users/{userId}/categories/{categoryId}/properties/{propertyId}")
    ResponseEntity<Void> setUserCategoryPropertyGrant(@PathVariable("userId") UUID userId,
                                                     @PathVariable("categoryId") UUID categoryId,
                                                     @PathVariable("propertyId") UUID propertyId,
                                                     @RequestBody CategoryPropertyGrantRequest body,
                                                     Authentication authentication) {
        requireAdmin(authentication);
        setCategoryPropertyGrant(USER_PRINCIPAL_TYPE, userId, categoryId, propertyId, body);
        return ResponseEntity.noContent().build();
    }

    private List<CategoryPropertyGrantView> getCategoryPropertyGrants(String principalType, UUID principalId, UUID categoryId) {
        return accessReader.getPropertyGrantsForCategory(categoryId, principalType, principalId).stream()
                .map(r -> new CategoryPropertyGrantView(r.propertyId(), r.canRead(), r.canWrite()))
                .toList();
    }

    private void setCategoryPropertyGrant(String principalType, UUID principalId, UUID categoryId, UUID propertyId, CategoryPropertyGrantRequest body) {
        accessService.setPropertyAccess(categoryId, principalType, principalId, propertyId, body.canRead(), body.canWrite());
    }

    // --- Category-scoped item-level grants (Read/Delete of the item carrying the category --
    // item_can_read / item_can_delete live directly on category_grant, one pair per (category, principal)) ---

    @GetMapping("/user-groups/{groupId}/categories/{categoryId}/item-permissions")
    CategoryItemGrantView getUserGroupCategoryItemGrant(@PathVariable("groupId") UUID groupId,
                                                @PathVariable("categoryId") UUID categoryId,
                                                Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        return getCategoryItemGrant(GROUP_PRINCIPAL_TYPE, groupId, categoryId);
    }

    @PutMapping("/user-groups/{groupId}/categories/{categoryId}/item-permissions")
    ResponseEntity<Void> setUserGroupCategoryItemGrant(@PathVariable("groupId") UUID groupId,
                                                 @PathVariable("categoryId") UUID categoryId,
                                                 @RequestBody CategoryItemGrantRequest body,
                                                 Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        setCategoryItemGrant(GROUP_PRINCIPAL_TYPE, groupId, categoryId, body);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/users/{userId}/categories/{categoryId}/item-permissions")
    CategoryItemGrantView getUserCategoryItemGrant(@PathVariable("userId") UUID userId,
                                               @PathVariable("categoryId") UUID categoryId,
                                               Authentication authentication) {
        requireAdmin(authentication);
        return getCategoryItemGrant(USER_PRINCIPAL_TYPE, userId, categoryId);
    }

    @PutMapping("/users/{userId}/categories/{categoryId}/item-permissions")
    ResponseEntity<Void> setUserCategoryItemGrant(@PathVariable("userId") UUID userId,
                                                @PathVariable("categoryId") UUID categoryId,
                                                @RequestBody CategoryItemGrantRequest body,
                                                Authentication authentication) {
        requireAdmin(authentication);
        setCategoryItemGrant(USER_PRINCIPAL_TYPE, userId, categoryId, body);
        return ResponseEntity.noContent().build();
    }

    private CategoryItemGrantView getCategoryItemGrant(String principalType, UUID principalId, UUID categoryId) {
        var row = accessReader.getItemPermissionsForCategory(categoryId, principalType, principalId);
        return new CategoryItemGrantView(row.canRead(), row.canDelete());
    }

    private void setCategoryItemGrant(String principalType, UUID principalId, UUID categoryId, CategoryItemGrantRequest body) {
        accessService.setItemPermissions(categoryId, principalType, principalId, body.canRead(), body.canDelete());
    }

    // --- Category-scoped link-property grants -- same shape as item properties above, just against
    // a link type's own properties (category_grant_link_property) ---

    @GetMapping("/user-groups/{groupId}/categories/{categoryId}/link-properties")
    List<CategoryPropertyGrantView> getGroupCategoryLinkPropertyGrants(@PathVariable("groupId") UUID groupId,
                                                                    @PathVariable("categoryId") UUID categoryId,
                                                                    Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        return getCategoryLinkPropertyGrants(GROUP_PRINCIPAL_TYPE, groupId, categoryId);
    }

    @PutMapping("/user-groups/{groupId}/categories/{categoryId}/link-properties/{propertyId}")
    ResponseEntity<Void> setGroupCategoryLinkPropertyGrant(@PathVariable("groupId") UUID groupId,
                                                          @PathVariable("categoryId") UUID categoryId,
                                                          @PathVariable("propertyId") UUID propertyId,
                                                          @RequestBody CategoryPropertyGrantRequest body,
                                                          Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        setCategoryLinkPropertyGrant(GROUP_PRINCIPAL_TYPE, groupId, categoryId, propertyId, body);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/users/{userId}/categories/{categoryId}/link-properties")
    List<CategoryPropertyGrantView> getUserCategoryLinkPropertyGrants(@PathVariable("userId") UUID userId,
                                                                   @PathVariable("categoryId") UUID categoryId,
                                                                   Authentication authentication) {
        requireAdmin(authentication);
        return getCategoryLinkPropertyGrants(USER_PRINCIPAL_TYPE, userId, categoryId);
    }

    @PutMapping("/users/{userId}/categories/{categoryId}/link-properties/{propertyId}")
    ResponseEntity<Void> setUserCategoryLinkPropertyGrant(@PathVariable("userId") UUID userId,
                                                         @PathVariable("categoryId") UUID categoryId,
                                                         @PathVariable("propertyId") UUID propertyId,
                                                         @RequestBody CategoryPropertyGrantRequest body,
                                                         Authentication authentication) {
        requireAdmin(authentication);
        setCategoryLinkPropertyGrant(USER_PRINCIPAL_TYPE, userId, categoryId, propertyId, body);
        return ResponseEntity.noContent().build();
    }

    private List<CategoryPropertyGrantView> getCategoryLinkPropertyGrants(String principalType, UUID principalId, UUID categoryId) {
        return accessReader.getLinkPropertyGrantsForCategory(categoryId, principalType, principalId).stream()
                .map(r -> new CategoryPropertyGrantView(r.propertyId(), r.canRead(), r.canWrite()))
                .toList();
    }

    private void setCategoryLinkPropertyGrant(String principalType, UUID principalId, UUID categoryId, UUID propertyId, CategoryPropertyGrantRequest body) {
        accessService.setLinkPropertyAccess(categoryId, principalType, principalId, propertyId, body.canRead(), body.canWrite());
    }

    // --- Category-scoped link-perspective grants (Create/Read/Delete per perspective) ---

    @GetMapping("/user-groups/{groupId}/categories/{categoryId}/link-perspectives")
    List<LinkPerspectiveGrantView> getUserGroupCategoryLinkPerspectiveGrants(@PathVariable("groupId") UUID groupId,
                                                                        @PathVariable("categoryId") UUID categoryId,
                                                                        Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        return getCategoryLinkPerspectiveGrants(GROUP_PRINCIPAL_TYPE, groupId, categoryId);
    }

    @PutMapping("/user-groups/{groupId}/categories/{categoryId}/link-perspectives/{perspectiveId}")
    ResponseEntity<Void> setUserGroupCategoryLinkPerspectiveGrant(@PathVariable("groupId") UUID groupId,
                                                             @PathVariable("categoryId") UUID categoryId,
                                                             @PathVariable("perspectiveId") UUID perspectiveId,
                                                             @RequestBody LinkPerspectiveGrantRequest body,
                                                             Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        setCategoryLinkPerspectiveGrant(GROUP_PRINCIPAL_TYPE, groupId, categoryId, perspectiveId, body);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/users/{userId}/categories/{categoryId}/link-perspectives")
    List<LinkPerspectiveGrantView> getUserCategoryLinkPerspectiveGrants(@PathVariable("userId") UUID userId,
                                                                       @PathVariable("categoryId") UUID categoryId,
                                                                       Authentication authentication) {
        requireAdmin(authentication);
        return getCategoryLinkPerspectiveGrants(USER_PRINCIPAL_TYPE, userId, categoryId);
    }

    @PutMapping("/users/{userId}/categories/{categoryId}/link-perspectives/{perspectiveId}")
    ResponseEntity<Void> setUserCategoryLinkPerspectiveGrant(@PathVariable("userId") UUID userId,
                                                            @PathVariable("categoryId") UUID categoryId,
                                                            @PathVariable("perspectiveId") UUID perspectiveId,
                                                            @RequestBody LinkPerspectiveGrantRequest body,
                                                            Authentication authentication) {
        requireAdmin(authentication);
        setCategoryLinkPerspectiveGrant(USER_PRINCIPAL_TYPE, userId, categoryId, perspectiveId, body);
        return ResponseEntity.noContent().build();
    }

    private List<LinkPerspectiveGrantView> getCategoryLinkPerspectiveGrants(String principalType, UUID principalId, UUID categoryId) {
        return accessReader.getLinkPerspectiveGrantsForCategory(categoryId, principalType, principalId).stream()
                .map(r -> new LinkPerspectiveGrantView(r.perspectiveId(), r.canCreate(), r.canRead(), r.canDelete()))
                .toList();
    }

    private void setCategoryLinkPerspectiveGrant(String principalType, UUID principalId, UUID categoryId, UUID perspectiveId, LinkPerspectiveGrantRequest body) {
        accessService.setLinkPerspectiveAccess(categoryId, principalType, principalId, perspectiveId, body.canCreate(), body.canRead(), body.canDelete());
    }

    // --- Category-scoped transition-execute grants (existence-only, see
    // GrantStore.grantTransitionExecute's own comment) ---

    @GetMapping("/user-groups/{groupId}/categories/{categoryId}/transitions")
    Set<UUID> getUserGroupCategoryTransitionGrants(@PathVariable("groupId") UUID groupId,
                                              @PathVariable("categoryId") UUID categoryId,
                                              Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        return accessReader.getTransitionGrantsForCategory(categoryId, GROUP_PRINCIPAL_TYPE, groupId);
    }

    @PostMapping("/user-groups/{groupId}/categories/{categoryId}/transitions/{transitionId}")
    ResponseEntity<Void> grantUserGroupCategoryTransition(@PathVariable("groupId") UUID groupId,
                                                     @PathVariable("categoryId") UUID categoryId,
                                                     @PathVariable("transitionId") UUID transitionId,
                                                     Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        grantCategoryTransition(GROUP_PRINCIPAL_TYPE, groupId, categoryId, transitionId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/user-groups/{groupId}/categories/{categoryId}/transitions/{transitionId}")
    ResponseEntity<Void> revokeUserGroupCategoryTransition(@PathVariable("groupId") UUID groupId,
                                                      @PathVariable("categoryId") UUID categoryId,
                                                      @PathVariable("transitionId") UUID transitionId,
                                                      Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        revokeCategoryTransition(GROUP_PRINCIPAL_TYPE, groupId, categoryId, transitionId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/users/{userId}/categories/{categoryId}/transitions")
    Set<UUID> getUserCategoryTransitionGrants(@PathVariable("userId") UUID userId,
                                             @PathVariable("categoryId") UUID categoryId,
                                             Authentication authentication) {
        requireAdmin(authentication);
        return accessReader.getTransitionGrantsForCategory(categoryId, USER_PRINCIPAL_TYPE, userId);
    }

    @PostMapping("/users/{userId}/categories/{categoryId}/transitions/{transitionId}")
    ResponseEntity<Void> grantUserCategoryTransition(@PathVariable("userId") UUID userId,
                                                    @PathVariable("categoryId") UUID categoryId,
                                                    @PathVariable("transitionId") UUID transitionId,
                                                    Authentication authentication) {
        requireAdmin(authentication);
        grantCategoryTransition(USER_PRINCIPAL_TYPE, userId, categoryId, transitionId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/users/{userId}/categories/{categoryId}/transitions/{transitionId}")
    ResponseEntity<Void> revokeUserCategoryTransition(@PathVariable("userId") UUID userId,
                                                     @PathVariable("categoryId") UUID categoryId,
                                                     @PathVariable("transitionId") UUID transitionId,
                                                     Authentication authentication) {
        requireAdmin(authentication);
        revokeCategoryTransition(USER_PRINCIPAL_TYPE, userId, categoryId, transitionId);
        return ResponseEntity.noContent().build();
    }

    private void grantCategoryTransition(String principalType, UUID principalId, UUID categoryId, UUID transitionId) {
        accessService.grantTransition(categoryId, principalType, principalId, transitionId);
    }

    private void revokeCategoryTransition(String principalType, UUID principalId, UUID categoryId, UUID transitionId) {
        accessService.revokeTransition(categoryId, principalType, principalId, transitionId);
    }

    // --- Category-scoped state-machine:start grants (existence-only, mirrors transitions above) ---

    @GetMapping("/user-groups/{groupId}/categories/{categoryId}/state-machines/start")
    Set<UUID> getUserGroupCategoryStateMachineStartGrants(@PathVariable("groupId") UUID groupId,
                                                     @PathVariable("categoryId") UUID categoryId,
                                                     Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        return accessReader.getStateMachineStartGrantsForCategory(categoryId, GROUP_PRINCIPAL_TYPE, groupId);
    }

    @PostMapping("/user-groups/{groupId}/categories/{categoryId}/state-machines/{stateMachineId}/start")
    ResponseEntity<Void> grantUserGroupCategoryStateMachineStart(@PathVariable("groupId") UUID groupId,
                                                            @PathVariable("categoryId") UUID categoryId,
                                                            @PathVariable("stateMachineId") UUID stateMachineId,
                                                            Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        grantCategoryStateMachineStart(GROUP_PRINCIPAL_TYPE, groupId, categoryId, stateMachineId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/user-groups/{groupId}/categories/{categoryId}/state-machines/{stateMachineId}/start")
    ResponseEntity<Void> revokeUserGroupCategoryStateMachineStart(@PathVariable("groupId") UUID groupId,
                                                             @PathVariable("categoryId") UUID categoryId,
                                                             @PathVariable("stateMachineId") UUID stateMachineId,
                                                             Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        revokeCategoryStateMachineStart(GROUP_PRINCIPAL_TYPE, groupId, categoryId, stateMachineId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/users/{userId}/categories/{categoryId}/state-machines/start")
    Set<UUID> getUserCategoryStateMachineStartGrants(@PathVariable("userId") UUID userId,
                                                    @PathVariable("categoryId") UUID categoryId,
                                                    Authentication authentication) {
        requireAdmin(authentication);
        return accessReader.getStateMachineStartGrantsForCategory(categoryId, USER_PRINCIPAL_TYPE, userId);
    }

    @PostMapping("/users/{userId}/categories/{categoryId}/state-machines/{stateMachineId}/start")
    ResponseEntity<Void> grantUserCategoryStateMachineStart(@PathVariable("userId") UUID userId,
                                                           @PathVariable("categoryId") UUID categoryId,
                                                           @PathVariable("stateMachineId") UUID stateMachineId,
                                                           Authentication authentication) {
        requireAdmin(authentication);
        grantCategoryStateMachineStart(USER_PRINCIPAL_TYPE, userId, categoryId, stateMachineId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/users/{userId}/categories/{categoryId}/state-machines/{stateMachineId}/start")
    ResponseEntity<Void> revokeUserCategoryStateMachineStart(@PathVariable("userId") UUID userId,
                                                            @PathVariable("categoryId") UUID categoryId,
                                                            @PathVariable("stateMachineId") UUID stateMachineId,
                                                            Authentication authentication) {
        requireAdmin(authentication);
        revokeCategoryStateMachineStart(USER_PRINCIPAL_TYPE, userId, categoryId, stateMachineId);
        return ResponseEntity.noContent().build();
    }

    private void grantCategoryStateMachineStart(String principalType, UUID principalId, UUID categoryId, UUID stateMachineId) {
        accessService.grantStateMachineStart(categoryId, principalType, principalId, stateMachineId);
    }

    private void revokeCategoryStateMachineStart(String principalType, UUID principalId, UUID categoryId, UUID stateMachineId) {
        accessService.revokeStateMachineStart(categoryId, principalType, principalId, stateMachineId);
    }

    // --- Deleting a principal's entire grant of one category (the wireframe's "Delete" action next
    // to Edit -- only ever shown for a principal that has its own grant row, never for one that's
    // merely inheriting) ---

    @DeleteMapping("/user-groups/{groupId}/categories/{categoryId}")
    ResponseEntity<Void> deleteUserGroupCategoryGrant(@PathVariable("groupId") UUID groupId,
                                                @PathVariable("categoryId") UUID categoryId,
                                                Authentication authentication) {
        requireAdmin(authentication);
        requireUserGroupExists(groupId);
        accessService.deleteCategoryGrant(categoryId, GROUP_PRINCIPAL_TYPE, groupId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/users/{userId}/categories/{categoryId}")
    ResponseEntity<Void> deleteUserCategoryGrant(@PathVariable("userId") UUID userId,
                                               @PathVariable("categoryId") UUID categoryId,
                                               Authentication authentication) {
        requireAdmin(authentication);
        accessService.deleteCategoryGrant(categoryId, USER_PRINCIPAL_TYPE, userId);
        return ResponseEntity.noContent().build();
    }

    // --- User effective permissions ---

    @GetMapping("/users/{userId}/permissions")
    List<UserPermissionView> getUserEffectivePermissions(@PathVariable("userId") UUID userId,
                                                         Authentication authentication) {
        requireAdmin(authentication);

        // Get all groups user belongs to
        var userUserGroups = userGroupStore.getUserGroupsForUser(userId);
        if (userUserGroups.isEmpty()) {
            return List.of();
        }

        // We also need to know which group each grant belongs to. Re-query per group to get that mapping.
        // Actually, let's restructure: query grants per group to know which group provides which grant.
        record GrantWithUserGroup(UUID itemTypeId, String itemTypeName, String operation, String groupName) {}
        List<GrantWithUserGroup> grantsWithUserGroup = new ArrayList<>();
        for (var group : userUserGroups) {
            var groupGrants = accessReader.getItemTypeGrantsForPrincipal(GROUP_PRINCIPAL_TYPE, group.id());
            for (var g : groupGrants) {
                grantsWithUserGroup.add(new GrantWithUserGroup(g.itemTypeId(), g.itemTypeName(), g.permission(), group.name()));
            }
        }

        // UserGroup by (itemTypeId, operation) -> list of group names providing it
        record ItemOp(UUID itemTypeId, String itemTypeName, String operation) {}
        Map<ItemOp, List<String>> viaMap = new LinkedHashMap<>();
        for (var gwg : grantsWithUserGroup) {
            var key = new ItemOp(gwg.itemTypeId(), gwg.itemTypeName(), gwg.operation());
            viaMap.computeIfAbsent(key, k -> new ArrayList<>()).add(gwg.groupName());
        }

        // UserGroup by item type
        Map<UUID, UserPermissionView> byItemType = new LinkedHashMap<>();
        for (var entry : viaMap.entrySet()) {
            var key = entry.getKey();
            var viaUserGroups = entry.getValue();
            byItemType.compute(key.itemTypeId(), (_, existing) -> {
                var opWithVia = new OperationWithVia(key.operation(), viaUserGroups);
                if (existing == null) {
                    var ops = new ArrayList<OperationWithVia>();
                    ops.add(opWithVia);
                    return new UserPermissionView(key.itemTypeName(), key.itemTypeId(), ops);
                } else {
                    existing.operations().add(opWithVia);
                    return existing;
                }
            });
        }
        return new ArrayList<>(byItemType.values());
    }

    // --- User group memberships ---

    @GetMapping("/users/{userId}/user-groups")
    List<UserGroupMembershipView> getUserGroups(@PathVariable("userId") UUID userId,
                                            Authentication authentication) {
        requireAdmin(authentication);
        return userGroupStore.getUserGroupsForUser(userId).stream()
                .map(g -> new UserGroupMembershipView(g.id(), g.name()))
                .toList();
    }

    // --- Schema item types listing ---

    @GetMapping("/schema/item-types")
    List<ItemTypeView> listItemTypes(Authentication authentication) {
        requireAdmin(authentication);
        return schemaStore.getAllItems().stream()
                .map(item -> new ItemTypeView(item.id(), item.name()))
                .sorted((a, b) -> a.name().compareToIgnoreCase(b.name()))
                .toList();
    }

    // --- Helpers ---

    private void requireAdmin(Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        if (!principal.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can manage access");
        }
    }

    private void requireUserGroupExists(UUID groupId) {
        userGroupStore.findUserGroupById(groupId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, GROUP_NOT_FOUND));
    }

    private void requireValidPermissionRequest(PermissionRequest body) {
        if (body.itemTypeId() == null || body.operation() == null || body.operation().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "itemTypeId and operation are required");
        }
        if (!GrantStoreReader.ITEM_TYPE_READ.equals(body.operation()) && !GrantStoreReader.ITEM_TYPE_CREATE.equals(body.operation())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "operation must be one of: " + GrantStoreReader.ITEM_TYPE_READ + ", " + GrantStoreReader.ITEM_TYPE_CREATE);
        }
    }
}
