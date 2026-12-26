/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.CarrierBlock;
import org.ntrloc.graph.configuration.access.lang.End;
import org.ntrloc.graph.configuration.access.lang.Filter;
import org.ntrloc.graph.configuration.access.lang.Gate;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.RemoveCategories;
import org.ntrloc.graph.configuration.access.lang.Route;
import org.ntrloc.graph.configuration.access.lang.Select;
import org.ntrloc.graph.configuration.access.lang.SetCategories;
import org.ntrloc.graph.configuration.access.lang.Start;
import org.ntrloc.graph.configuration.access.lang.FactResolver;
import org.ntrloc.graph.configuration.access.lang.SignalBlock;
import org.ntrloc.graph.configuration.access.lang.SignalEvaluator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Walks a pipeline from Start to End: each block's gate is evaluated, and its transform applied to the carrier passing
 * through; carriers meeting at a block merge. End's union is the item's categories.
 */
public final class PipelineEvaluator {

    private PipelineEvaluator() {
    }

    /**
     * The categories a pipeline decides, with no resolver: one needing a read beyond the item throws
     * UnsupportedOperationException.
     *
     * @param pipeline the pipeline
     * @param selfProperties the item's properties
     * @param selfId the item
     * @return the categories
     */
    public static Set<UUID> evaluate(Pipeline pipeline, Map<UUID, Object> selfProperties, UUID selfId) {
        return evaluate(pipeline, selfProperties, selfId, FactResolver.unsupported());
    }

    /**
     * The categories a pipeline decides for an item.
     *
     * @param pipeline the pipeline
     * @param selfProperties the item's properties
     * @param selfId the item
     * @param facts the facts
     * @return the categories
     */
    public static Set<UUID> evaluate(Pipeline pipeline, Map<UUID, Object> selfProperties, UUID selfId, FactResolver facts) {
        return new Evaluation(pipeline, selfProperties, selfId, facts).carrierOut(pipeline.end().id());
    }

    /**
     * One walk of one pipeline for one item. Results are cached per block, so a block feeding several others is
     * evaluated once.
     */
    private static final class Evaluation {

        private final Map<UUID, CarrierBlock> blocksById = new HashMap<>();
        private final Map<UUID, Select> selectOwningRow = new HashMap<>();
        private final Map<UUID, List<UUID>> incomingByTarget = new HashMap<>();
        private final List<SignalBlock> topLevelSignals;
        private final Map<UUID, Object> selfProperties;
        private final UUID selfId;
        private final FactResolver facts;
        private final Map<UUID, Set<UUID>> cache = new HashMap<>();
        private final Set<UUID> inProgress = new HashSet<>();

        Evaluation(Pipeline pipeline, Map<UUID, Object> selfProperties, UUID selfId, FactResolver facts) {
            this.topLevelSignals = pipeline.topLevelSignals();
            this.selfProperties = selfProperties;
            this.selfId = selfId;
            this.facts = facts;

            blocksById.put(pipeline.start().id(), pipeline.start());
            blocksById.put(pipeline.end().id(), pipeline.end());
            // A Select's rows aren't top-level blocks, but each row is still a carrier pin that others
            // can route from. A row's carrierIn is whatever fed its Select, so each row maps back to it.
            for (CarrierBlock block : pipeline.carrierBlocks()) {
                blocksById.put(block.id(), block);
                if (block instanceof Select s) {
                    for (AddCategories row : s.adds()) {
                        blocksById.put(row.id(), row);
                        selectOwningRow.put(row.id(), s);
                    }
                }
            }

            for (Route route : pipeline.routes()) {
                for (UUID target : route.inputPinIds()) {
                    incomingByTarget.computeIfAbsent(target, k -> new ArrayList<>()).add(route.outputPinId());
                }
            }
        }

        Set<UUID> carrierOut(UUID blockId) {
            Set<UUID> cached = cache.get(blockId);
            if (cached != null) return cached;
            if (!inProgress.add(blockId)) {
                throw new IllegalStateException("Cycle detected in pipeline carrier graph at block " + blockId);
            }

            Set<UUID> result;
            Select owner = selectOwningRow.get(blockId);
            CarrierBlock block = blocksById.get(blockId);
            if (owner != null) {
                // A Select row: its carrierIn is whatever fed the Select itself, and it fires only while the
                // Select's own "if" holds.
                AddCategories row = (AddCategories) block;
                result = applyAddCategories(row, fires(owner.gate()) && fires(row.gate()), gatherIncoming(owner.id()));
            } else if (block instanceof Start) {
                result = Set.of();
            } else {
                result = applyBlock(block, gatherIncoming(blockId));
            }

            inProgress.remove(blockId);
            cache.put(blockId, result);
            return result;
        }

        private Set<UUID> gatherIncoming(UUID targetId) {
            Set<UUID> carrierIn = new LinkedHashSet<>();
            for (UUID sourceId : incomingByTarget.getOrDefault(targetId, List.of())) {
                carrierIn.addAll(carrierOut(sourceId));
            }
            return carrierIn;
        }

        private Set<UUID> applyBlock(CarrierBlock block, Set<UUID> carrierIn) {
            return switch (block) {
                case End _ -> carrierIn;
                case AddCategories b -> applyAddCategories(b, fires(b.gate()), carrierIn);
                case RemoveCategories b -> {
                    if (!fires(b.gate())) yield carrierIn;
                    Set<UUID> out = new LinkedHashSet<>(carrierIn);
                    out.removeAll(b.categoryIds());
                    yield out;
                }
                case SetCategories b -> fires(b.gate()) ? new LinkedHashSet<>(b.categoryIds()) : carrierIn;
                case Filter f -> fires(f.signal()) ? carrierIn : Set.of();
                // The Select's own primary pin is (Otherwise): items pass on when no row matched. Its rows
                // are handled above.
                case Select s when !s.separateOutputs() -> {
                    if (!fires(s.gate())) yield carrierIn;
                    Set<UUID> out = new LinkedHashSet<>(carrierIn);
                    s.adds().stream().filter(row -> fires(row.gate())).forEach(row -> out.addAll(row.categoryIds()));
                    yield out;
                }
                case Select s -> !fires(s.gate()) || s.adds().stream().noneMatch(row -> fires(row.gate())) ? carrierIn : Set.of();
                case Start _ -> throw new IllegalStateException("Start has no carrier input; carrierOut handles it");
            };
        }

        /** An unconditional gate fires without consulting topLevelSignals (see Gate). */
        private boolean fires(Gate gate) {
            return SignalEvaluator.evaluateGate(gate, topLevelSignals, selfProperties, selfId, facts);
        }

        private static Set<UUID> applyAddCategories(AddCategories add, boolean fires, Set<UUID> carrierIn) {
            if (!fires) return carrierIn;
            Set<UUID> out = new LinkedHashSet<>(carrierIn);
            out.addAll(add.categoryIds());
            return out;
        }
    }
}
