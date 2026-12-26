/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.RegisterStore;
import org.ntrloc.graph.inventory.item.projection.RegisterProjectionTestDomainInitializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.grant.GrantStore;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.mutation.CreateTransitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteTransitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateMachineView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminTransitionView;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Covers ItemWriteService.startStateMachine / executeTransition: permission (state-machine:start,
// transition:execute) checked first, the guard read from the register, END detach, and re-entry.
// Read-side (projection startable / availableTransitions) is covered in
// ItemProjectionEngineIntegrationTest.
class StateMachineExecutionIntegrationTest extends AbstractIntegrationTest {

    @Autowired private ItemWriteService itemWriteService;
    @Autowired private LedgerRegisterCoordinator coordinator;
    @Autowired private RegisterStore registerStore;
    @Autowired private SchemaService schemaService;
    @Autowired private GrantStore grantStore;
    @Autowired private TestRoles roles;
    @Autowired private org.ntrloc.graph.configuration.access.role.RoleService roleService;
    @Autowired private CategoryStore categoryStore;
    @Autowired private ManualCategoryAssignmentService categoryAssignmentService;
    @Autowired private UserStore userStore;
    @Autowired private RegisterProjectionTestDomainInitializer fixture;

    /**
     * Not static/final: needs a real, backed security_user row now that ledger_entry.created_by (Part E) has a NOT NULL
     * FK to security_user.id -- created fresh per test in setUp() via the already-autowired userStore, which a static
     * initializer can't reach.
     */
    private NtrlocPrincipal ADMIN;

    @BeforeEach
    void setUpAdmin() {
        var user = userStore.createUser("Root", "sme-root-" + UUID.randomUUID() + "@example.com", true);
        ADMIN = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
    }

    private UUID createBook(String title) {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.bookTypeId(),
                Map.of(fixture.titlePropertyId(), title), Map.of(), Set.of())), txn, ADMIN.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    private UUID machineId() {
        return schemaService.resolveStateMachineId(fixture.bookTypeId(),
                RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE);
    }

    private UUID transitionId(String name) {
        return machine().states().stream()
                .flatMap(s -> s.transitions().stream())
                .filter(t -> t.name().equals(name))
                .map(AdminTransitionView::id)
                .findFirst().orElseThrow();
    }

    private AdminStateMachineView machine() {
        return schemaService.getAdminSchema().items().stream()
                .filter(i -> i.id().equals(fixture.bookTypeId())).findFirst().orElseThrow()
                .stateMachines().stream().filter(m -> m.id().equals(machineId())).findFirst().orElseThrow();
    }

    private int status(Throwable t) {
        return ((ResponseStatusException) t).getStatusCode().value();
    }

    // --- start ---

    @Test
    void startStateMachine_entersTheStartTargetState() {
        UUID book = createBook("Dune");
        itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, ADMIN);

        UUID availableId = schemaService.resolveStateId(machineId(), RegisterProjectionTestDomainInitializer.AVAILABLE);
        assertThat(registerStore.currentStateIds(book)).containsEntry(machineId(), availableId);
    }

    @Test
    void startStateMachine_whenAlreadyActive_throwsConflict() {
        UUID book = createBook("Dune");
        itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, ADMIN);

        assertThatThrownBy(() -> itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, ADMIN))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(status(e)).isEqualTo(409));
    }

    @Test
    void startStateMachine_withoutTheStartGrant_throwsMutationValidationException() {
        UUID book = createBook("Dune");
        NtrlocPrincipal user = nonAdmin();

        assertThatThrownBy(() -> itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, user))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().contains("Not permitted to start")));
    }

    @Test
    void startStateMachine_startGrantViaACategory_isHonoredAndRevocable() {
        UUID book = createBook("Dune");
        NtrlocPrincipal user = nonAdmin();
        var category = categoryStore.createCategory("sme-" + UUID.randomUUID(), "fixture", "ITEM_TYPE", fixture.bookTypeId());
        categoryAssignmentService.addItemCategory(book, category.id(), ADMIN, "test");
        var role = roles.editor(fixture.bookTypeId()).categories(category.id()).starts(machineId()).grantToUser(user.id());
        assertThat(grantStore.getStateMachineStartGrantsByCategory(user.id(), Set.of()).get(category.id())).contains(machineId());

        itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, user);
        assertThat(registerStore.currentStateIds(book)).containsKey(machineId());

        // drive it (as admin) to Discontinued -> END so the machine is inactive again, then
        // revoke the start grant -- re-start must now be forbidden.
        UUID discontinued = schemaService.resolveStateId(machineId(), RegisterProjectionTestDomainInitializer.DISCONTINUED);
        UUID endStateId = schemaService.resolveStateId(machineId(), "__end__");
        schemaService.applyMutations(List.<DefinitionMutation>of(
                new CreateTransitionMutation(discontinued, endStateId, "RevokeTestEnd", null, null, null)));
        itemWriteService.executeTransition(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, transitionId("MarkOutOfStock"), ADMIN);
        itemWriteService.executeTransition(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, transitionId("Discontinue"), ADMIN);
        itemWriteService.executeTransition(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, transitionId("RevokeTestEnd"), ADMIN);
        assertThat(registerStore.currentStateIds(book)).doesNotContainKey(machineId());
        roleService.unassign(role.id(), "USER", user.id());

        assertThatThrownBy(() -> itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, user))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().contains("Not permitted to start")));
    }

    // --- execute ---

    @Test
    void executeTransition_advancesToTheTargetState() {
        UUID book = createBook("Dune");
        itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, ADMIN);

        itemWriteService.executeTransition(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, transitionId("MarkOutOfStock"), ADMIN);

        UUID outOfStock = schemaService.resolveStateId(machineId(), RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);
        assertThat(registerStore.currentStateIds(book)).containsEntry(machineId(), outOfStock);
    }

    @Test
    void executeTransition_notAvailableFromTheCurrentState_throwsBadRequest() {
        UUID book = createBook("Dune");
        itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, ADMIN);

        // Restock is OutOfStock -> Available; not reachable from Available
        assertThatThrownBy(() -> itemWriteService.executeTransition(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, transitionId("Restock"), ADMIN))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(status(e)).isEqualTo(400));
    }

    @Test
    void executeTransition_whenMachineNotActive_throwsConflict() {
        UUID book = createBook("Dune");
        assertThatThrownBy(() -> itemWriteService.executeTransition(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, transitionId("MarkOutOfStock"), ADMIN))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(status(e)).isEqualTo(409));
    }

    @Test
    void executeTransition_withoutTheExecuteGrant_throwsMutationValidationException() {
        UUID book = createBook("Dune");
        itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, ADMIN);
        NtrlocPrincipal user = nonAdmin();

        assertThatThrownBy(() -> itemWriteService.executeTransition(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, transitionId("MarkOutOfStock"), user))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().contains("Not permitted to execute")));
    }

    @Test
    void executeTransition_withAnUnsatisfiedGuard_throwsUnprocessable() {
        UUID book = createBook("Dune");
        addGuardedRetire("{\"type\":\"PROPERTY_VALUE\",\"propertyName\":\"title\",\"operator\":\"EQUALS\",\"value\":\"NOPE\"}");
        itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, ADMIN);

        assertThatThrownBy(() -> itemWriteService.executeTransition(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, transitionId("GuardedRetire"), ADMIN))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(status(e)).isEqualTo(422));
    }

    // The guard reads the item's committed values from the register: a property by name, and its current
    // state in a machine by name.
    @Test
    void executeTransition_withASatisfiedGuard_advances() {
        UUID book = createBook("Dune");
        UUID discontinued = addGuardedRetire("""
                {"type":"AND","predicates":[
                  {"type":"PROPERTY_VALUE","propertyName":"title","operator":"EQUALS","value":"Dune"},
                  {"type":"STATE_VALUE","stateMachineName":"%s","stateName":"%s"}]}"""
                .formatted(RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, RegisterProjectionTestDomainInitializer.AVAILABLE));
        itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, ADMIN);

        itemWriteService.executeTransition(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, transitionId("GuardedRetire"), ADMIN);

        assertThat(registerStore.currentStateIds(book)).containsEntry(machineId(), discontinued);
    }

    // Permission comes first: a caller who may not execute the transition learns only that, not whether
    // the guard would have passed.
    @Test
    void executeTransition_withoutTheExecuteGrant_reportsThatBeforeTheGuard() {
        UUID book = createBook("Dune");
        addGuardedRetire("{\"type\":\"PROPERTY_VALUE\",\"propertyName\":\"title\",\"operator\":\"EQUALS\",\"value\":\"NOPE\"}");
        itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, ADMIN);
        NtrlocPrincipal user = nonAdmin();

        assertThatThrownBy(() -> itemWriteService.executeTransition(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, transitionId("GuardedRetire"), user))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().contains("Not permitted to execute")));
    }

    @Test
    void startStateMachine_withoutTheStartGrant_reportsThatBeforeAlreadyActive() {
        UUID book = createBook("Dune");
        itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, ADMIN);
        NtrlocPrincipal user = nonAdmin();

        assertThatThrownBy(() -> itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, user))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().contains("Not permitted to start")));
    }

    /**
     * Adds an Available -> Discontinued transition named GuardedRetire with the given guard, replacing one an earlier
     * test added (the fixture's schema is shared across the class); returns Discontinued's id.
     */
    private UUID addGuardedRetire(String guardJson) {
        machine().states().stream().flatMap(s -> s.transitions().stream())
                .filter(t -> t.name().equals("GuardedRetire")).findFirst()
                .ifPresent(t -> schemaService.applyMutations(List.<DefinitionMutation>of(new DeleteTransitionMutation(t.id()))));
        UUID available = schemaService.resolveStateId(machineId(), RegisterProjectionTestDomainInitializer.AVAILABLE);
        UUID discontinued = schemaService.resolveStateId(machineId(), RegisterProjectionTestDomainInitializer.DISCONTINUED);
        schemaService.applyMutations(List.<DefinitionMutation>of(new CreateTransitionMutation(
                available, discontinued, "GuardedRetire", null, null, JsonMapper.builder().build().readTree(guardJson))));
        return discontinued;
    }

    // --- END detach + re-entry ---

    @Test
    void executeTransition_intoEnd_detachesTheMachine_andReStartWorks() {
        UUID book = createBook("Dune");
        UUID available = schemaService.resolveStateId(machineId(), RegisterProjectionTestDomainInitializer.AVAILABLE);
        UUID endStateId = schemaService.resolveStateId(machineId(), "__end__");
        schemaService.applyMutations(List.<DefinitionMutation>of(
                new CreateTransitionMutation(available, endStateId, "Archive", null, null, null)));
        itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, ADMIN);

        itemWriteService.executeTransition(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, transitionId("Archive"), ADMIN);
        assertThat(registerStore.currentStateIds(book)).doesNotContainKey(machineId());

        // re-entry
        itemWriteService.startStateMachine(book, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, ADMIN);
        assertThat(registerStore.currentStateIds(book)).containsEntry(machineId(), available);
    }

    private NtrlocPrincipal nonAdmin() {
        var user = userStore.createUser("User", "sme-" + UUID.randomUUID() + "@example.com", false);
        return TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);
    }
}
