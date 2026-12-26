/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import java.util.List;

/**
 * Something to settle about an override before the changeset can be applied: what (kind), in words, and the choices.
 *
 * @param kind what to settle
 * @param message what, in words
 * @param choices the choices
 */
public record OverrideReason(String kind, String message, List<OverrideResolution> choices) {

    /**
     * A reason.
     *
     * @param kind what to settle
     * @param message what, in words
     * @param choices the choices
     * @return the reason
     */
    public static OverrideReason of(Enum<?> kind, String message, OverrideResolution... choices) {
        return new OverrideReason(kind.name(), message, List.of(choices));
    }
}
