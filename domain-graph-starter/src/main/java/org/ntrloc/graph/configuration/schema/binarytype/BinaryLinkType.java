/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import java.util.List;
import java.util.UUID;

/**
 * A binary link type as registered: its perspectives, one if it's symmetric, else two.
 *
 * @param id the link type
 * @param perspectives its perspectives
 */
public record BinaryLinkType(UUID id, List<BinaryLinkPerspective> perspectives) {

    /** Copies the perspectives. */
    public BinaryLinkType {
        perspectives = List.copyOf(perspectives);
    }

    /**
     * Whether both ends call it the same.
     *
     * @return whether it's symmetric
     */
    public boolean isSymmetric() {
        return perspectives.size() == 1;
    }

    /**
     * The perspective the binary at the other end sees the link through: the other one, or the same if symmetric.
     *
     * @param perspective one perspective
     * @return the other
     */
    public BinaryLinkPerspective other(BinaryLinkPerspective perspective) {
        return perspectives.stream().filter(p -> !p.id().equals(perspective.id())).findFirst().orElse(perspective);
    }
}
