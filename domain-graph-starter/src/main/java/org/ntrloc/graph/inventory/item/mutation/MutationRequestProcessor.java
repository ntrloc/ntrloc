/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.AbortResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkMutationResult;
import org.ntrloc.graph.inventory.item.mutation.lang.CommitResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkMutationResult;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemMutationResult;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationOperation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationValidationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.StateTransitionRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.ValidationError;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.configuration.access.pipeline.PipelineCategoryDecisionService;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.role.RoleChecks;
import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkEndpoint;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkUpdateEntry;
import org.ntrloc.graph.inventory.item.RegisterLinkEndpoint;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateMachineView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminTransitionView;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Turns a MutationRequest, which names things, into ledger entries, which use ids, and drives them through the
 * coordinator as one unit. The whole request is validated first, collecting every error (permission denials included),
 * so nothing is written unless all of it is valid.
 */
@Component
public class MutationRequestProcessor {

    private static final String PROPERTIES_PATH_SUFFIX = ".properties";
    private static final String ITEM_TYPE_NAME_PATH_SUFFIX = ".itemTypeName";

    private final LedgerRegisterCoordinator coordinator;
    private final RegisterStoreReader registerStore;
    private final SchemaService schemaService;
    private final PropertyValidator propertyValidator;
    private final ItemLinkEndpointResolver linkEndpointResolver;
    private final AccessService accessService;
    private final StateTransitionMutationAdvisor stateTransitionAdvisor;
    private final RoleChecks roleChecks;
    private final PipelineCategoryDecisionService pipelineDecisions;
    private final MutationGuide guide;
    private final ItemCardinality itemCardinality;
    private final PeeringOrigins peeringOrigins;
    private final BinaryLinkMutations binaryLinkMutations;
    private final NoOpMutationFilter noOpFilter;

    /**
     * Creates the processor.
     *
     * @param coordinator writes the ledger and register
     * @param registerStore reads the register
     * @param schemaService reads the schema
     * @param propertyValidator checks values
     * @param linkEndpointResolver resolves link ends
     * @param accessService checks permissions
     * @param stateTransitionAdvisor what a transition involves
     * @param roleChecks what roles allow
     * @param pipelineDecisions decides categories
     * @param guide works out what a request still needs
     * @param itemCardinality judges link counts
     * @param peeringOrigins tells proxies from local items
     * @param binaryLinkMutations resolves item–binary link mutations
     * @param noOpFilter finds the link a create would be already
     */
    public MutationRequestProcessor(LedgerRegisterCoordinator coordinator,
                                     RegisterStoreReader registerStore,
                                     SchemaService schemaService,
                                     PropertyValidator propertyValidator,
                                     ItemLinkEndpointResolver linkEndpointResolver,
                                     AccessService accessService,
                                     StateTransitionMutationAdvisor stateTransitionAdvisor,
                                     RoleChecks roleChecks,
                                     PipelineCategoryDecisionService pipelineDecisions,
                                     MutationGuide guide,
                                     ItemCardinality itemCardinality,
                                     PeeringOrigins peeringOrigins,
                                     BinaryLinkMutations binaryLinkMutations,
                                     NoOpMutationFilter noOpFilter) {
        this.coordinator = coordinator;
        this.registerStore = registerStore;
        this.schemaService = schemaService;
        this.propertyValidator = propertyValidator;
        this.linkEndpointResolver = linkEndpointResolver;
        this.accessService = accessService;
        this.stateTransitionAdvisor = stateTransitionAdvisor;
        this.roleChecks = roleChecks;
        this.pipelineDecisions = pipelineDecisions;
        this.guide = guide;
        this.itemCardinality = itemCardinality;
        this.peeringOrigins = peeringOrigins;
        this.binaryLinkMutations = binaryLinkMutations;
        this.noOpFilter = noOpFilter;
    }

    /**
     * Recalculates an existing item's categories on request: its type's pipelines decide again from the item as
     * it is now, and any change is ledgered like any other (categories only, attributed to the principal).
     * Returns the entry submitted, or empty when nothing changed. The caller decides who may (an admin, for now).
     *
     * @param itemId the item
     * @param principal who it's attributed to
     * @return the entry submitted, or empty
     */
    @Transactional
    @PreAuthorize("#principal != null")
    public Optional<ItemUpdateEntry> recalculateCategories(UUID itemId, NtrlocPrincipal principal) {
        Optional<ItemUpdateEntry> recalculation = pipelineDecisions.recalculation(itemId);
        recalculation.ifPresent(entry -> submit(List.of(entry), principal, true));
        return recalculation;
    }

    /**
     * Runs a mutation request: checked, then prepared, and committed unless it says not to.
     *
     * @param request the request
     * @param principal who is asking
     * @return what it did
     * @throws MutationValidationException when the request is refused
     */
    @Transactional
    @PreAuthorize("#principal != null")
    public MutationResponse process(MutationRequest request, NtrlocPrincipal principal) {
        RequestState state = assemble(request, principal, false);
        if (!state.errors.isEmpty()) {
            throw new MutationValidationException(state.errors);
        }

        UUID transactionId = submit(state.entries, principal, request.commit() == null || request.commit());
        return new MutationResponse(state.itemResults, state.linkResults, state.binaryLinkResults, transactionId);
    }

