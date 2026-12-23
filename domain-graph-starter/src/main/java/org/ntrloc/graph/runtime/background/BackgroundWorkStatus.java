/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.background;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import org.springframework.lang.Nullable;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One piece of background work, as the Background work card shows it. Each kind of work is a record implementing
 * this, named with {@code @JsonTypeName}, and carries what's particular to it alongside what every kind has: a label
 * to show when the card doesn't know the kind, an optional scope (a sandbox), when it started and last moved, and done
 * of total where the work can be counted.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "kind")
public interface BackgroundWorkStatus {

    String label();

    @Nullable
    UUID scope();

    @Nullable
    OffsetDateTime startedAt();

    @Nullable
    OffsetDateTime progressedAt();

    @Nullable
    Long done();

    @Nullable
    Long total();
}
