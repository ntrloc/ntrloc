package org.ntrloc.graph;

import org.ntrloc.graph.db.coordinator.JournalRegisterCoordinator;
import org.ntrloc.graph.db.coordinator.JournalRegisterCoordinatorImpl;
import org.ntrloc.graph.db.partition.journal.JournalStoreWriter;
import org.ntrloc.graph.peering.NoPeeringAutoConfiguration;
import org.ntrloc.graph.peering.PeeringOriginWriter;
import org.ntrloc.graph.peering.ProxyReceiver;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.ntrloc.graph.db.EntityReadService;
import org.ntrloc.graph.db.EntityWriteService;
import org.ntrloc.graph.db.coordinator.LedgerRegisterCoordinator;
import org.ntrloc.graph.db.coordinator.LedgerRegisterCoordinatorImpl;
import org.ntrloc.graph.db.partition.authorization.AccessService;
import org.ntrloc.graph.changeset.ChangesetAccessService;
import org.ntrloc.graph.changeset.ChangesetGroupStore;
import org.ntrloc.graph.changeset.ChangesetNoticeStore;
import org.ntrloc.graph.changeset.ChangesetService;
import org.ntrloc.graph.changeset.ChangesetStore;
import org.ntrloc.graph.changeset.ChangesetStoreWriter;
import org.ntrloc.graph.changeset.ChangesetTopics;
import org.ntrloc.graph.changeset.ChangesetUserService;
import org.ntrloc.graph.sandbox.SandboxService;
import org.ntrloc.graph.sandbox.SandboxStore;
import org.ntrloc.graph.sandbox.SandboxStoreWriter;
import org.ntrloc.graph.db.partition.security.UserService;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.ntrloc.graph.cluster.ClusterService;
import org.flowable.common.engine.api.delegate.event.FlowableEventListener;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.EventListener;
import org.ntrloc.graph.db.partition.authorization.ManualCategoryAssignmentService;
import org.ntrloc.graph.db.partition.authorization.repository.GrantsView;
import org.ntrloc.graph.db.partition.authorization.repository.UserGrantsView;
import org.ntrloc.graph.db.partition.authorization.repository.GrantStore;
import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreWriter;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryStore;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryStoreWriter;
import org.ntrloc.graph.db.partition.authorization.RoleService;
import org.ntrloc.graph.db.partition.authorization.repository.RoleStore;
import org.ntrloc.graph.db.partition.authorization.repository.RoleStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.RoleStoreWriter;
import org.ntrloc.graph.db.partition.ledger.LedgerStore;
import org.ntrloc.graph.db.partition.ledger.LedgerStoreWriter;
import org.ntrloc.graph.db.partition.register.RegisterStore;
import org.ntrloc.graph.db.partition.register.RegisterStoreWriter;
import org.ntrloc.graph.mutation.MutationRequestProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.codeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// The architecture's rules (docs/ntrloc-architecture-rationalization.md §2), checked against production
// classes. Tests may use the store classes directly to set up fixtures.
@AnalyzeClasses(packages = "org.ntrloc.graph", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureRulesTest {

    // Rule 2/7: the coordinators keep the register consistent with what it's materialized from -- the ledger (this
    // domain's own facts) and the peering journal (proxies, held on loan) -- so they alone write them. The journal's
    // store is the peering implementation's; the starter's only implementation is the no-peering default, which refuses.
    @ArchTest
    static final ArchRule onlyTheCoordinatorsWriteTheLedgerJournalAndRegister = noClasses()
            .that().doNotBelongToAnyOf(LedgerRegisterCoordinatorImpl.class, JournalRegisterCoordinatorImpl.class, RegisterStore.class,
                    LedgerStore.class, RegisterStoreWriter.class, LedgerStoreWriter.class, JournalStoreWriter.class,
                    NoPeeringAutoConfiguration.class, NoPeeringAutoConfiguration.NoJournal.class)
            .should().dependOnClassesThat().belongToAnyOf(RegisterStoreWriter.class, LedgerStoreWriter.class, JournalStoreWriter.class)
            .because("only the ledger/register and journal/register coordinators may write the ledger, the journal or the register");

    // The ledger side's twin is the journal side's: no proxy write goes anywhere but through ProxyReceiver.
    @ArchTest
    static final ArchRule onlyTheProxyReceiverCallsTheJournalCoordinator = noClasses()
            .that().resideOutsideOfPackage("org.ntrloc.graph.db.coordinator..")
            .and().doNotBelongToAnyOf(ProxyReceiver.class)
            .should().dependOnClassesThat().belongToAnyOf(JournalRegisterCoordinator.class)
            .because("every proxy write goes through ProxyReceiver");

    // §5.2: one write path. Item and link changes, transitions included, go through MutationRequestProcessor.
    // ManualCategoryAssignmentService is a known second path (§8), allowed here so the exception stays visible.
    @ArchTest
    static final ArchRule onlyTheMutationProcessorCallsTheCoordinator = noClasses()
            .that().resideOutsideOfPackage("org.ntrloc.graph.db.coordinator..")
            .and().doNotBelongToAnyOf(MutationRequestProcessor.class, ManualCategoryAssignmentService.class)
            .should().dependOnClassesThat().belongToAnyOf(LedgerRegisterCoordinator.class)
            .because("every write goes through MutationRequestProcessor");

    // §7: Access answers permission questions about a principal; it doesn't depend on how that principal
    // was authenticated or resolved. (The access admin controllers and startup initializers, which look
    // up users and groups, are I/O and may.)
    @ArchTest
    static final ArchRule accessDoesNotDependOnSecurity = noClasses()
            .that().belongToAnyOf(AccessService.class, ManualCategoryAssignmentService.class, UserGrantsView.class, GrantsView.class,
                    GrantStore.class, GrantStoreReader.class, GrantStoreWriter.class,
                    CategoryStore.class, CategoryStoreReader.class, CategoryStoreWriter.class,
                    RoleService.class, RoleStore.class, RoleStoreReader.class, RoleStoreWriter.class)
            .should().dependOnClassesThat().resideInAPackage("org.ntrloc.graph.db.partition.security..")
            .because("the access service and store work from the principal alone");

    // Rule 7: outside its own package a store is reached through its reader or writer interface, so who
    // holds the writer is visible (and checked above).
    @ArchTest
    static final ArchRule storesAreUsedThroughTheirInterfaces = noClasses()
            .that().resideOutsideOfPackages("org.ntrloc.graph.db.partition.register..", "org.ntrloc.graph.db.partition.ledger..",
                    "org.ntrloc.graph.db.partition.journal..", "org.ntrloc.graph.peering..",
                    "org.ntrloc.graph.db.partition.authorization.repository..")
            .should().dependOnClassesThat().belongToAnyOf(RegisterStore.class, LedgerStore.class,
                    GrantStore.class, CategoryStore.class, RoleStore.class)
            .because("stores are used through their <Name>StoreReader / <Name>StoreWriter interfaces");

    // Rule 5: the read side can be called by anything, so it never depends on the write side.
    @ArchTest
    static final ArchRule readsNeverDependOnWrites = noClasses()
            .that().belongToAnyOf(EntityReadService.class).or().resideInAPackage("org.ntrloc.graph.projection..")
            .should().dependOnClassesThat().belongToAnyOf(EntityWriteService.class, RegisterStoreWriter.class, LedgerStoreWriter.class,
                    JournalStoreWriter.class, PeeringOriginWriter.class)
            .orShould().dependOnClassesThat().resideInAnyPackage("org.ntrloc.graph.mutation..", "org.ntrloc.graph.db.coordinator..")
            .because("reads never depend on writes");

    // Rules 1-2: stores are CRUD on their own data and never call up into services. Schema change events are
    // the one way in (a store keeps its tables in step with the schema), which is a notification, not a call.
    @ArchTest
    static final ArchRule storesDoNotDependOnServices = noClasses()
            .that().belongToAnyOf(RegisterStore.class, LedgerStore.class, GrantStore.class,
                    CategoryStore.class, RoleStore.class)
            .should().dependOnClassesThat(serviceLayer())
            .because("stores never depend on services");

    // ---- Changesets and sandboxes (docs/ntrloc-changesets-plan.md step 0.1; system model notes §9.3, §13.1) ----

    private static final String CHANGESET_PACKAGE = "org.ntrloc.graph.changeset..";
    private static final String SANDBOX_PACKAGE = "org.ntrloc.graph.sandbox..";

    // §9.3: the live path has no changeset or sandbox code in it. Live never consults, waits on or pushes to them.
    @ArchTest
    static final ArchRule theLivePathNeverRefersToChangesetsOrSandboxes = noClasses()
            .that().resideOutsideOfPackages(CHANGESET_PACKAGE, SANDBOX_PACKAGE)
            .should().dependOnClassesThat().resideInAnyPackage(CHANGESET_PACKAGE, SANDBOX_PACKAGE)
            .because("live is never touched by changesets or sandboxes; they compare themselves with live");

    // A sandbox shows a changeset; a changeset knows nothing of the sandboxes it's shown in.
    @ArchTest
    static final ArchRule changesetsDontKnowSandboxes = noClasses()
            .that().resideInAPackage(CHANGESET_PACKAGE)
            .should().dependOnClassesThat().resideInAPackage(SANDBOX_PACKAGE)
            .because("a changeset is inert until applied, whether or not a sandbox shows it");

    // Notes §13.1: a changeset learns what live did only by comparing itself with live, never by listening, so
    // it can't hold up or break live's events. Its cluster topics come only through ChangesetTopics, which names
    // them all under "changeset."; sandboxes use none.
    @ArchTest
    static final ArchRule changesetCodeReachesTheClusterOnlyThroughChangesetTopics = noClasses()
            .that().resideInAnyPackage(CHANGESET_PACKAGE, SANDBOX_PACKAGE)
            .and().doNotBelongToAnyOf(ChangesetTopics.class)
            .should().dependOnClassesThat().belongToAnyOf(ClusterService.class)
            .orShould().dependOnClassesThat().resideInAPackage("com.hazelcast..")
            .because("changesets and sandboxes may use only their own cluster topics, never live's (notes §13.1)");

    @ArchTest
    static final ArchRule changesetsAndSandboxesNeverListenToEvents = noMethods()
            .that().areDeclaredInClassesThat().resideInAnyPackage(CHANGESET_PACKAGE, SANDBOX_PACKAGE)
            .should().beMetaAnnotatedWith(EventListener.class)
            .because("a changeset compares itself with live; it never listens for live's events (notes §13.1)");

    @ArchTest
    static final ArchRule changesetAndSandboxClassesAreNotEventListeners = noClasses()
            .that().resideInAnyPackage(CHANGESET_PACKAGE, SANDBOX_PACKAGE)
            .should().beAssignableTo(ApplicationListener.class)
            .orShould().beAssignableTo(FlowableEventListener.class)
            .because("a changeset compares itself with live; it never listens for live's events (notes §13.1)");

    // Notes §13.6: a change to users or groups and its changelog entry commit together, so every one goes
    // through UserService, whose methods are transactional (UserStore writes the entry).
    @ArchTest
    static final ArchRule usersAndGroupsChangeOnlyThroughUserService = noClasses()
            .that().doNotBelongToAnyOf(UserService.class, UserStore.class, UserGroupStore.class)
            .should().callMethodWhere(com.tngtech.archunit.core.domain.JavaCall.Predicates.target(
                    com.tngtech.archunit.core.domain.properties.HasOwner.Predicates.With.<com.tngtech.archunit.core.domain.JavaClass>owner(
                            com.tngtech.archunit.core.domain.JavaClass.Predicates.equivalentTo(UserStore.class)
                                    .or(com.tngtech.archunit.core.domain.JavaClass.Predicates.equivalentTo(UserGroupStore.class))))
                    .and(com.tngtech.archunit.core.domain.JavaCall.Predicates.target(
                            com.tngtech.archunit.core.domain.properties.HasName.Predicates.nameMatching(
                                    "create(Root)?UserGroup|createUser|updateUser(Group)?|deleteUser(Group)?|setParent|addUserToUserGroup|removeUserFromUserGroup|addAllUsersToUserGroup"))))
            .because("a change to users or groups is logged in the same transaction, which UserService provides (notes §13.6)");

    // A store and the one service allowed to write it. `writeAccess` is what writing takes: the store's
    // writer interface, or the store itself if it has none. Listed as each partition is restructured.
    private record SingleWriter(Class<?> writeAccess, Class<?> writer) {}

    private static final List<SingleWriter> SINGLE_WRITERS = List.of(
            new SingleWriter(GrantStoreWriter.class, AccessService.class),
            new SingleWriter(CategoryStoreWriter.class, AccessService.class),
            new SingleWriter(RoleStoreWriter.class, RoleService.class),
            new SingleWriter(ChangesetStoreWriter.class, ChangesetService.class),
            new SingleWriter(ChangesetNoticeStore.class, ChangesetAccessService.class),
            new SingleWriter(ChangesetGroupStore.class, ChangesetUserService.class),
            new SingleWriter(SandboxStoreWriter.class, SandboxService.class),
            new SingleWriter(org.ntrloc.graph.changeset.ChangesetRoleStoreWriter.class, org.ntrloc.graph.changeset.ChangesetRoleService.class),
            new SingleWriter(org.ntrloc.graph.changeset.ChangesetCategoryStoreWriter.class, org.ntrloc.graph.changeset.ChangesetCategoryService.class),
            new SingleWriter(org.ntrloc.graph.changeset.ChangesetPipelineStoreWriter.class, org.ntrloc.graph.changeset.ChangesetPipelineService.class),
            new SingleWriter(org.ntrloc.graph.db.partition.authorization.repository.CategoryDecisionPipelineStoreWriter.class,
                    org.ntrloc.graph.db.partition.authorization.PipelineService.class),
            new SingleWriter(org.ntrloc.graph.sandbox.SandboxCategoryStore.class, org.ntrloc.graph.sandbox.SandboxCategories.class),
            new SingleWriter(PeeringOriginWriter.class, JournalRegisterCoordinatorImpl.class));

    // §8.6: each store has exactly one service that writes it (a service may own several stores).
    @ArchTest
    static void eachStoreHasOneWritingService(JavaClasses classes) {
        for (SingleWriter entry : SINGLE_WRITERS) {
            noClasses()
                    .that().doNotBelongToAnyOf(entry.writer(), entry.writeAccess())
                    .and().areNotAssignableTo(entry.writeAccess())
                    .should().dependOnClassesThat().belongToAnyOf(entry.writeAccess())
                    .because(entry.writer().getSimpleName() + " is the only service that writes through "
                            + entry.writeAccess().getSimpleName())
                    .check(classes);
        }
    }

    // Stores covered by the transaction rule below. Listed as each partition is restructured.
    private static final List<Class<?>> TRANSACTION_FREE_STORES = List.of(GrantStore.class, CategoryStore.class, RoleStore.class, ChangesetStore.class, ChangesetNoticeStore.class,
            ChangesetGroupStore.class, SandboxStore.class, org.ntrloc.graph.changeset.ChangesetRoleStore.class,
            org.ntrloc.graph.sandbox.SandboxCategoryStore.class);

    // §8.6: stores own their storage, not transactions. The logical layer decides where a transaction
    // starts and ends; a store method needing atomicity requires one (Propagation.MANDATORY) without
    // starting it.
    @ArchTest
    static void storesNeverStartTransactions(JavaClasses classes) {
        if (TRANSACTION_FREE_STORES.isEmpty()) {
            return;
        }
        Class<?>[] stores = TRANSACTION_FREE_STORES.toArray(Class<?>[]::new);
        noClasses()
                .that().belongToAnyOf(stores)
                .should().dependOnClassesThat().belongToAnyOf(TransactionTemplate.class, PlatformTransactionManager.class)
                .because("stores never start transactions")
                .check(classes);
        codeUnits()
                .that().areDeclaredInClassesThat().belongToAnyOf(stores)
                .should(onlyRequireATransaction())
                .because("a store method may require a transaction but never starts one")
                .check(classes);
    }

    private static ArchCondition<JavaCodeUnit> onlyRequireATransaction() {
        return new ArchCondition<>("be @Transactional only with Propagation.MANDATORY") {
            @Override
            public void check(JavaCodeUnit unit, ConditionEvents events) {
                checkAnnotation(unit.tryGetAnnotationOfType(Transactional.class.getName()), unit.getFullName(), events);
                checkAnnotation(unit.getOwner().tryGetAnnotationOfType(Transactional.class.getName()), unit.getOwner().getName(), events);
            }

            private void checkAnnotation(java.util.Optional<? extends JavaAnnotation<?>> annotation, String where, ConditionEvents events) {
                annotation.ifPresent(a -> {
                    Object propagation = a.get("propagation").orElse(null);
                    boolean mandatory = propagation != null && propagation.toString().endsWith(Propagation.MANDATORY.name());
                    if (!mandatory) {
                        events.add(SimpleConditionEvent.violated(a, where + " starts a transaction (@Transactional without Propagation.MANDATORY)"));
                    }
                });
            }
        };
    }

    private static com.tngtech.archunit.base.DescribedPredicate<JavaClass> serviceLayer() {
        return resideInAnyPackage(
                "org.ntrloc.graph.db.partition.schema..",
                "org.ntrloc.graph.db.partition.authorization..",
                "org.ntrloc.graph.db.partition.binary..",
                "org.ntrloc.graph.db.coordinator..",
                "org.ntrloc.graph.mutation..",
                "org.ntrloc.graph.projection..")
                .and(not(resideInAnyPackage("org.ntrloc.graph.db.partition.schema.event..",
                        "org.ntrloc.graph.db.partition.authorization.repository..")))
                .as("service-layer classes (schema change events and the access store's own package aside)");
    }
}