    /**
     * Everything process() would check, and nothing written: whether the request is ready, and if not, what's still
     * needed to make it so.
     *
     * @param request the request
     * @param principal who is asking
     * @return what it still needs
     */
    // Not read-only: categories are decided in a preview, staged and rolled back.
    @Transactional
    @PreAuthorize("#principal != null")
    public MutationValidationResponse validate(MutationRequest request, NtrlocPrincipal principal) {
        return guide.guide(assemble(request, principal, true), principal);
    }

    // Walks the whole request, resolving and checking everything, into the entries it would write and the
    // errors that stop it.
    // guiding: for validate(), whose guidance reads every decision; a write reads only new items' categories, in a
    // non-admin's role checks, and prepare() decides the rest.
    private RequestState assemble(MutationRequest request, NtrlocPrincipal principal, boolean guiding) {
        RequestState state = new RequestState(principal, guiding);

        List<ItemMutation> items = request.items() == null ? List.of() : request.items();
        List<ItemLinkMutation> links = request.itemLinks() == null ? List.of() : request.itemLinks();

        // Items before links: link endpoint resolution needs new (refId) references already
        // assigned real ids and known types.
        for (int i = 0; i < items.size(); i++) {
            String path = "items[%d]".formatted(i);
            ItemMutation item = items.get(i);
            switch (item) {
                case ItemCreateMutation m -> processItemCreate(m, path, principal, state);
                case ItemUpdateMutation m -> processItemUpdate(m, path, principal, state);
                case ItemDeleteMutation m -> processItemDelete(m, path, principal, state);
            }
        }

        // A create may come before the delete that frees the link it would otherwise be (an upsert of).
        links.stream().filter(ItemLinkDeleteMutation.class::isInstance).map(ItemLinkDeleteMutation.class::cast)
                .map(ItemLinkDeleteMutation::linkId).filter(Objects::nonNull).forEach(state.deletingLinks::add);
        for (int i = 0; i < links.size(); i++) {
            String path = "itemLinks[%d]".formatted(i);
            ItemLinkMutation link = links.get(i);
            switch (link) {
                case ItemLinkCreateMutation m -> processLinkCreate(m, path, principal, state);
                case ItemLinkUpdateMutation m -> processLinkUpdate(m, path, principal, state);
                case ItemLinkDeleteMutation m -> processLinkDelete(m, path, principal, state);
            }
        }

        checkLinkPerspectiveCardinality(state);
        binaryLinkMutations.process(request.binaryLinks() == null ? List.of() : request.binaryLinks(), state);
        if (guiding || (!principal.isAdmin() && !state.newItems.isEmpty())) decideCategories(state, guiding);
        state.grants = accessService.getUserGrants(principal);
        state.farItems = farItems(state);
        checkCreatorRoles(principal, state);
        return state;
    }

    /**
     * The categories each new item's pipelines give it, and those of any existing item the request moves (edited, and
     * with includeReached, reached through a link), decided by the same preview preparing the write runs: what a link
     * to a new item is judged by, and whether the user will still see what they've made or changed.
     */
    private void decideCategories(RequestState state, boolean includeReached) {
        List<LedgerEntry> decided = coordinator.previewCategories(state.entries, state.principal.id(), OffsetDateTime.now(ZoneOffset.UTC),
                includeReached);
        for (LedgerEntry entry : decided) {
            switch (entry) {
                case ItemCreateEntry e -> {
                    Set<UUID> categories = new java.util.HashSet<>();
                    e.initialCategories().forEach(c -> categories.add(c.categoryId()));
                    state.decidedCategories.put(e.itemId(), categories);
                }
                case ItemUpdateEntry e when !e.categoriesAdded().isEmpty() || !e.categoriesRemoved().isEmpty() -> {
                    Set<UUID> before = registerStore.getCategoryIdsForItem(e.itemId());
                    Set<UUID> after = new java.util.HashSet<>(before);
                    e.categoriesRemoved().forEach(c -> after.remove(c.categoryId()));
                    e.categoriesAdded().forEach(c -> after.add(c.categoryId()));
                    state.recategorized.put(e.itemId(), new Recategorized(registerStore.findItemTypeId(e.itemId()).orElse(null), before, after));
                }
                default -> { /* no change in categories */ }
            }
        }
    }

    /**
     * A far item's categories and readability: an existing one's from the register; a new one's as decided above (and
     * it's the creator's own, so not a question of reading).
     */
    private RoleChecks.FarItems farItems(RequestState state) {
        var grants = state.grants;
        NtrlocPrincipal principal = state.principal;
        return new RoleChecks.FarItems() {
            @Override
            public Set<UUID> categoryIds(UUID itemId) {
                Set<UUID> decided = state.decidedCategories.get(itemId);
                return decided != null ? decided : registerStore.getCategoryIdsForItem(itemId);
            }

            @Override
            public boolean readable(UUID itemId) {
                return state.newItems.containsKey(itemId) || grants.mayReadItem(() -> registerStore.getCategoryIdsForItem(itemId));
            }

            @Override
            public boolean createdFromFarSide(UUID farItemId, UUID farPerspectiveId) {
                NewItemInfo far = state.newItems.get(farItemId);
                return far != null && roleChecks.createsLink(principal.id(), principal.groupIds(), far.itemTypeId(), farPerspectiveId);
            }
        };
    }

