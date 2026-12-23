package org.ntrloc.graph;

import org.ntrloc.graph.peering.exchange.inbound.JournalRegisterCoordinator;
import org.ntrloc.graph.peering.exchange.inbound.JournalRegisterCoordinatorImpl;
import org.ntrloc.graph.peering.exchange.inbound.journal.JournalStoreWriter;
import org.ntrloc.graph.peering.NoPeeringAutoConfiguration;
import org.ntrloc.graph.peering.exchange.inbound.PeeringOriginWriter;
import org.ntrloc.graph.peering.exchange.inbound.ProxyReceiver;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.inventory.item.projection.ItemReadService;
import org.ntrloc.graph.inventory.item.mutation.ItemWriteService;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinatorImpl;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.group.ChangesetGroupStore;
import org.ntrloc.graph.configuration.changeset.LiveChangeAcknowledgementStore;
import org.ntrloc.graph.configuration.changeset.ChangesetService;
import org.ntrloc.graph.configuration.changeset.ChangesetStore;
import org.ntrloc.graph.configuration.changeset.ChangesetStoreWriter;
import org.ntrloc.graph.configuration.changeset.ChangesetTopics;
import org.ntrloc.graph.configuration.access.group.ChangesetUserService;
import org.ntrloc.graph.configuration.sandbox.SandboxService;
import org.ntrloc.graph.configuration.sandbox.SandboxStore;
import org.ntrloc.graph.configuration.sandbox.SandboxStoreWriter;
import org.ntrloc.graph.security.identity.user.UserService;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.runtime.cluster.ClusterService;
import org.flowable.common.engine.api.delegate.event.FlowableEventListener;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.EventListener;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.grant.GrantsView;
import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.configuration.access.grant.GrantStore;
import org.ntrloc.graph.configuration.access.grant.GrantStoreReader;
import org.ntrloc.graph.configuration.access.grant.GrantStoreWriter;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.configuration.access.category.CategoryStoreWriter;
import org.ntrloc.graph.configuration.access.role.RoleService;
import org.ntrloc.graph.configuration.access.role.RoleStore;
import org.ntrloc.graph.configuration.access.role.RoleStoreReader;
import org.ntrloc.graph.configuration.access.role.RoleStoreWriter;
import org.ntrloc.graph.inventory.item.ledger.LedgerStore;
import org.ntrloc.graph.inventory.item.ledger.LedgerStoreWriter;
import org.ntrloc.graph.inventory.item.RegisterStore;
import org.ntrloc.graph.inventory.item.RegisterStoreWriter;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static org.assertj.core.api.Assertions.assertThat;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.simpleNameEndingWith;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.codeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// The architecture's rules (docs/ntrloc-architecture-rationalization.md §2), checked against production
// classes. Tests may use the store classes directly to set up fixtures.
@AnalyzeClasses(packages = "org.ntrloc.graph", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureRulesTest {

    // Every package a rule names, so that a rule naming a package that has moved away fails instead of passing silently.
    private static final Set<String> NAMED_PACKAGES = new LinkedHashSet<>();

    private static String pkg(String name) {
        NAMED_PACKAGES.add(name);
        return name;
    }

    // Rule 2/7: the coordinators keep the register consistent with what it's materialized from -- the ledger (this
    // domain's own facts) and the peering journal (proxies, held on loan) -- so they alone write them. The journal's
    // store is the peering implementation's; the starter's only implementation is the no-peering default, which refuses.
    @ArchTest
    static final ArchRule onlyTheCoordinatorsWriteTheLedgerJournalAndRegister = noClasses()
            .that().doNotBelongToAnyOf(LedgerRegisterCoordinatorImpl.class, JournalRegisterCoordinatorImpl.class, RegisterStore.class,
                    LedgerStore.class, RegisterStoreWriter.class, LedgerStoreWriter.class, JournalStoreWriter.class,
                    NoPeeringAutoConfiguration.class, NoPeeringAutoConfiguration.NoJournal.class)
            // The journal's own store, package-private in peering.
            .and().doNotHaveFullyQualifiedName("org.ntrloc.graph.peering.exchange.inbound.journal.PeeringJournalStore")
            .should().dependOnClassesThat().belongToAnyOf(RegisterStoreWriter.class, LedgerStoreWriter.class, JournalStoreWriter.class)
            .because("only the ledger/register and journal/register coordinators may write the ledger, the journal or the register");

    // The ledger side's twin is the journal side's: no proxy write goes anywhere but through ProxyReceiver.
    @ArchTest
    static final ArchRule onlyTheProxyReceiverCallsTheJournalCoordinator = noClasses()
            .that().doNotBelongToAnyOf(ProxyReceiver.class, JournalRegisterCoordinatorImpl.class)
            .should().dependOnClassesThat().belongToAnyOf(JournalRegisterCoordinator.class)
            .because("every proxy write goes through ProxyReceiver");

    // §5.2: one write path. Item and link changes, transitions included, go through MutationRequestProcessor.
    // ManualCategoryAssignmentService is a known second path (§8), allowed here so the exception stays visible.
    @ArchTest
    static final ArchRule onlyTheMutationProcessorCallsTheCoordinator = noClasses()
            .that().doNotBelongToAnyOf(LedgerRegisterCoordinatorImpl.class, MutationRequestProcessor.class, ManualCategoryAssignmentService.class)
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
            // users and signing in; groups are access's own
            .should().dependOnClassesThat().resideInAnyPackage(pkg("org.ntrloc.graph.security.identity.user.."),
                    pkg("org.ntrloc.graph.security.identity.signin.."))
            .because("the access service and store work from the principal alone");

    // Rule 7: outside its own package a store is reached through its reader or writer interface, so who
    // holds the writer is visible (and checked above).
    @ArchTest
    static final ArchRule storesAreUsedThroughTheirInterfaces = noClasses()
            // the register's own package (not its children), the ledger's, conformance's registers, and peering
            .that().resideOutsideOfPackages("org.ntrloc.graph.inventory.item", pkg("org.ntrloc.graph.inventory.item.ledger.."),
                    pkg("org.ntrloc.graph.inventory.item.conformance.."), pkg("org.ntrloc.graph.peering.."))
            // access's stores share their subject's package, so only they may use themselves
            .and().doNotBelongToAnyOf(GrantStore.class, CategoryStore.class, RoleStore.class)
            .should().dependOnClassesThat().belongToAnyOf(RegisterStore.class, LedgerStore.class,
                    GrantStore.class, CategoryStore.class, RoleStore.class)
            .because("stores are used through their <Name>StoreReader / <Name>StoreWriter interfaces");

    // Rule 5: the read side can be called by anything, so it never depends on the write side.
    @ArchTest
    static final ArchRule readsNeverDependOnWrites = noClasses()
            .that().resideInAPackage(pkg("org.ntrloc.graph.inventory.item.projection.."))
            .should().dependOnClassesThat().belongToAnyOf(ItemWriteService.class, RegisterStoreWriter.class, LedgerStoreWriter.class,
                    JournalStoreWriter.class, PeeringOriginWriter.class)
            .orShould().dependOnClassesThat().resideInAPackage(pkg("org.ntrloc.graph.inventory.item.mutation.."))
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
    //
    // A draft form is a Changeset… class and a sandbox form a Sandbox… class, wherever it sits; everything in the
    // changeset and sandbox packages is one or the other. "Live" is every other class. A draft class without its
    // prefix counts as live, so its own references to changeset code fail these rules (docs/ntrloc-package-structure-plan.md §2.6).

    private static final String CHANGESET_PACKAGE = pkg("org.ntrloc.graph.configuration.changeset..");
    private static final String SANDBOX_PACKAGE = pkg("org.ntrloc.graph.configuration.sandbox..");

    private static DescribedPredicate<JavaClass> changesetForms() {
        return form("Changeset", CHANGESET_PACKAGE).as("changeset forms (Changeset… classes, and the changeset package)");
    }

    private static DescribedPredicate<JavaClass> sandboxForms() {
        return form("Sandbox", SANDBOX_PACKAGE).as("sandbox forms (Sandbox… classes, and the sandbox package)");
    }

    private static DescribedPredicate<JavaClass> draftsAndSandboxes() {
        return changesetForms().or(sandboxForms()).as("changeset and sandbox forms");
    }

    private static DescribedPredicate<JavaClass> form(String prefix, String pkg) {
        return resideInAPackage(pkg).or(DescribedPredicate.describe(prefix + "…", c -> topLevelName(c).startsWith(prefix)));
    }

    private static String topLevelName(JavaClass c) {
        String name = (c.isArray() ? c.getBaseComponentType() : c).getName();
        name = name.substring(name.lastIndexOf('.') + 1);
        int nested = name.indexOf('$');
        return nested < 0 ? name : name.substring(0, nested);
    }

    // §9.3: the live path has no changeset or sandbox code in it. Live never consults, waits on or pushes to them.
    @ArchTest
    static final ArchRule theLivePathNeverRefersToChangesetsOrSandboxes = noClasses()
            .that(not(draftsAndSandboxes()))
            .should().dependOnClassesThat(draftsAndSandboxes())
            .because("live is never touched by changesets or sandboxes; they compare themselves with live");

    // A sandbox shows a changeset; a changeset knows nothing of the sandboxes it's shown in.
    @ArchTest
    static final ArchRule changesetsDontKnowSandboxes = noClasses()
            .that(changesetForms().and(not(sandboxForms())))
            .should().dependOnClassesThat(sandboxForms())
            .because("a changeset is inert until applied, whether or not a sandbox shows it");

    // Notes §13.1: a changeset learns what live did only by comparing itself with live, never by listening, so
    // it can't hold up or break live's events. Its cluster topics come only through ChangesetTopics, which names
    // them all under "changeset."; sandboxes use none.
    @ArchTest
    static final ArchRule changesetCodeReachesTheClusterOnlyThroughChangesetTopics = noClasses()
            .that(draftsAndSandboxes())
            .and().doNotBelongToAnyOf(ChangesetTopics.class)
            .should().dependOnClassesThat().belongToAnyOf(ClusterService.class)
            .orShould().dependOnClassesThat().resideInAPackage("com.hazelcast..")
            .because("changesets and sandboxes may use only their own cluster topics, never live's (notes §13.1)");

    @ArchTest
    static final ArchRule changesetsAndSandboxesNeverListenToEvents = noMethods()
            .that().areDeclaredInClassesThat(draftsAndSandboxes())
            .should().beMetaAnnotatedWith(EventListener.class)
            .because("a changeset compares itself with live; it never listens for live's events (notes §13.1)");

    @ArchTest
    static final ArchRule changesetAndSandboxClassesAreNotEventListeners = noClasses()
            .that(draftsAndSandboxes())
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
            new SingleWriter(LiveChangeAcknowledgementStore.class, ChangesetService.class),
            new SingleWriter(ChangesetGroupStore.class, ChangesetUserService.class),
            new SingleWriter(SandboxStoreWriter.class, SandboxService.class),
            new SingleWriter(org.ntrloc.graph.configuration.access.role.ChangesetRoleStoreWriter.class, org.ntrloc.graph.configuration.access.role.ChangesetRoleService.class),
            new SingleWriter(org.ntrloc.graph.configuration.access.category.ChangesetCategoryStoreWriter.class, org.ntrloc.graph.configuration.access.category.ChangesetCategoryService.class),
            new SingleWriter(org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelineStoreWriter.class, org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelineService.class),
            new SingleWriter(org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStoreWriter.class,
                    org.ntrloc.graph.configuration.access.pipeline.PipelineService.class),
            new SingleWriter(org.ntrloc.graph.configuration.access.category.SandboxCategoryStore.class, org.ntrloc.graph.configuration.access.category.SandboxCategories.class),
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
    private static final List<Class<?>> TRANSACTION_FREE_STORES = List.of(GrantStore.class, CategoryStore.class, RoleStore.class, ChangesetStore.class, LiveChangeAcknowledgementStore.class,
            ChangesetGroupStore.class, SandboxStore.class, org.ntrloc.graph.configuration.access.role.ChangesetRoleStore.class,
            org.ntrloc.graph.configuration.access.category.SandboxCategoryStore.class, org.ntrloc.graph.security.secret.SecretStore.class);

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

    // Plan §3.2: a kind's root (its store, and the executor that runs a resolved query against it) sits below the
    // projections and mutations over it, and never uses them.
    @ArchTest
    static final ArchRule theItemRegisterDoesntUseItsProjectionsOrMutations = noClasses()
            .that().resideInAPackage("org.ntrloc.graph.inventory.item")
            .should().dependOnClassesThat().resideInAnyPackage(pkg("org.ntrloc.graph.inventory.item.projection.."),
                    pkg("org.ntrloc.graph.inventory.item.mutation.."))
            .because("projections and mutations sit above the register (docs/ntrloc-package-structure-plan.md §3.2)");

    @ArchTest
    static final ArchRule theBinaryRegisterDoesntUseItsProjections = noClasses()
            .that().resideInAPackage("org.ntrloc.graph.inventory.binary")
            // binary space's interface reads through its projection engine
            .and().doNotBelongToAnyOf(org.ntrloc.graph.inventory.binary.BinaryReadService.class)
            .should().dependOnClassesThat().resideInAPackage(pkg("org.ntrloc.graph.inventory.binary.projection.."))
            .because("projections sit above binary space's register (docs/ntrloc-package-structure-plan.md §3.2)");

    // Binary space's internals are public only so binary.projection can reach them; the rest of the graph goes
    // through BinaryReadService and BinaryWriteService (binary-space plan §4).
    @ArchTest
    static final ArchRule binarySpacesInternalsStayInside = noClasses()
            .that().resideOutsideOfPackage(pkg("org.ntrloc.graph.inventory.binary.."))
            .should().dependOnClassesThat().belongToAnyOf(org.ntrloc.graph.inventory.binary.BinaryStoreReader.class,
                    org.ntrloc.graph.inventory.binary.BinaryQueryExecutor.class, org.ntrloc.graph.inventory.binary.ExplicitBinaryProjection.class,
                    org.ntrloc.graph.inventory.binary.BinaryProjectionRecords.class,
                    org.ntrloc.graph.inventory.binary.projection.BinaryProjectionEngine.class)
            .because("binary space is read through BinaryReadService (docs/ntrloc-binary-space-plan.md §4)");

    // Rationalization §5: a binary's bytes are reached only through BinaryStore, which owns the storage adapter.
    @ArchTest
    static final ArchRule onlyBinaryStoreUsesTheStorageAdapter = noClasses()
            .that().doNotHaveFullyQualifiedName("org.ntrloc.graph.inventory.binary.BinaryStore")
            .and().resideOutsideOfPackage(pkg("org.ntrloc.graph.inventory.binary.storage.."))
            .should().dependOnClassesThat().belongToAnyOf(org.ntrloc.graph.inventory.binary.storage.BinaryStorageAdapter.class)
            .because("only BinaryStore reaches the storage adapter (docs/ntrloc-package-structure-plan.md §2.2)");

    // Peering's configuration and its exchange with other domains use each other's classes, public for that across the
    // package line; the rest of the graph reaches peering only through its face in graph.peering (origins, proxy
    // resolution, the commit hook).
    @ArchTest
    static final ArchRule peeringsInternalsStayInPeering = noClasses()
            .that().resideOutsideOfPackages(pkg("org.ntrloc.graph.peering.."), pkg("org.ntrloc.graph.configuration.peering.."))
            .should().dependOnClassesThat().resideInAnyPackage(pkg("org.ntrloc.graph.peering.exchange.."),
                    pkg("org.ntrloc.graph.configuration.peering.."))
            .because("the rest of the graph reaches peering through its face (docs/ntrloc-package-structure-plan.md §3)");

    // Plan §6.4: the only way to keep a secret is through SecretStore, which alone uses the (package-private) cipher.
    @ArchTest
    static final ArchRule onlySecretStoreUsesTheCipher = noClasses()
            .that().doNotBelongToAnyOf(org.ntrloc.graph.security.secret.SecretStore.class)
            .and().doNotHaveFullyQualifiedName("org.ntrloc.graph.security.secret.SecretCipher")
            .should().dependOnClassesThat().haveFullyQualifiedName("org.ntrloc.graph.security.secret.SecretCipher")
            .because("every secret is kept through SecretStore (docs/ntrloc-package-structure-plan.md §6.4)");

    // ---- Packages (docs/ntrloc-package-structure-plan.md §2.4, §2.6) ----

    private static final String GRAPH = "org.ntrloc.graph";
    private static final Set<String> LAYER_NAMES = Set.of("controller", "service", "store", "repository", "impl");
    private static final int MOST_CHILDREN = 8;
    private static final int DEEPEST_BELOW_GRAPH = 4;

    @ArchTest
    static void packagesHaveTheirShape(JavaClasses classes) {
        Set<String> all = new TreeSet<>();
        for (JavaClass c : classes) {
            for (String p = c.getPackageName(); p.startsWith(GRAPH + "."); p = p.substring(0, p.lastIndexOf('.'))) all.add(p);
        }
        all.add(GRAPH);
        List<String> problems = new ArrayList<>();
        for (String p : all) {
            if (!p.equals(GRAPH)) {
                String belowGraph = p.substring(GRAPH.length() + 1);
                if (belowGraph.split("\\.").length > DEEPEST_BELOW_GRAPH) problems.add(p + " is more than " + DEEPEST_BELOW_GRAPH + " levels below graph");
                if (LAYER_NAMES.contains(p.substring(p.lastIndexOf('.') + 1))) problems.add(p + " is named for a layer");
            }
            long children = all.stream().filter(q -> q.startsWith(p + ".") && q.indexOf('.', p.length() + 1) < 0).count();
            if (children > MOST_CHILDREN) problems.add(p + " has " + children + " child packages");
        }
        assertThat(problems).isEmpty();
    }

    // The shared SQL plumbing every area's stores use; it uses nothing else in the graph.
    @ArchTest
    static final ArchRule sqlUsesNothingElseInTheGraph = noClasses()
            .that().resideInAPackage(pkg("org.ntrloc.graph.sql.."))
            .should().dependOnClassesThat(resideInAPackage("org.ntrloc.graph..").and(not(resideInAPackage("org.ntrloc.graph.sql.."))))
            .because("sql is plumbing every area uses (docs/ntrloc-package-structure-plan.md §3.1)");

    // Everything in the starter is under org.ntrloc.graph.
    @Test
    void everythingInTheStarterIsUnderGraph() {
        JavaClasses starter = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_JARS)
                .importPackages("org.ntrloc");
        assertThat(starter.stream().map(JavaClass::getPackageName)
                .filter(p -> !p.equals("org.ntrloc.graph") && !p.startsWith("org.ntrloc.graph."))
                .distinct()).isEmpty();
    }

    // A rule naming a package that no longer has classes would pass whatever happens.
    @ArchTest
    static void everyPackageARuleNamesHasClasses(JavaClasses classes) {
        assertThat(NAMED_PACKAGES).isNotEmpty();
        for (String named : NAMED_PACKAGES) {
            String p = named.substring(0, named.length() - 2);
            assertThat(classes.stream().anyMatch(c -> c.getPackageName().equals(p) || c.getPackageName().startsWith(p + ".")))
                    .as("a rule names %s, which has no classes", named).isTrue();
        }
    }

    private static com.tngtech.archunit.base.DescribedPredicate<JavaClass> serviceLayer() {
        return resideInAnyPackage(
                pkg("org.ntrloc.graph.configuration.schema.."),
                pkg("org.ntrloc.graph.inventory.binary.."),
                pkg("org.ntrloc.graph.inventory.item.mutation.."),
                pkg("org.ntrloc.graph.inventory.item.projection.."))
                // configuration.schema's own package holds what's shared: its change events and value types
                .and(not(resideInAPackage("org.ntrloc.graph.configuration.schema")))
                // access's stores share their subject's package with its records, so there it's its services and controllers
                .or(resideInAPackage(pkg("org.ntrloc.graph.configuration.access.."))
                        .and(simpleNameEndingWith("Service").or(simpleNameEndingWith("Controller"))))
                .as("service-layer classes (the schema's shared types aside; in access, its services and controllers)");
    }
}
