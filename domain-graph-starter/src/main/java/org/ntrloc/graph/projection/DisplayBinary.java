package org.ntrloc.graph.projection;

import org.springframework.lang.Nullable;

/**
 * The binary that represents an item visually -- its type's display binary property's value (the first, if it holds
 * several): its id, mime type, and where to fetch it. The url is the one to use: for an item held in another domain it
 * points through this one (peering), not at /api/binary.
 */
public record DisplayBinary(String id, @Nullable String mimeType, String url) {
}