    /**
     * The one way into the coordinator for item and link changes: prepare, then commit unless the caller asked to
     * confirm later.
     */
    private UUID submit(List<LedgerEntry> entries, NtrlocPrincipal principal, boolean commit) {
        UUID transactionId = UUID.randomUUID();
        UUID commitId = UUID.randomUUID();
        // The actor, and one timestamp for the whole request: the ledger entries' and the register rows' alike.
        UUID actorUserId = principal.id();
        OffsetDateTime createdDate = OffsetDateTime.now(ZoneOffset.UTC);
        // prepare() now durably commits on its own (see LedgerRegisterCoordinatorImpl's
        // REQUIRES_NEW) regardless of which branch runs next -- commit=false intentionally stops
        // here, leaving a genuinely prepared, independently-recoverable transaction for a later
        // confirmCommit() call, not a half-finished one.
        coordinator.prepare(entries, transactionId, actorUserId, principal.impersonatedBy(), createdDate);
        if (commit) {
            coordinator.commit(transactionId, commitId);
        }

        return transactionId;
    }

    /**
     * A transition is a mutation like any other: resolve its targets, check permission first, then ask
     * StateTransitionMutationAdvisor what it involves, and submit. The grant to start the machine or execute the
     * transition covers whatever the transition does.
     *
     * @param request the transition
     * @param principal who is asking
     * @return what it did
     */
    @Transactional
    @PreAuthorize("#principal != null")
    public MutationResponse processTransition(StateTransitionRequest request, NtrlocPrincipal principal) {
        UUID itemId = request.itemId();
        UUID itemTypeId = registerStore.findItemTypeId(itemId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown item: " + itemId));
        Optional<ForeignOrigin> proxyOf = readOnlyItemOrigin(itemId);
        if (proxyOf.isPresent()) {
            throw new MutationValidationException(List.of(new ValidationError("itemId", proxyIsReadOnly(proxyOf.get()))));
        }
        AdminStateMachineView machine = findStateMachine(itemTypeId, request.stateMachineName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown state machine"));
        AdminTransitionView transition = request.isStart()
                ? startTransition(machine)
                : machine.states().stream().flatMap(s -> s.transitions().stream())
                        .filter(t -> t.id().equals(request.transitionId())).findFirst()
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown transition"));

        // A denial is a mutation rejection like any other -- see ApiExceptionHandler.handleMutationValidation.
        var grants = accessService.getUserGrants(principal);
        Supplier<Set<UUID>> categoryIds = () -> registerStore.getCategoryIdsForItem(itemId);
        if (request.isStart() && !grants.mayStartStateMachine(categoryIds, machine.id())) {
            throw new MutationValidationException(List.of(new ValidationError("stateMachine", "Not permitted to start this state machine")));
        }
        if (!request.isStart() && !grants.mayExecuteTransition(categoryIds, transition.id())) {
            throw new MutationValidationException(List.of(new ValidationError("stateMachine", "Not permitted to execute this transition")));
        }

        StateTransitionMutationAdvisor.Advice advice = request.isStart()
                ? stateTransitionAdvisor.adviseStart(itemId, machine, transition)
                : stateTransitionAdvisor.adviseTransition(itemId, itemTypeId, machine, transition);
        StateTransitionMutationAdvisor.Changes changes = switch (advice) {
            case StateTransitionMutationAdvisor.Rejection r -> throw new ResponseStatusException(r.status(), r.reason());
            case StateTransitionMutationAdvisor.Changes c -> c;
        };

        UUID transactionId = submit(List.of(new ItemUpdateEntry(itemId, Map.of(), changes.stateChanges(), changes.stateMachinesEnded(),
                Set.of(), Set.of())), principal, true);
        return new MutationResponse(List.of(new ItemMutationResult(null, itemId, MutationOperation.UPDATE)), List.of(), List.of(), transactionId);
    }

    private Optional<AdminStateMachineView> findStateMachine(UUID itemTypeId, String stateMachineName) {
        return schemaService.getAdminSchema().items().stream()
                .filter(i -> i.id().equals(itemTypeId)).findFirst()
                .map(AdminItemDefinitionView::stateMachines).orElse(List.of()).stream()
                .filter(m -> m.name().equals(stateMachineName)).findFirst();
    }

    private static AdminTransitionView startTransition(AdminStateMachineView machine) {
        AdminStateView startState = machine.states().stream()
                .filter(s -> "START".equals(s.kind())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "State machine has no START state"));
        return startState.transitions().stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "State machine '" + machine.name() + "' has no start transition"));
    }

    /**
     * Confirms a transaction previously prepared with commit=false. Generates its own commitId -- callers never need to
     * track one themselves, same as the synchronous path in process().
     *
     * @param transactionId the transaction
     * @return the commit
     */
    @Transactional
    public CommitResponse confirmCommit(UUID transactionId) {
        coordinator.commit(transactionId, UUID.randomUUID());
        return new CommitResponse(transactionId);
    }

    /**
     * Discards a transaction previously prepared with commit=false -- its UNCOMMITTED ledger entries and staged
     * register rows are deleted outright, not just marked aborted (see LedgerRegisterCoordinator.abort's own doc
     * comment).
     *
     * @param transactionId the transaction
     * @return the abort
     */
    @Transactional
    public AbortResponse confirmAbort(UUID transactionId) {
        coordinator.abort(transactionId);
        return new AbortResponse(transactionId);
    }

    // Peering (org.ntrloc.graph.peering): a proxy and a lent item type are another domain's. No one writes them through
    // here, ever: proxies come and go only through the journal (ProxyReceiver -> JournalRegisterCoordinator), never the
    // ledger. Links to proxies are this domain's own facts and aren't touched by this. With no peering implementation
    // installed nothing is foreign, so these are always empty.
    private Optional<ForeignOrigin> readOnlyTypeOrigin(UUID itemTypeId) {
        return peeringOrigins.typeOrigin(itemTypeId);
    }

    private Optional<ForeignOrigin> readOnlyItemOrigin(UUID itemId) {
        return peeringOrigins.itemOrigin(itemId);
    }

    /** A link received with copies is its source's, like the copies: it comes and goes only through the journal. */
    private boolean refuseReceivedLink(UUID linkId, String path, List<ValidationError> errors) {
        Optional<ForeignOrigin> origin = peeringOrigins.linkOrigin(linkId);
        origin.ifPresent(o -> errors.add(new ValidationError(path + ".linkId",
                "This link is from source '" + o.source() + "' and can't be changed here")));
        return origin.isPresent();
    }

    private static String proxyIsReadOnly(ForeignOrigin origin) {
        return "This item is a proxy for an item from source '" + origin.source() + "' and can't be changed here";
    }

    private void processItemCreate(ItemCreateMutation m, String path, NtrlocPrincipal principal, RequestState state) {
        List<ValidationError> errors = state.errors;
        Optional<UUID> itemTypeId = findItemTypeIdByName(m.itemTypeName());
        if (itemTypeId.isEmpty()) {
            errors.add(new ValidationError(path + ITEM_TYPE_NAME_PATH_SUFFIX, "Unknown item type: " + m.itemTypeName()));
            return;
        }
        // Permission before anything else about the request: without it nothing else is relevant.
        if (!accessService.getUserGrants(principal).mayCreateItemType(itemTypeId.get())) {
            errors.add(new ValidationError(path + ITEM_TYPE_NAME_PATH_SUFFIX, "Not permitted to create items of type: " + m.itemTypeName()));
            return;
        }
        Optional<ForeignOrigin> lentFrom = readOnlyTypeOrigin(itemTypeId.get());
        if (lentFrom.isPresent()) {
            errors.add(new ValidationError(path + ITEM_TYPE_NAME_PATH_SUFFIX, "Items of type " + m.itemTypeName()
                    + " are lent by another domain (source '" + lentFrom.get().source() + "') and can't be created here"));
            return;
        }
        if (isAbstractItemType(itemTypeId.get())) {
            errors.add(new ValidationError(path + ITEM_TYPE_NAME_PATH_SUFFIX, "Cannot create an instance of abstract item type: " + m.itemTypeName()));
            return;
        }
        UUID itemId = UUID.randomUUID();
        // Tracked regardless of refId -- checkLinkPerspectiveCardinality needs to know this item has
        // no pre-existing links (baseline zero) even when nothing in this request ever references it
        // by refId (e.g. it's simply missing a link its own minCardinality requires).
        state.newItems.put(itemId, new NewItemInfo(path, itemTypeId.get(), m.refId()));
        if (m.refId() != null) {
            state.refIdToItemId.put(m.refId(), itemId);
            state.refIdToItemTypeId.put(m.refId(), itemTypeId.get());
        }
        Map<UUID, Object> properties = propertyValidator.resolveItemPropertyIds(itemTypeId.get(), m.properties(), path + PROPERTIES_PATH_SUFFIX, errors);
        state.newItemProperties.put(itemId, properties);
        // Create only, never update -- see PropertyValidator.checkRequiredItemProperties' comment on why an
        // update's partial-diff payload can't be checked the same way.
        propertyValidator.checkRequiredItemProperties(itemTypeId.get(), m.properties(), path + PROPERTIES_PATH_SUFFIX, errors);
        state.entries.add(new ItemCreateEntry(itemId, itemTypeId.get(), properties, Map.of(), Set.of()));
        state.itemResults.add(new ItemMutationResult(m.refId(), itemId, MutationOperation.CREATE));
    }

    private void processItemUpdate(ItemUpdateMutation m, String path, NtrlocPrincipal principal, RequestState state) {
        List<ValidationError> errors = state.errors;
        Optional<UUID> itemTypeId = registerStore.findItemTypeId(m.itemId());
        if (itemTypeId.isEmpty()) {
            errors.add(new ValidationError(path + ".itemId", "Unknown item: " + m.itemId()));
            return;
        }
        Optional<ForeignOrigin> proxyOf = readOnlyItemOrigin(m.itemId());
        if (proxyOf.isPresent()) {
            errors.add(new ValidationError(path + ".itemId", proxyIsReadOnly(proxyOf.get())));
            return;
        }
        Map<UUID, String> paths = new HashMap<>();
        Map<UUID, Object> properties = propertyValidator.resolveItemUpdatePropertyIds(itemTypeId.get(), m.properties(), path + PROPERTIES_PATH_SUFFIX,
                errors, paths);
        // One editor role over one of the item's categories must include the whole edit, values and all. What a create
        // may set is its creator role's to say (checkCreatorRoles).
        if (!principal.isAdmin()) {
            var outcome = roleChecks.checkItemEdit(principal.id(), principal.groupIds(), itemTypeId.get(),
                    registerStore.getCategoryIdsForItem(m.itemId()), properties);
            if (!outcome.allowed()) {
                errors.add(new ValidationError(path + PROPERTIES_PATH_SUFFIX, "Not permitted to make this edit: " + String.join("; ", outcome.reasons())));
            }
        }
        propertyValidator.checkItemWrite(m.itemId(), properties, paths, path + PROPERTIES_PATH_SUFFIX, errors);
        state.entries.add(new ItemUpdateEntry(m.itemId(), properties, Map.of(), Set.of(), Set.of(), Set.of()));
        state.itemResults.add(new ItemMutationResult(null, m.itemId(), MutationOperation.UPDATE));
        state.edits.put(m.itemId(), new EditInfo(path, itemTypeId.get(), properties, registerStore.getCategoryIdsForItem(m.itemId())));
    }

    private void processItemDelete(ItemDeleteMutation m, String path, NtrlocPrincipal principal, RequestState state) {
        Optional<ForeignOrigin> proxyOf = readOnlyItemOrigin(m.itemId());
        if (proxyOf.isPresent()) {
            state.errors.add(new ValidationError(path, proxyIsReadOnly(proxyOf.get())));
            return;
        }
        if (!canDeleteItem(principal, m.itemId())) {
            state.errors.add(new ValidationError(path, "Not permitted to delete this item"));
            return;
        }
        // Every link the item is party to goes with it (ItemDeleteCascadeExpander writes a ledger entry for each), so
        // each counts against both ends' link totals: an item on the other end left below its minimum blocks the
        // delete, unless the same request deletes or relinks it.
        state.deletedItems.add(m.itemId());
        for (var linked : registerStore.findLinksForItem(m.itemId())) {
            if (!state.removedLinks.add(linked.linkId())) continue;
            for (RegisterLinkEndpoint endpoint : registerStore.findLinkEndpoints(linked.linkId())) {
                state.recordLinkDelta(endpoint.itemId(), endpoint.perspectiveId(), path, -1);
            }
        }
        state.entries.add(new ItemDeleteEntry(m.itemId()));
        state.itemResults.add(new ItemMutationResult(null, m.itemId(), MutationOperation.DELETE));
    }

    private boolean canDeleteItem(NtrlocPrincipal principal, UUID itemId) {
        if (principal.isAdmin()) return true;
        return accessService.getUserGrants(principal).mayDeleteItem(() -> registerStore.getCategoryIdsForItem(itemId));
    }

    private void processLinkCreate(ItemLinkCreateMutation m, String path, NtrlocPrincipal principal, RequestState state) {
        List<ValidationError> errors = state.errors;
        Optional<ItemLinkEndpointResolver.ResolvedLink> resolved =
                linkEndpointResolver.resolve(m, path, state.refIdToItemId, state.refIdToItemTypeId, errors);
        if (resolved.isEmpty()) return;

        UUID linkId = UUID.randomUUID();
        UUID linkTypeId = resolved.get().linkTypeId();
        ItemLinkEndpoint endpointA = resolved.get().first();
        ItemLinkEndpoint endpointB = resolved.get().second();
        Map<UUID, Object> properties = propertyValidator.resolveLinkPropertyIds(linkTypeId, m.properties(), path + PROPERTIES_PATH_SUFFIX, errors);
        boolean aIsNew = state.newItems.containsKey(endpointA.itemId());
        boolean bIsNew = state.newItems.containsKey(endpointB.itemId());
        if (!aIsNew && !bIsNew) {
            Set<UUID> gone = new HashSet<>(state.removedLinks);
            gone.addAll(state.deletingLinks);
            Optional<UUID> existing = noOpFilter.existingItemLink(endpointA, endpointB, gone);
            if (existing.isPresent()) {
                upsertLink(existing.get(), linkTypeId, endpointA, endpointB, properties, path, principal, state);
                return;
            }
        }
        if (aIsNew || bIsNew) {
            // A link created with a new item is part of that item's proposal: the creator role it's created under
            // decides it, link properties included.
            if (aIsNew) state.proposedLink(endpointA, endpointB, bIsNew, linkTypeId, properties);
            if (bIsNew) state.proposedLink(endpointB, endpointA, aIsNew, linkTypeId, properties);
        } else if (!linkChangeAllowed(principal, new LinkChangeRequest(RoleChecks.LinkChange.ADD, endpointA.itemId(), endpointA.perspectiveId(),
                endpointB.itemId(), endpointB.perspectiveId(), linkTypeId, properties), path, "create this link", errors)) {
            return;
        }
        state.recordLinkDelta(endpointA.itemId(), endpointA.perspectiveId(), path, +1);
        state.recordLinkDelta(endpointB.itemId(), endpointB.perspectiveId(), path, +1);
        propertyValidator.checkRequiredLinkProperties(linkTypeId, m.properties(), path + PROPERTIES_PATH_SUFFIX, errors);
        state.entries.add(new ItemLinkCreateEntry(linkId, linkTypeId, endpointA, endpointB, properties));
        state.linkResults.add(new ItemLinkMutationResult(linkId, MutationOperation.CREATE));
    }

    /**
     * Creating a link that's already there is an upsert: that link takes the create's properties, the link count is
     * unchanged, and the create is reported as made, with that link's id.
     */
    private void upsertLink(UUID linkId, UUID linkTypeId, ItemLinkEndpoint endpointA, ItemLinkEndpoint endpointB, Map<UUID, Object> properties,
                            String path, NtrlocPrincipal principal, RequestState state) {
        if (!properties.isEmpty() && !linkChangeAllowed(principal, new LinkChangeRequest(RoleChecks.LinkChange.UPDATE, endpointA.itemId(),
                endpointA.perspectiveId(), endpointB.itemId(), endpointB.perspectiveId(), linkTypeId, properties), path, "change this link",
                state.errors)) {
            return;
        }
        state.entries.add(new ItemLinkUpdateEntry(linkId, properties));
        state.linkResults.add(new ItemLinkMutationResult(linkId, MutationOperation.CREATE));
    }

    private void processLinkUpdate(ItemLinkUpdateMutation m, String path, NtrlocPrincipal principal, RequestState state) {
        List<ValidationError> errors = state.errors;
        if (refuseReceivedLink(m.linkId(), path, errors)) return;
        Optional<UUID> linkTypeId = registerStore.findLinkTypeId(m.linkId());
        if (linkTypeId.isEmpty()) {
            errors.add(new ValidationError(path + ".linkId", "Unknown link: " + m.linkId()));
            return;
        }
        List<RegisterLinkEndpoint> endpoints = registerStore.findLinkEndpoints(m.linkId());
        Map<UUID, String> paths = new HashMap<>();
        Map<UUID, Object> properties = propertyValidator.resolveLinkUpdatePropertyIds(linkTypeId.get(), m.properties(), path + PROPERTIES_PATH_SUFFIX,
                errors, paths);
        if (!properties.isEmpty() && endpoints.size() == 2) {
            linkChangeAllowed(principal, new LinkChangeRequest(RoleChecks.LinkChange.UPDATE, endpoints.get(0).itemId(), endpoints.get(0).perspectiveId(),
                    endpoints.get(1).itemId(), endpoints.get(1).perspectiveId(), linkTypeId.get(), properties), path, "change this link", errors);
        }
        propertyValidator.checkLinkWrite(m.linkId(), properties, paths, path + PROPERTIES_PATH_SUFFIX, errors);
        state.entries.add(new ItemLinkUpdateEntry(m.linkId(), properties));
        state.linkResults.add(new ItemLinkMutationResult(m.linkId(), MutationOperation.UPDATE));
    }

    /**
     * An update never changes endpoints (see stageLinkUpdate's own comment), so unlike create/delete there
     * is no perspective-cardinality delta to record here.
     */
    private void processLinkDelete(ItemLinkDeleteMutation m, String path, NtrlocPrincipal principal, RequestState state) {
        if (refuseReceivedLink(m.linkId(), path, state.errors)) return;
        List<RegisterLinkEndpoint> endpoints = registerStore.findLinkEndpoints(m.linkId());
        Optional<UUID> linkTypeId = registerStore.findLinkTypeId(m.linkId());
        if (endpoints.size() == 2 && linkTypeId.isPresent()
                && !linkChangeAllowed(principal, new LinkChangeRequest(RoleChecks.LinkChange.REMOVE, endpoints.get(0).itemId(),
                        endpoints.get(0).perspectiveId(), endpoints.get(1).itemId(), endpoints.get(1).perspectiveId(), linkTypeId.get(), Map.of()),
                        path, "delete this link", state.errors)) {
            return;
        }
        if (state.removedLinks.add(m.linkId())) {
            for (RegisterLinkEndpoint endpoint : endpoints) {
                state.recordLinkDelta(endpoint.itemId(), endpoint.perspectiveId(), path, -1);
            }
        }
        state.entries.add(new ItemLinkDeleteEntry(m.linkId()));
        state.linkResults.add(new ItemLinkMutationResult(m.linkId(), MutationOperation.DELETE));
    }

    /** A change to a link between two existing items, each end an item and its perspective. */
    private record LinkChangeRequest(RoleChecks.LinkChange change, UUID itemA, UUID perspectiveA, UUID itemB, UUID perspectiveB,
                                     UUID linkTypeId, Map<UUID, Object> properties) {}

    /**
     * A link between existing items is changed under a role on either end's type; admins aren't limited by roles. Adds
     * the refusal, with its reasons, to errors.
     */
    private boolean linkChangeAllowed(NtrlocPrincipal principal, LinkChangeRequest request, String path, String what,
                                      List<ValidationError> errors) {
        if (principal.isAdmin()) return true;
        var grants = accessService.getUserGrants(principal);
        UUID itemA = request.itemA();
        Set<UUID> categoriesA = registerStore.getCategoryIdsForItem(itemA);
        Set<UUID> categoriesB = registerStore.getCategoryIdsForItem(request.itemB());
        var a = new RoleChecks.LinkEnd(itemA, registerStore.findItemTypeId(itemA).orElse(null), request.perspectiveA(), categoriesA);
        var b = new RoleChecks.LinkEnd(request.itemB(), registerStore.findItemTypeId(request.itemB()).orElse(null), request.perspectiveB(), categoriesB);
        var proposed = new RoleChecks.ProposedLinkChange(request.change(), a, b, request.linkTypeId(), request.properties());
        var outcome = roleChecks.checkLinkChange(principal.id(), principal.groupIds(), proposed,
                item -> grants.mayReadItem(() -> item.equals(itemA) ? categoriesA : categoriesB));
        if (outcome.allowed()) return true;
        errors.add(new ValidationError(path, "Not permitted to " + what + ": " + String.join("; ", outcome.reasons())));
        return false;
    }

    /**
     * Each new item must be allowed, whole, by one of the principal's creator roles: its properties and the links it's
     * created with. Admins aren't limited by roles.
     */
    private void checkCreatorRoles(NtrlocPrincipal principal, RequestState state) {
        if (principal.isAdmin() || state.newItems.isEmpty()) return;
        state.newItems.forEach((itemId, info) -> {
            var outcome = roleChecks.check(principal.id(), principal.groupIds(), state.proposal(itemId), state.farItems);
            if (!outcome.allowed()) {
                state.errors.add(new ValidationError(info.path(), "Not permitted to create this item: " + String.join("; ", outcome.reasons())));
            }
        });
    }

    record LinkPerspectiveKey(UUID itemId, UUID perspectiveId) {}

    /**
     * What process() accumulates over one request. Cardinality is judged at the end, from each perspective's net
     * change: a new item's minimum can be met by links elsewhere in the request.
     */
    static final class RequestState {
        final List<ValidationError> errors = new ArrayList<>();
        final Map<String, UUID> refIdToItemId = new HashMap<>();
        final Map<String, UUID> refIdToItemTypeId = new HashMap<>();
        final List<LedgerEntry> entries = new ArrayList<>();
        final List<ItemMutationResult> itemResults = new ArrayList<>();
        final List<ItemLinkMutationResult> linkResults = new ArrayList<>();
        final List<BinaryLinkMutationResult> binaryLinkResults = new ArrayList<>();
        final Map<UUID, List<RoleChecks.ProposedBinaryLink>> newItemBinaryLinks = new HashMap<>();
        final Map<BinaryLinkMutations.Holding, Integer> binaryLinkDelta = new HashMap<>();
        final Map<BinaryLinkMutations.Holding, String> binaryLinkPaths = new HashMap<>();
        final Set<UUID> removedBinaryLinks = new java.util.HashSet<>();
        final Map<UUID, NewItemInfo> newItems = new HashMap<>();
        final Map<LinkPerspectiveKey, Integer> perspectiveDelta = new HashMap<>();
        final Map<LinkPerspectiveKey, String> lastLinkMutationPath = new HashMap<>();
        final Set<UUID> deletedItems = new java.util.HashSet<>();
        final Set<UUID> removedLinks = new java.util.HashSet<>();
        // Item links and binary links the request deletes, wherever in it: a create of one isn't an upsert of it.
        final Set<UUID> deletingLinks = new java.util.HashSet<>();
        final Set<UUID> deletingBinaryLinks = new java.util.HashSet<>();
        final Map<UUID, Map<UUID, Object>> newItemProperties = new HashMap<>();
        final Map<UUID, List<RoleChecks.ProposedLink>> newItemLinks = new HashMap<>();
        final Map<UUID, Set<UUID>> decidedCategories = new HashMap<>();
        final Map<UUID, Recategorized> recategorized = new HashMap<>();
        final Map<UUID, EditInfo> edits = new java.util.LinkedHashMap<>();
        final List<Shortfall> shortfalls = new ArrayList<>();
        final NtrlocPrincipal principal;
        // Only checking (validate()): what's yet to exist, such as a file not yet uploaded, counts but isn't written.
        final boolean checking;
        UserGrantsView grants;
        RoleChecks.FarItems farItems;

        RequestState(NtrlocPrincipal principal, boolean checking) {
            this.principal = principal;
            this.checking = checking;
        }

        RoleChecks.Proposal proposal(UUID newItemId) {
            return new RoleChecks.Proposal(newItems.get(newItemId).itemTypeId(), newItemProperties.getOrDefault(newItemId, Map.of()),
                    newItemLinks.getOrDefault(newItemId, List.of()), newItemBinaryLinks.getOrDefault(newItemId, List.of()));
        }

        void recordBinaryLinkDelta(BinaryLinkMutations.Holding holding, String path, int change) {
            binaryLinkDelta.merge(holding, change, Integer::sum);
            binaryLinkPaths.put(holding, path);
        }

        int linkCount(UUID itemId, UUID perspectiveId) {
            return perspectiveDelta.getOrDefault(new LinkPerspectiveKey(itemId, perspectiveId), 0);
        }

        void proposedLink(ItemLinkEndpoint newSide, ItemLinkEndpoint farSide, boolean farIsNew, UUID linkTypeId, Map<UUID, Object> properties) {
            newItemLinks.computeIfAbsent(newSide.itemId(), k -> new ArrayList<>()).add(new RoleChecks.ProposedLink(
                    newSide.perspectiveId(), linkTypeId, farSide.itemId(), farIsNew, farSide.perspectiveId(), properties));
        }

        void recordLinkDelta(UUID itemId, UUID perspectiveId, String path, int change) {
            LinkPerspectiveKey key = new LinkPerspectiveKey(itemId, perspectiveId);
            perspectiveDelta.merge(key, change, Integer::sum);
            lastLinkMutationPath.put(key, path);
        }
    }

    /**
     * Where checkLinkPerspectiveCardinality learns a new item's own type from, to enumerate its perspectives in the
     * second pass below -- see that method's own comment.
     */
    record NewItemInfo(String path, UUID itemTypeId, @org.springframework.lang.Nullable String refId) {}

    /** An existing item's edit: where it is in the request, its type, the property changes, and its categories now. */
    record EditInfo(String path, UUID itemTypeId, Map<UUID, Object> properties, Set<UUID> categoryIds) {}

    /**
     * An existing item the request leaves with fewer links through a list than the schema requires (a delete of an item
     * it links to, say): its type and categories, the count it's left with, and the error that says so.
     */
    record Shortfall(UUID itemId, UUID itemTypeId, Set<UUID> categoryIds, UUID perspectiveId, int count, int min, ValidationError error) {}

    /** An existing item's categories before and after the request, where it changes them. */
    record Recategorized(@org.springframework.lang.Nullable UUID itemTypeId, Set<UUID> before, Set<UUID> after) {}

    /** Judges each touched perspective's cardinality, then each new item's perspectives that nothing touched. */
    private void checkLinkPerspectiveCardinality(RequestState state) {
        checkTouchedPerspectives(state);
        checkNewItemsUntouchedPerspectives(state);
    }

    private void checkTouchedPerspectives(RequestState state) {
        Map<UUID, NewItemInfo> newItems = state.newItems;
        // A net-zero delta (one add and one remove on the same perspective) changes no count, so isn't judged. An
        // existing item's count is judged by its own cardinality revision, with the latest maximum as a ratchet.
        state.perspectiveDelta.forEach((key, change) -> {
            // An item deleted in this request has no links left to count.
            if (change == 0 || state.deletedItems.contains(key.itemId())) return;
            // A removed link type's perspectives have no limits left to judge.
            PerspectiveLookup perspective = findPerspectiveById(key.perspectiveId()).orElse(null);
            if (perspective == null) return;
            NewItemInfo newItem = newItems.get(key.itemId());
            if (newItem != null) {
                reportCardinalityViolation(perspective, change, newItem.path() + ".links." + perspective.name(), state.errors);
                return;
            }
            int existing = registerStore.countLinksForPerspective(key.itemId(), key.perspectiveId());
            int count = existing + change;
            String path = state.lastLinkMutationPath.get(key);
            itemCardinality.judgeChange(key.itemId(), key.perspectiveId(), existing, count).ifPresent(refusal -> {
                ValidationError error = cardinalityError(perspective.name(), refusal.belowMinimum(), refusal.limit(), count, path);
                state.errors.add(error);
                if (refusal.belowMinimum()) {
                    registerStore.findItemTypeId(key.itemId()).ifPresent(typeId -> state.shortfalls.add(new Shortfall(key.itemId(), typeId,
                            registerStore.getCategoryIdsForItem(key.itemId()), key.perspectiveId(), count, refusal.limit(), error)));
                }
            });
        });
    }

    private void checkNewItemsUntouchedPerspectives(RequestState state) {
        Map<LinkPerspectiveKey, Integer> perspectiveDelta = state.perspectiveDelta;
        List<ValidationError> errors = state.errors;
        state.newItems.forEach((itemId, info) -> {
            for (PerspectiveLookup perspective : perspectivesFor(info.itemTypeId())) {
                boolean required = perspective.view().minCardinality() > 0;
                if (required && !perspectiveDelta.containsKey(new LinkPerspectiveKey(itemId, perspective.view().id()))) {
                    reportCardinalityViolation(perspective, 0, info.path() + ".links." + perspective.name(), errors);
                }
            }
        });
    }

    /**
     * A new item's count, judged by the perspective's latest limits (its current definition): creates target the
     * latest.
     */
    private void reportCardinalityViolation(PerspectiveLookup perspective, int finalCount, String path, List<ValidationError> errors) {
        if (finalCount < perspective.view().minCardinality()) {
            errors.add(cardinalityError(perspective.name(), true, perspective.view().minCardinality(), finalCount, path));
        }
        if (perspective.view().maxCardinality() != null && finalCount > perspective.view().maxCardinality()) {
            errors.add(cardinalityError(perspective.name(), false, perspective.view().maxCardinality(), finalCount, path));
        }
    }

    private static ValidationError cardinalityError(String perspectiveName, boolean belowMinimum, int limit, int count, String path) {
        return new ValidationError(path, "Perspective '" + perspectiveName + (belowMinimum ? "' requires a minimum of " : "' allows a maximum of ")
                + limit + " link(s), but found " + count);
    }

    // A perspective's name lives only as its own key in AdminItemDefinitionView.links() (a
    // Map<String, List<AdminItemLinkPerspectiveView>>), not as a field on the view itself -- unlike
    // a property, which carries its own name directly -- so this has to keep the two paired together
    // while it searches, the same way resolveEndpoint's own perspective lookup stays scoped by name.
    private record PerspectiveLookup(String name, AdminItemLinkPerspectiveView view) {}

    private Optional<PerspectiveLookup> findPerspectiveById(UUID perspectiveId) {
        return schemaService.getAdminSchema().items().stream()
                .flatMap(item -> perspectivesFor(item.id()).stream())
                .filter(pl -> pl.view().id().equals(perspectiveId))
                .findFirst();
    }

    private List<PerspectiveLookup> perspectivesFor(UUID itemTypeId) {
        Map<String, List<AdminItemLinkPerspectiveView>> links = schemaService.getAdminSchema().items().stream()
                .filter(item -> item.id().equals(itemTypeId))
                .findFirst()
                .map(AdminItemDefinitionView::links)
                .orElse(null);
        if (links == null) return List.of();
        return links.entrySet().stream()
                .flatMap(e -> e.getValue().stream().map(v -> new PerspectiveLookup(e.getKey(), v)))
                .toList();
    }

    /**
     * Mirrors ItemReadService.resolveItemTypeId -- the one existing name->id precedent in this codebase, on the read
     * side.
     */
    private Optional<UUID> findItemTypeIdByName(String itemTypeName) {
        return schemaService.getAdminSchema().items().stream()
                .filter(item -> item.name().equals(itemTypeName))
                .map(item -> item.id())
                .findFirst();
    }

    // An abstract item type exists only to be extended -- items must be created as one of its
    // concrete subtypes instead. Checked here, not in SchemaMutationValidation, since this is an
    // item-instance write-path concern, not a schema-mutation one (see this class's ValidationError
    // convention vs. that class's IllegalArgumentException one).
    private boolean isAbstractItemType(UUID itemTypeId) {
        return schemaService.getAdminSchema().items().stream()
                .filter(item -> item.id().equals(itemTypeId))
                .findFirst()
                .map(AdminItemDefinitionView::abstractType)
                .orElse(false);
    }
}
