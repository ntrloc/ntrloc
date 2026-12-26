/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.ReadPaths;
import org.ntrloc.graph.configuration.access.lang.ReadPaths.ReadPath;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkUpdateEntry;
import org.ntrloc.graph.inventory.item.RegisterLinkEndpoint;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The items whose pipelines read what a transaction changes on other items or on links: from each changed fact (of an
 * item, or of a link), and each end of a link made or removed, back along the read paths of the pipelines watching it,
 * through each perspective's far end, to the items they start from. Reads the register as it stands -- in prepare(),
 * the preview of the transaction committed.
 */
@Component
class PipelineReach {

    private final PipelineSource pipelineSource;
    private final RegisterStoreReader register;
    private final SchemaService schemaService;

    PipelineReach(PipelineSource pipelineSource, RegisterStoreReader register, SchemaService schemaService) {
        this.pipelineSource = pipelineSource;
        this.register = register;
        this.schemaService = schemaService;
    }

    /**
     * What a transaction changes that a pipeline can read: facts of items and of links, by id, and the ends of the
     * links it makes or removes.
     */
    private record Changes(Map<UUID, Set<UUID>> factsByItem, Map<UUID, Set<UUID>> factsByLink, List<RegisterLinkEndpoint> linkEnds) {}

    /** linkEnds: each end of every link the entries make or remove, as the item and its perspective. */
    Set<UUID> itemsReached(List<LedgerEntry> entries, List<RegisterLinkEndpoint> linkEnds) {
        Changes changes = new Changes(changedFacts(entries), changedLinkFacts(entries), linkEnds);
        Set<UUID> watched = new HashSet<>();
        changes.factsByItem().values().forEach(watched::addAll);
        changes.factsByLink().values().forEach(watched::addAll);
        linkEnds.forEach(end -> watched.add(end.perspectiveId()));
        List<Pipeline> pipelines = pipelineSource.pipelinesWatchingAny(watched);
        if (pipelines.isEmpty()) return Set.of();

        Map<UUID, UUID> farEnd = farEnds();
        Set<UUID> reached = new LinkedHashSet<>();
        for (Pipeline pipeline : pipelines) {
            for (ReadPath path : ReadPaths.derive(pipeline)) {
                if (path.onLink()) reached.addAll(fromLinkFacts(path, changes, farEnd));
                else reached.addAll(fromItemFacts(path, changes, farEnd));
                reached.addAll(fromLinkEnds(path, changes, farEnd));
            }
        }
        return reached;
    }

    /** A changed property of a link on the path's last step: from the item on the link's near end. */
    private Set<UUID> fromLinkFacts(ReadPath path, Changes changes, Map<UUID, UUID> farEnd) {
        List<UUID> steps = path.perspectives();
        UUID last = steps.getLast();
        Set<UUID> reached = new HashSet<>();
        changes.factsByLink().forEach((linkId, facts) -> {
            if (!facts.contains(path.fact())) return;
            register.findLinkEndpoints(linkId).stream().filter(end -> end.perspectiveId().equals(last))
                    .forEach(end -> reached.addAll(back(end.itemId(), steps.subList(0, steps.size() - 1), farEnd)));
        });
        return reached;
    }

    /** A changed fact of an item at the path's end: back from that item to the start. */
    private Set<UUID> fromItemFacts(ReadPath path, Changes changes, Map<UUID, UUID> farEnd) {
        List<UUID> steps = path.perspectives();
        if (steps.isEmpty() || path.fact() == null) return Set.of();
        Set<UUID> reached = new HashSet<>();
        changes.factsByItem().forEach((itemId, facts) -> {
            if (facts.contains(path.fact())) reached.addAll(back(itemId, steps, farEnd));
        });
        return reached;
    }

    /** A link made or removed on the path: the item at that step, and back from it to the start. */
    private Set<UUID> fromLinkEnds(ReadPath path, Changes changes, Map<UUID, UUID> farEnd) {
        List<UUID> steps = path.perspectives();
        Set<UUID> reached = new HashSet<>();
        for (RegisterLinkEndpoint end : changes.linkEnds()) {
            for (int i = 0; i < steps.size(); i++) {
                if (steps.get(i).equals(end.perspectiveId())) reached.addAll(back(end.itemId(), steps.subList(0, i), farEnd));
            }
        }
        return reached;
    }

    /** An existing item's facts the entries change. A new item's links all come with it, as link ends. */
    private static Map<UUID, Set<UUID>> changedFacts(List<LedgerEntry> entries) {
        Map<UUID, Set<UUID>> facts = new HashMap<>();
        for (LedgerEntry entry : entries) {
            if (entry instanceof ItemUpdateEntry e) {
                Set<UUID> changed = facts.computeIfAbsent(e.itemId(), _ -> new HashSet<>());
                changed.addAll(e.properties().keySet());
                changed.addAll(e.stateChanges().keySet());
                changed.addAll(e.stateMachinesEnded());
            }
        }
        facts.values().removeIf(Set::isEmpty);
        return facts;
    }

    /** The link properties the entries change, by link. */
    private static Map<UUID, Set<UUID>> changedLinkFacts(List<LedgerEntry> entries) {
        Map<UUID, Set<UUID>> facts = new HashMap<>();
        for (LedgerEntry entry : entries) {
            if (entry instanceof ItemLinkUpdateEntry e && !e.properties().isEmpty()) {
                facts.computeIfAbsent(e.linkId(), _ -> new HashSet<>()).addAll(e.properties().keySet());
            }
        }
        return facts;
    }

    /** The items {@code steps} lead to {@code itemId} from: back through each step's far end, last step first. */
    private Set<UUID> back(UUID itemId, List<UUID> steps, Map<UUID, UUID> farEnd) {
        Set<UUID> current = Set.of(itemId);
        for (int i = steps.size() - 1; i >= 0 && !current.isEmpty(); i--) {
            UUID far = farEnd.get(steps.get(i));
            if (far == null) return Set.of();
            Set<UUID> previous = new HashSet<>();
            for (UUID item : current) previous.addAll(register.linkedItemIds(item, far));
            current = previous;
        }
        return current;
    }

    /** Each perspective's far end: the link's other perspective, or itself for a symmetric link. */
    private Map<UUID, UUID> farEnds() {
        Map<UUID, List<AdminItemLinkPerspectiveView>> byLink = new HashMap<>();
        schemaService.getAdminSchema().allPerspectives().values().forEach(p -> byLink.computeIfAbsent(p.linkId(), _ -> new java.util.ArrayList<>()).add(p));
        Map<UUID, UUID> far = new HashMap<>();
        byLink.values().forEach(ends -> ends.forEach(p -> {
            if (p.symmetric()) far.put(p.id(), p.id());
            else ends.stream().filter(o -> !o.id().equals(p.id())).findFirst().ifPresent(o -> far.put(p.id(), o.id()));
        }));
        return far;
    }
}
