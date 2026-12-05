package org.ntrloc.graph.projection;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.lang.Nullable;

import java.util.List;

/**
 * Where a single projected item (or one of its links) stands against its type's structural revisions
 * (docs/ntrloc-schema-evolution-plan.md steps 2.5, 4.6, decision 11): its revision, the latest, and what keeps it from
 * the latest. Gaps name only properties the reader may read; empty when it's at the latest, or already meets it and
 * will move up shortly. For an item, `perspectives`: each perspective the reader may see on which its link count is
 * behind the latest cardinality revision (decision 23), with what the latest asks; no counts, since the reader may not
 * see every link.
 */
public record ProjectedConformance(int revision, int latest, List<Gap> gaps,
                                   @JsonInclude(JsonInclude.Include.NON_EMPTY) List<PerspectiveStanding> perspectives) {

    public record Gap(String property, String message) {}

    /** message: null when the item already meets the latest and will move up shortly. */
    public record PerspectiveStanding(String perspective, int revision, int latest, @Nullable String message) {}

    public ProjectedConformance(int revision, int latest, List<Gap> gaps) {
        this(revision, latest, gaps, List.of());
    }

    public boolean behind() {
        return revision < latest;
    }
}
