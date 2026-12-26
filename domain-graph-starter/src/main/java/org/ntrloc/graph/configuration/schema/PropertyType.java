/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema;

import java.util.EnumSet;
import java.util.Set;

/**
 * Every type here carries a value -- a property is always a leaf. Structure (nesting, paths) is a PropertyGroup's job,
 * a separate kind of schema node, not a type of property.
 */
public enum PropertyType {
    /** Text. */
    STRING,

    /** A whole number. */
    INTEGER,

    /** A decimal number. */
    DECIMAL,

    /** A date. */
    DATE,

    /** A date and time. */
    DATETIME,

    /** True or false. */
    BOOLEAN;

    /**
     * The cardinalities a property of this type may have.
     *
     * @return the cardinalities
     */
    public Set<PropertyCardinality> validCardinalities() {
        return switch (this) {
            case BOOLEAN -> EnumSet.of(PropertyCardinality.SINGLE);
            default -> EnumSet.allOf(PropertyCardinality.class);
        };
    }
}
