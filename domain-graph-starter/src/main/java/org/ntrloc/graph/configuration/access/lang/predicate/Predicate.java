/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * A test of a value. Each carries its own subject, inherited from what contains it when absent, so nested predicates
 * can read different things. Predicates have no pins: only a Condition does.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
// EXISTS/NOT_EXISTS also read the names they replaced (STRING_EXISTS/STRING_NOT_EXISTS, NO_STATE), so a pipeline saved
// before still loads.
@JsonSubTypes({
        @JsonSubTypes.Type(value = ExistsPredicate.class, name = "EXISTS", names = "STRING_EXISTS"),
        @JsonSubTypes.Type(value = NotExistsPredicate.class, name = "NOT_EXISTS", names = {"STRING_NOT_EXISTS", "NO_STATE"}),
        @JsonSubTypes.Type(value = StringEqualsPredicate.class, name = "STRING_EQUALS"),
        @JsonSubTypes.Type(value = StringNotEqualsPredicate.class, name = "STRING_NOT_EQUALS"),
        @JsonSubTypes.Type(value = StringLikePredicate.class, name = "STRING_LIKE"),
        @JsonSubTypes.Type(value = StringStartsWithPredicate.class, name = "STRING_STARTS_WITH"),
        @JsonSubTypes.Type(value = NumberPredicate.class, name = "NUMBER"),
        @JsonSubTypes.Type(value = DatePredicate.class, name = "DATE"),
        @JsonSubTypes.Type(value = IsTruePredicate.class, name = "IS_TRUE"),
        @JsonSubTypes.Type(value = IsFalsePredicate.class, name = "IS_FALSE"),
        @JsonSubTypes.Type(value = StringListIncludesPredicate.class, name = "STRING_LIST_INCLUDES"),
        @JsonSubTypes.Type(value = StringListExcludesPredicate.class, name = "STRING_LIST_EXCLUDES"),
        @JsonSubTypes.Type(value = StringListIsEmptyPredicate.class, name = "STRING_LIST_IS_EMPTY"),
        @JsonSubTypes.Type(value = StringListIsNotEmptyPredicate.class, name = "STRING_LIST_IS_NOT_EMPTY"),
        @JsonSubTypes.Type(value = StringListSizePredicate.class, name = "STRING_LIST_SIZE"),
        @JsonSubTypes.Type(value = NumberListIsEmptyPredicate.class, name = "NUMBER_LIST_IS_EMPTY"),
        @JsonSubTypes.Type(value = NumberListIsNotEmptyPredicate.class, name = "NUMBER_LIST_IS_NOT_EMPTY"),
        @JsonSubTypes.Type(value = NumberListSizePredicate.class, name = "NUMBER_LIST_SIZE"),
        @JsonSubTypes.Type(value = NumberListSumPredicate.class, name = "NUMBER_LIST_SUM"),
        @JsonSubTypes.Type(value = NumberListAvgPredicate.class, name = "NUMBER_LIST_AVG"),
        @JsonSubTypes.Type(value = NumberListMinPredicate.class, name = "NUMBER_LIST_MIN"),
        @JsonSubTypes.Type(value = NumberListMaxPredicate.class, name = "NUMBER_LIST_MAX"),
        @JsonSubTypes.Type(value = DateListIsEmptyPredicate.class, name = "DATE_LIST_IS_EMPTY"),
        @JsonSubTypes.Type(value = DateListIsNotEmptyPredicate.class, name = "DATE_LIST_IS_NOT_EMPTY"),
        @JsonSubTypes.Type(value = DateListSizePredicate.class, name = "DATE_LIST_SIZE"),
        @JsonSubTypes.Type(value = DateListMinPredicate.class, name = "DATE_LIST_MIN"),
        @JsonSubTypes.Type(value = DateListMaxPredicate.class, name = "DATE_LIST_MAX"),
        @JsonSubTypes.Type(value = LinkIsPresentPredicate.class, name = "LINK_IS_PRESENT"),
        @JsonSubTypes.Type(value = LinkCountPredicate.class, name = "LINK_COUNT"),
        @JsonSubTypes.Type(value = StateEqualsPredicate.class, name = "STATE_EQUALS"),
        @JsonSubTypes.Type(value = EqualsSelfPredicate.class, name = "EQUALS_SELF"),
        @JsonSubTypes.Type(value = TotalityPredicate.class, name = "TOTALITY"),
        @JsonSubTypes.Type(value = CountedPredicate.class, name = "COUNTED")
})
public sealed interface Predicate
        permits StringPredicate, NumberPredicate, DatePredicate, BooleanPredicate,
        StringListPredicate, NumberListPredicate, DateListPredicate,
        LinkPredicate, StateMachinePredicate, IdentityPredicate, PresencePredicate,
        TotalityPredicate, CountedPredicate {

    /**
     * What the predicate reads; inherited from what contains it when absent.
     *
     * @return the subject
     */
    Context subject();
}
