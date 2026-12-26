/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * A block carrying categories through a pipeline. It never reads facts: its gate (a list of condition pins and a
 * quantity) is its only link to them.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = AddCategories.class, name = "ADD_CATEGORIES"),
        @JsonSubTypes.Type(value = RemoveCategories.class, name = "REMOVE_CATEGORIES"),
        @JsonSubTypes.Type(value = SetCategories.class, name = "SET_CATEGORIES"),
        @JsonSubTypes.Type(value = Filter.class, name = "FILTER"),
        @JsonSubTypes.Type(value = Select.class, name = "SELECT"),
        @JsonSubTypes.Type(value = Start.class, name = "START"),
        @JsonSubTypes.Type(value = End.class, name = "END")
})
public sealed interface CarrierBlock permits AddCategories, RemoveCategories, SetCategories, Filter, Select, Start, End {

    /**
     * The block's carrier address, in and out alike. A Select's rows have outputs of their own besides.
     *
     * @return the id
     */
    java.util.UUID id();
}
