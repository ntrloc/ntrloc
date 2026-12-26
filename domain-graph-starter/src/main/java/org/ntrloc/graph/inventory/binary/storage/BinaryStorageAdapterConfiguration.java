/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** binary.storage.block.*: where the block device adapter keeps content. */
@ConfigurationProperties(prefix = "binary.storage.block")
public class BinaryStorageAdapterConfiguration {

    private String location;
    private boolean autocreate;

    /** Creates the configuration, unset. */
    public BinaryStorageAdapterConfiguration() {}

    /**
     * Creates the configuration.
     *
     * @param location the directory content is kept in
     * @param autocreate whether to create it if it's missing
     */
    public BinaryStorageAdapterConfiguration(String location, boolean autocreate) {
        this.location = location;
        this.autocreate = autocreate;
    }

    /**
     * The directory content is kept in.
     *
     * @return the directory
     */
    public String getLocation() { return location; }
    /**
     * Sets the directory content is kept in.
     *
     * @param location the directory
     */
    public void setLocation(String location) { this.location = location; }

    /**
     * Whether to create the directory if it's missing.
     *
     * @return whether to
     */
    public boolean isAutocreate() { return autocreate; }
    /**
     * Sets whether to create the directory if it's missing.
     *
     * @param autocreate whether to
     */
    public void setAutocreate(boolean autocreate) { this.autocreate = autocreate; }
}
