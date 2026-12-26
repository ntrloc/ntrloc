/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * One category decision pipeline: one start and one end, its carrier blocks, the conditions gates can reach, and its
 * routes. Checked at construction that every gate pin and route resolves; deeper structure is PipelineValidation's.
 * Watches are derived (WatchDerivation).
 *
 * @param id the pipeline
 * @param topLevelSignals the conditions gates can reach
 * @param carrierBlocks its carrier blocks
 * @param start its start
 * @param end its end
 * @param routes its routes
 */
public record Pipeline(
        UUID id,
        List<SignalBlock> topLevelSignals,
        List<CarrierBlock> carrierBlocks,
        Start start,
        End end,
        List<Route> routes
) {

    /** Requires an id, a start and an end, and checks that every gate pin and route resolves. */
    public Pipeline {
        if (id == null) throw new IllegalArgumentException("Pipeline requires an id");
        if (start == null) throw new IllegalArgumentException("Pipeline requires exactly one start");
        if (end == null) throw new IllegalArgumentException("Pipeline requires exactly one end");
        topLevelSignals = topLevelSignals == null ? List.of() : List.copyOf(topLevelSignals);
        carrierBlocks = carrierBlocks == null ? List.of() : List.copyOf(carrierBlocks);
        routes = routes == null ? List.of() : List.copyOf(routes);

        validateSignalPinReferences(carrierBlocks, collectSignalPinIds(topLevelSignals));
        validateRouteReferences(routes, collectCarrierBlockIds(start, end, carrierBlocks));
    }

    private static void validateSignalPinReferences(List<CarrierBlock> carrierBlocks, Set<UUID> signalPinIds) {
        for (CarrierBlock block : carrierBlocks) {
            for (Gate gate : gatesOf(block)) {
                for (UUID pin : gate.conditionOutputPinIds()) {
                    if (!signalPinIds.contains(pin)) {
                        throw new IllegalArgumentException(
                                "Carrier block " + block.id() + " references unknown signal pin " + pin);
                    }
                }
            }
        }
    }

    private static Set<UUID> collectCarrierBlockIds(Start start, End end, List<CarrierBlock> carrierBlocks) {
        Set<UUID> carrierBlockIds = new HashSet<>();
        carrierBlockIds.add(start.id());
        carrierBlockIds.add(end.id());
        for (CarrierBlock block : carrierBlocks) {
            carrierBlockIds.add(block.id());
            if (block instanceof Select s && s.separateOutputs()) {
                for (AddCategories row : s.adds()) {
                    carrierBlockIds.add(row.id());
                }
            }
        }
        return carrierBlockIds;
    }

    private static void validateRouteReferences(List<Route> routes, Set<UUID> carrierBlockIds) {
        for (Route route : routes) {
            if (!carrierBlockIds.contains(route.outputPinId())) {
                throw new IllegalArgumentException(
                        "Route references unknown carrier block " + route.outputPinId());
            }
            for (UUID target : route.inputPinIds()) {
                if (!carrierBlockIds.contains(target)) {
                    throw new IllegalArgumentException(
                            "Route references unknown carrier block " + target);
                }
            }
        }
    }

    /**
     * The outputs that lead nowhere -- Start, a block, or a Select's row with no route onward -- each as words
     * naming it. Whatever leaves such an output is never applied, so a pipeline with any can't be saved; it isn't
     * checked here, as pipelines saved before the rule must still load.
     *
     * @return the outputs, in words
     */
    public List<String> outputsLeadingNowhere() {
        Set<UUID> leading = new HashSet<>();
        routes.stream().filter(r -> !r.inputPinIds().isEmpty()).forEach(r -> leading.add(r.outputPinId()));
        List<String> loose = new ArrayList<>();
        if (!leading.contains(start.id())) loose.add("Start");
        for (CarrierBlock block : carrierBlocks) {
            if (!leading.contains(block.id())) loose.add(kind(block) + " " + block.id());
            if (block instanceof Select s && s.separateOutputs()) {
                for (int i = 0; i < s.adds().size(); i++) {
                    if (!leading.contains(s.adds().get(i).id())) loose.add("row " + (i + 1) + " of Select " + s.id());
                }
            }
        }
        return loose;
    }

    /**
     * The categories the pipeline's blocks add, remove or set.
     *
     * @return the categories
     */
    public Set<UUID> categoryIds() {
        Set<UUID> ids = new HashSet<>();
        for (CarrierBlock block : carrierBlocks) {
            switch (block) {
                case AddCategories b -> ids.addAll(b.categoryIds());
                case RemoveCategories b -> ids.addAll(b.categoryIds());
                case SetCategories b -> ids.addAll(b.categoryIds());
                case Select s -> s.adds().forEach(row -> ids.addAll(row.categoryIds()));
                case Filter _, Start _, End _ -> { }
            }
        }
        return ids;
    }

    private static String kind(CarrierBlock block) {
        return switch (block) {
            case AddCategories _ -> "Add";
            case RemoveCategories _ -> "Remove";
            case SetCategories _ -> "Set";
            case Filter _ -> "Filter";
            case Select _ -> "Select";
            case Start _ -> "Start";
            case End _ -> "End";
        };
    }

    /**
     * Every Gate this block owns -- its own, plus (for Select) each row's own, since a row's gate is just as real a
     * point of contact with the signal domain as any standalone AddCategories' is. Empty for Start/End, which have no
     * Gate at all.
     */
    private static List<Gate> gatesOf(CarrierBlock block) {
        return switch (block) {
            case AddCategories b -> List.of(b.gate());
            case RemoveCategories b -> List.of(b.gate());
            case SetCategories b -> List.of(b.gate());
            case Filter b -> List.of(b.signal());
            case Select s -> {
                List<Gate> gates = new ArrayList<>();
                gates.add(s.gate());
                for (AddCategories row : s.adds()) {
                    gates.add(row.gate());
                }
                yield gates;
            }
            case Start _, End _ -> List.of();
        };
    }

    /**
     * Every pin reachable from these signals: a condition's own id, each condition's id in a group, and any otherwise
     * pin. Predicates have no pins.
     *
     * @param topLevelSignals the conditions gates can reach
     * @return the pins
     */
    public static Set<UUID> collectSignalPinIds(List<SignalBlock> topLevelSignals) {
        Set<UUID> ids = new HashSet<>();
        for (SignalBlock block : topLevelSignals) {
            switch (block) {
                case Condition c -> {
                    ids.add(c.id());
                    if (c.otherwiseId() != null) ids.add(c.otherwiseId());
                }
                case ConditionGroup g -> {
                    g.conditions().forEach(c -> ids.add(c.id()));
                    if (g.otherwiseId() != null) ids.add(g.otherwiseId());
                }
            }
        }
        return ids;
    }
}
