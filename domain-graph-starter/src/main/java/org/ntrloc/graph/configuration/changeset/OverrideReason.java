/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import java.util.List;

/** Something to settle about an override before the changeset can be applied: what (kind), in words, and the choices. */
public record OverrideReason(String kind, String message, List<OverrideResolution> choices) {

    public static OverrideReason of(Enum<?> kind, String message, OverrideResolution... choices) {
        return new OverrideReason(kind.name(), message, List.of(choices));
    }
}
