package org.ntrloc.graph.transition;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import org.ntrloc.graph.background.BackgroundTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Counts what still stands in each open transition's way once a day, per item type or link type it reaches, for its
 * trend (docs/ntrloc-schema-evolution-plan.md steps 3.4, 4.5), last among background work. Each newest count is also a
 * metric, ntrloc.schema.transition.remaining, by scope (item type or link type), subject (property or perspective)
 * and kind.
 */
@Service
@Order(20)
public class TransitionSampler implements BackgroundTask {

    private static final Logger LOG = LoggerFactory.getLogger(TransitionSampler.class);
    private static final AttributeKey<String> SCOPE = AttributeKey.stringKey("scope");
    private static final AttributeKey<String> SUBJECT = AttributeKey.stringKey("subject");
    private static final AttributeKey<String> KIND = AttributeKey.stringKey("kind");

    private final TransitionProgress progress;
    private final TransitionSampleStore samples;
    private final int batchSize;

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

    /** How many counts today still needs: shown in Operations while there are any. */
    public int due() {
        return progress.due().size();
    }

    @Override
    public boolean workOneBatch() {
        List<TransitionProgress.Reach> due = progress.due();
        if (due.isEmpty()) return false;
        due.stream().limit(batchSize).forEach(reach -> samples.sample(reach.key(), progress.remaining(reach)));
        return true;
    }
}
