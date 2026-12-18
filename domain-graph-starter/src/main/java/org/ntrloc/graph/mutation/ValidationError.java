package org.ntrloc.graph.mutation;

// path identifies which part of the request failed, e.g. "items[1].itemTypeName" or
// "itemLinks[0].firstItem.perspectiveName".
public record ValidationError(String path, String message) {
}
