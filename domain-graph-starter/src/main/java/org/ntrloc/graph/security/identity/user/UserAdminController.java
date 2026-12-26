/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.user;

import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;

import org.ntrloc.graph.configuration.access.group.DefaultUserGroupInitializer;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Users, their group memberships and their tokens, for admins. */
@RestController
@RequestMapping("/api/admin/users")
public class UserAdminController {

    /**
     * A user, as an admin sees them.
     *
     * @param id the user's id
     * @param displayName their display name
     * @param email their email
     * @param isAdmin whether they're an admin
     */
    public record UserView(UUID id, String displayName, String email, boolean isAdmin) {}

    /**
     * A user to create.
     *
     * @param displayName their display name
     * @param email their email
     * @param password their local password; blank for none
     * @param role "ADMIN" for an admin
     */
    public record CreateUserRequest(String displayName, String email, String password, String role) {}

    /**
     * A user's new details.
     *
     * @param displayName their display name
     * @param email their email
     * @param role "ADMIN" for an admin
     */
    public record UpdateUserRequest(String displayName, String email, String role) {}

    /**
     * A new local password.
     *
     * @param newPassword the password
     */
    public record ResetPasswordRequest(String newPassword) {}

    /**
     * A token to issue to a user.
     *
     * @param name what the token is called
     * @param expiresInDays how long it lasts; null for no expiry
     */
    public record CreateTokenRequest(String name, Integer expiresInDays) {}

    /**
     * A token just issued: the only time its raw value is shown.
     *
     * @param id the token's id
     * @param name what it's called
     * @param token its raw value
     * @param expiresAt when it expires; null for never
     */
    public record CreatedTokenResponse(UUID id, String name, String token, OffsetDateTime expiresAt) {}

    /**
     * A group the user is in.
     *
     * @param id the group's id
     * @param name its name
     */
    public record UserGroupMembershipView(UUID id, String name) {}

    /**
     * A token, without its value.
     *
     * @param id the token's id
     * @param name what it's called
     * @param createdAt when it was issued
     * @param expiresAt when it expires; null for never
     */
    public record TokenSummaryResponse(UUID id, String name, OffsetDateTime createdAt, OffsetDateTime expiresAt) {}

    private final UserStore store;
    private final UserGroupStore userGroupStore;
    private final UserService userService;
    private final PersonalAccessTokenService patService;
    private final ExternalPrincipalResolver principalResolver;
    private final DefaultUserGroupInitializer defaultUserGroupInitializer;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    /**
     * Creates the controller.
     *
     * @param store the users
     * @param userGroupStore the groups
     * @param userService changes users
     * @param patService issues and revokes tokens
     * @param principalResolver who is asking
     * @param defaultUserGroupInitializer the default group new users join
     */
    public UserAdminController(UserStore store, UserGroupStore userGroupStore, UserService userService, PersonalAccessTokenService patService,
                               ExternalPrincipalResolver principalResolver, DefaultUserGroupInitializer defaultUserGroupInitializer) {
        this.store = store;
        this.userGroupStore = userGroupStore;
        this.userService = userService;
        this.patService = patService;
        this.principalResolver = principalResolver;
        this.defaultUserGroupInitializer = defaultUserGroupInitializer;
    }

    @GetMapping
    List<UserView> listUsers() {
        return store.listUsers().stream()
                .map(u -> new UserView(u.id(), u.displayName(), u.email(), u.isAdmin()))
                .toList();
    }

    @PostMapping
    UserView createUser(@RequestBody CreateUserRequest body, Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        if (!principal.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can create users");
        }
        requireIdentityFields(body.displayName(), body.email());
        if (isBlank(body.password())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password is required");
        }
        if (store.findUserByEmail(body.email()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already in use: " + body.email());
        }

        boolean isAdmin = isAdminRole(body.role());
        var user = userService.createUser(body.displayName(), body.email(), isAdmin);
        String passwordHash = "{bcrypt}" + encoder.encode(body.password());
        store.createLocalCredentials(user.id(), passwordHash);
        defaultUserGroupInitializer.addUserToDefaultUserGroup(user.id());
        return new UserView(user.id(), user.displayName(), user.email(), user.isAdmin());
    }

    @PutMapping("/{userId}")
    UserView updateUser(@PathVariable("userId") UUID userId, @RequestBody UpdateUserRequest body,
                        Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        if (!principal.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can update users");
        }
        requireIdentityFields(body.displayName(), body.email());
        store.findUserByEmail(body.email())
                .filter(existing -> !existing.id().equals(userId))
                .ifPresent(existing -> {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already in use: " + body.email());
                });
        boolean isAdmin = isAdminRole(body.role());
        userService.updateUser(userId, body.displayName(), body.email(), isAdmin);
        return new UserView(userId, body.displayName(), body.email(), isAdmin);
    }

    @DeleteMapping("/{userId}")
    ResponseEntity<Void> deleteUser(@PathVariable("userId") UUID userId, Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        if (!principal.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can delete users");
        }
        if (principal.id().equals(userId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot delete your own account");
        }
        userService.deleteUser(userId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{userId}/password")
    ResponseEntity<Void> resetPassword(@PathVariable("userId") UUID userId, @RequestBody ResetPasswordRequest body,
                                        Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        if (!principal.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can reset passwords");
        }
        String passwordHash = "{bcrypt}" + encoder.encode(body.newPassword());
        store.updatePasswordHash(userId, passwordHash);
        return ResponseEntity.noContent().build();
    }

    /** The groups the user is a member of (not the groups above them). */
    @GetMapping("/{userId}/user-groups")
    List<UserGroupMembershipView> getUserGroups(@PathVariable("userId") UUID userId, Authentication authentication) {
        requireAdmin(authentication);
        return userGroupStore.getUserGroupsForUser(userId).stream().map(g -> new UserGroupMembershipView(g.id(), g.name())).toList();
    }

    @GetMapping("/{userId}/tokens")
    List<TokenSummaryResponse> listTokens(@PathVariable("userId") UUID userId,
                                           Authentication authentication) {
        requireAdmin(authentication);
        return patService.listForUser(userId).stream()
                .map(t -> new TokenSummaryResponse(t.id(), t.name(), t.createdAt(), t.expiresAt()))
                .toList();
    }

    @PostMapping("/{userId}/tokens")
    ResponseEntity<CreatedTokenResponse> createToken(@PathVariable("userId") UUID userId,
                                                      @RequestBody CreateTokenRequest body,
                                                      Authentication authentication) {
        requireAdmin(authentication);
        var issued = patService.issueForUser(userId, body.name(), body.expiresInDays());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new CreatedTokenResponse(issued.id(), issued.name(), issued.rawToken(), issued.expiresAt()));
    }

    @DeleteMapping("/{userId}/tokens/{tokenId}")
    ResponseEntity<Void> revokeToken(@PathVariable("userId") UUID userId, @PathVariable("tokenId") UUID tokenId,
                                      Authentication authentication) {
        requireAdmin(authentication);
        patService.revokeForUser(userId, tokenId);
        return ResponseEntity.noContent().build();
    }

    private static void requireIdentityFields(String displayName, String email) {
        if (isBlank(email)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email is required");
        }
        if (isBlank(displayName)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Display name is required");
        }
    }

    /**
     * The request's "role" ("ADMIN" or "USER", any case) sets security_user.is_admin -- the only place admin comes
     * from.
     */
    private static boolean isAdminRole(String role) {
        return "ADMIN".equalsIgnoreCase(role);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private void requireAdmin(Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        if (!principal.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can manage tokens");
        }
    }
}
