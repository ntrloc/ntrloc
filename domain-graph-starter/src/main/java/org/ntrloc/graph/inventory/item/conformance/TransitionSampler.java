/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import org.ntrloc.graph.runtime.background.BackgroundTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.UUID;
import java.time.OffsetDateTime;
import org.springframework.lang.Nullable;
import org.ntrloc.graph.runtime.background.BackgroundWorkStatus;
import org.ntrloc.graph.runtime.background.BackgroundWorkSource;
import com.fasterxml.jackson.annotation.JsonTypeName;

/**
 * Counts what still stands in each open transition's way once a day, per item type or link type it reaches, for its
 * trend, last among background work. Each newest count is also a metric, ntrloc.schema.transition.remaining, by scope
 * (item type or link type), subject (property or perspective) and kind.
 */
@Service
@Order(20)
public class TransitionSampler implements BackgroundTask, BackgroundWorkSource {

    private static final Logger LOG = LoggerFactory.getLogger(TransitionSampler.class);
    private static final AttributeKey<String> SCOPE = AttributeKey.stringKey("scope");
    private static final AttributeKey<String> SUBJECT = AttributeKey.stringKey("subject");
    private static final AttributeKey<String> KIND = AttributeKey.stringKey("kind");

    private final TransitionProgress progress;
    private final TransitionSampleStore samples;
    private final int batchSize;

    /**
     * Creates the sampler.
     *
     * @param progress what needs counting
     * @param samples where the counts go
     * @param openTelemetry traces each batch, if available
     * @param batchSize how many counts a batch takes
     */
    public TransitionSampler(TransitionProgress progress, TransitionSampleStore samples, ObjectProvider<OpenTelemetry> openTelemetry,
                             @Value("${ntrloc.background.transition-sample-batch-size:50}") int batchSize) {
        this.progress = progress;
        this.samples = samples;
        this.batchSize = batchSize;
        openTelemetry.ifAvailable(otel -> otel.getMeter("org.ntrloc.graph").gaugeBuilder("ntrloc.schema.transition.remaining").ofLongs()
                .setDescription("Items or links still standing in an open transition's way, by scope, subject and kind, as last counted")
                .buildWithCallback(measurement -> {
                    try {
                        Map<TransitionSampleStore.Key, TransitionProgress.Reach> reaches = progress.reaches().stream()
                                .collect(Collectors.toMap(TransitionProgress.Reach::key, r -> r, (a, _) -> a));
                        samples.latest().stream().filter(l -> reaches.containsKey(l.key())).forEach(l -> {
                            TransitionProgress.Reach reach = reaches.get(l.key());
                            measurement.record(l.remaining(), Attributes.of(SCOPE, reach.scopeName(), SUBJECT, reach.subject(),
                                    KIND, reach.transition().subject().kind().name()));
                        });
                    } catch (RuntimeException e) {
                        LOG.warn("Transition counts couldn't be read for the metric", e);
                    }
                }));
    }

    /**
     * How many counts today still needs: shown in Operations while there are any.
     *
     * @return how many
     */
    public int due() {
        return progress.due().size();
    }

    /**
     * Today's counts of open transitions, while any are left.
     *
     * @param label what the card shows when it doesn't know the kind
     * @param scope the sandbox; null for live
     * @param startedAt when the counting started
     * @param progressedAt when it last moved
     * @param done how many have been counted
     * @param total how many there are to count
     * @param countsLeft how many are left
     */
    @JsonTypeName("transition-counts")
    public record WorkStatus(String label, @Nullable UUID scope, @Nullable OffsetDateTime startedAt,
                             @Nullable OffsetDateTime progressedAt, @Nullable Long done, @Nullable Long total, int countsLeft)
            implements BackgroundWorkStatus {}

    @Override
    public List<BackgroundWorkStatus> backgroundWork() {
        int left = due();
        if (left == 0) return List.of();
        return List.of(new WorkStatus(left + (left == 1 ? " transition count" : " transition counts") + " left today", null, null, null,
                null, null, left));
    }

    @Override
    public boolean workOneBatch() {
        List<TransitionProgress.Reach> due = progress.due();
        if (due.isEmpty()) return false;
        due.stream().limit(batchSize).forEach(reach -> samples.sample(reach.key(), progress.remaining(reach)));
        return true;
    }
}
