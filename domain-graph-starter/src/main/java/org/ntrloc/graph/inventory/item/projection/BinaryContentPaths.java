/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import java.util.UUID;
import java.util.function.Function;

/**
 * Where a binary's content is fetched: through the item holding it and the binary link it's held through, so the item's
 * and the link's rights apply; and, for an upload no item holds yet, as its uploader's upload. Each starts with the
 * base the projection was asked from.
 */
public final class BinaryContentPaths {

    private static final String CONTENT = "/content";

    private BinaryContentPaths() {
    }

    /**
     * The binary the item holds through this binary link.
     *
     * @param base the server's base URL
     * @param itemId the item
     * @param linkId the binary link
     * @return the address
     */
    public static String held(String base, UUID itemId, UUID linkId) {
        return link(base, itemId, linkId) + CONTENT;
    }

    /**
     * A binary reached from the one the item holds through this binary link, through binary–binary links.
     *
     * @param base the server's base URL
     * @param itemId the item
     * @param linkId the binary link
     * @param binaryId the binary reached
     * @return the address
     */
    public static String reached(String base, UUID itemId, UUID linkId, UUID binaryId) {
        return link(base, itemId, linkId) + "/binaries/" + binaryId + CONTENT;
    }

    /**
     * Addresses for the binary held through this link ({@code rootId}) and everything reached from it.
     *
     * @param base the server's base URL
     * @param itemId the item
     * @param linkId the binary link
     * @param rootId the binary held through it
     * @return the address for each binary's id
     */
    public static Function<UUID, String> through(String base, UUID itemId, UUID linkId, UUID rootId) {
        return binaryId -> binaryId.equals(rootId) ? held(base, itemId, linkId) : reached(base, itemId, linkId, binaryId);
    }

    /**
     * An upload, as its uploader fetches it.
     *
     * @param base the server's base URL
     * @param binaryId the upload
     * @return the address
     */
    public static String upload(String base, UUID binaryId) {
        return base + "/api/binary/uploads/" + binaryId + CONTENT;
    }

    private static String link(String base, UUID itemId, UUID linkId) {
        return base + "/api/items/" + itemId + "/binary-links/" + linkId;
    }
}
