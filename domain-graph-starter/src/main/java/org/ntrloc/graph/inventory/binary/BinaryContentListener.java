/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

/**
 * Implemented by beans that need to react to binary content changes -- a module's, such as one that extracts metadata
 * with tools of its own; the core runs none. Actual registration happens via Spring's @EventListener on the
 * implementing method, same pattern as SchemaChangeListener/RegisterStore.
 */
public interface BinaryContentListener {

    /**
     * Called for each content event.
     *
     * @param event the event
     */
    void onBinaryContentEvent(BinaryContentEvent event);
}
