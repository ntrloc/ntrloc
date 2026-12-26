/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import java.util.Set;
import java.util.UUID;

/**
 * One permission a grant can give, named the way the grants API and draft grant overrides name it:
 * <ul>
 *   <li>{@code itemType}: {@code itemTypeId}, op {@code read | create}</li>
 *   <li>{@code category}, area {@code item}: op {@code read | delete}</li>
 *   <li>{@code category}, area {@code property | linkProperty}: {@code targetId} a property, op {@code read | write}</li>
 *   <li>{@code category}, area {@code perspective}: {@code targetId} a link perspective, op {@code read | create | delete}</li>
 *   <li>{@code category}, area {@code transition | start}: {@code targetId} a transition or state machine, no op</li>
 * </ul>
 *
 * @param kind itemType or category
 * @param itemTypeId the item type
 * @param categoryId the category
 * @param area what in the category it is about
 * @param targetId the transition or state machine
 * @param op the operation
 */
public record Permission(String kind, UUID itemTypeId, UUID categoryId, String area, UUID targetId, String op) {

    public static final String ITEM_TYPE = "itemType";
    public static final String CATEGORY = "category";
    public static final String AREA_ITEM = "item";
    public static final String AREA_PROPERTY = "property";
    public static final String AREA_LINK_PROPERTY = "linkProperty";
    public static final String AREA_PERSPECTIVE = "perspective";
    public static final String AREA_BINARY_LINK = "binaryLink";
    public static final String AREA_BINARY_LINK_PROPERTY = "binaryLinkProperty";
    public static final String AREA_TRANSITION = "transition";
    public static final String AREA_START = "start";

    /** Checks that only the fields its kind uses are set. */
    public Permission {
        if (ITEM_TYPE.equals(kind)) {
            require(itemTypeId != null && categoryId == null && area == null && targetId == null, "an item-type permission names only its item type");
            require(Set.of("read", "create").contains(op), "an item-type permission's op is read or create");
        } else if (CATEGORY.equals(kind)) {
            require(categoryId != null && itemTypeId == null, "a category permission names its category");
            require(AREA_ITEM.equals(area) ? targetId == null : targetId != null, "only the item area has no target");
            require(opsFor(area).contains(op == null ? "" : op), "op " + op + " doesn't apply to area " + area);
        } else {
            throw new IllegalArgumentException("kind is itemType or category");
        }
    }

    /**
     * A type-level permission.
     *
     * @param itemTypeId the item type
     * @param op read or create
     * @return the permission
     */
    public static Permission itemType(UUID itemTypeId, String op) {
        return new Permission(ITEM_TYPE, itemTypeId, null, null, null, op);
    }

    /**
     * A category permission.
     *
     * @param categoryId the category
     * @param area what in the category it is about
     * @param targetId the transition or state machine
     * @param op the operation
     * @return the permission
     */
    public static Permission forCategory(UUID categoryId, String area, UUID targetId, String op) {
        return new Permission(CATEGORY, null, categoryId, area, targetId, op);
    }

    private static Set<String> opsFor(String area) {
        if (area == null) throw new IllegalArgumentException("a category permission names its area");
        return switch (area) {
            case AREA_ITEM -> Set.of("read", "delete");
            case AREA_PROPERTY, AREA_LINK_PROPERTY, AREA_BINARY_LINK_PROPERTY -> Set.of("read", "write");
            case AREA_PERSPECTIVE, AREA_BINARY_LINK -> Set.of("read", "create", "delete");
            case AREA_TRANSITION, AREA_START -> Set.of("");
            default -> throw new IllegalArgumentException("unknown area " + area);
        };
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
