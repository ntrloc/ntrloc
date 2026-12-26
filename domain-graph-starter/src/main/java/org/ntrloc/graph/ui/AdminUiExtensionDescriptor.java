/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

/**
 * What the core admin UI needs to merge one discovered extension into its own nav/routes. bundleUrl is always
 * {@code "/admin-ui-extensions/<key>/bundle.js"} -- derived from where the extension was found, never read from the manifest
 * itself, so there's no way for a manifest to claim a bundle path other than its own.
 *
 * @param navLabel the extension's label in the admin UI's navigation
 * @param navPath the path of the extension's route in the admin UI
 * @param bundleUrl where the extension's script is served
 */
public record AdminUiExtensionDescriptor(String navLabel, String navPath, String bundleUrl) {
}
