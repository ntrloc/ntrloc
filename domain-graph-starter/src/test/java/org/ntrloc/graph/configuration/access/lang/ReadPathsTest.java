package org.ntrloc.graph.configuration.access.lang;

import org.ntrloc.graph.configuration.access.lang.predicate.ComparisonOperator;
import org.ntrloc.graph.configuration.access.lang.predicate.Condition;
import org.ntrloc.graph.configuration.access.lang.predicate.ConditionGroup;
import org.ntrloc.graph.configuration.access.lang.predicate.Context;
import org.ntrloc.graph.configuration.access.lang.predicate.CountedPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.End;
import org.ntrloc.graph.configuration.access.lang.predicate.ExistsPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.IsTruePredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.LinkCountPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.NumberPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.Pipeline;
import org.ntrloc.graph.configuration.access.lang.predicate.Predicate;
import org.ntrloc.graph.configuration.access.lang.predicate.Quantity;
import org.ntrloc.graph.configuration.access.lang.predicate.ReadPaths;
import org.ntrloc.graph.configuration.access.lang.predicate.Self;
import org.ntrloc.graph.configuration.access.lang.predicate.SignalBlock;
import org.ntrloc.graph.configuration.access.lang.predicate.Start;
import org.ntrloc.graph.configuration.access.lang.predicate.StateEqualsPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.StepToItem;
import org.ntrloc.graph.configuration.access.lang.predicate.StepToLink;
import org.ntrloc.graph.configuration.access.lang.predicate.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.predicate.StepToStateMachine;
import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.TotalityPredicate;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.access.lang.predicate.ReadPaths.ReadPath;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReadPathsTest {

    private final UUID product = UUID.randomUUID();
    private final UUID contributors = UUID.randomUUID();
    private final UUID embargoed = UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();
    private final UUID review = UUID.randomUUID();

    private static Pipeline readingOnly(List<SignalBlock> signals) {
        return new Pipeline(UUID.randomUUID(), signals, List.of(), new Start(UUID.randomUUID()), new End(UUID.randomUUID()), List.of());
    }

    private static Context property(UUID propertyId) {
        return new StepToProperty(propertyId, false, new Self());
    }

    @Test
    void theItemsOwnProperty_isAPathWithNoSteps() {
        Condition c = new Condition(UUID.randomUUID(), property(owner), new StringEqualsPredicate(null, "Clubs"));

        assertThat(ReadPaths.derive(readingOnly(List.of(c)))).containsExactly(new ReadPath(List.of(), owner));
    }

    @Test
    void aLinkedItemsProperty_stepsThroughThePerspective() {
        Condition c = new Condition(UUID.randomUUID(), new StepToItem(product, false, property(embargoed)), new IsTruePredicate(null));

        assertThat(ReadPaths.derive(readingOnly(List.of(c)))).containsExactly(new ReadPath(List.of(product), embargoed));
    }

    @Test
    void aConditionGroupsSubject_isEachConditionsUnlessItHasItsOwn() {
        Condition clubs = new Condition(UUID.randomUUID(), null, new StringEqualsPredicate(null, "Clubs"));
        Condition embargoedToo = new Condition(UUID.randomUUID(), new StepToItem(product, false, property(embargoed)), new IsTruePredicate(null));
        ConditionGroup group = new ConditionGroup(new StepToItem(product, false, property(owner)), List.of(clubs, embargoedToo));

        assertThat(ReadPaths.derive(readingOnly(List.of(group))))
                .containsExactlyInAnyOrder(new ReadPath(List.of(product), owner), new ReadPath(List.of(product), embargoed));
    }

    @Test
    void aCountingConditionsOwnSubTestSubject_startsFromEachItemCounted() {
        UUID approved = UUID.randomUUID();
        Predicate counted = new CountedPredicate(
                new StepToItem(contributors, true, new Self()),
                new StateEqualsPredicate(new StepToItem(product, false, new StepToStateMachine(review)), approved),
                new NumberPredicate(null, ComparisonOperator.GREATER_THAN, 0, null));
        Condition c = new Condition(UUID.randomUUID(), null, counted);

        Set<ReadPath> paths = ReadPaths.derive(readingOnly(List.of(c)));

        assertThat(paths).containsExactlyInAnyOrder(
                new ReadPath(List.of(contributors), null),
                new ReadPath(List.of(contributors, product), review));
    }

    @Test
    void aCountingConditionsGroupOfTests_eachStartsFromEachItemCounted() {
        UUID role = UUID.randomUUID();
        Predicate authorOrLead = new TotalityPredicate(null, Quantity.ANY, List.of(
                new StringEqualsPredicate(new StepToProperty(role, false, new Self()), "Author"),
                new IsTruePredicate(new StepToItem(product, false, property(embargoed)))));
        Condition c = new Condition(UUID.randomUUID(), null, new CountedPredicate(new StepToItem(contributors, true, new Self()), authorOrLead,
                new NumberPredicate(null, ComparisonOperator.GREATER_THAN, 0, null)));

        assertThat(ReadPaths.derive(readingOnly(List.of(c)))).containsExactlyInAnyOrder(
                new ReadPath(List.of(contributors), null),
                new ReadPath(List.of(contributors), role),
                new ReadPath(List.of(contributors, product), embargoed));
    }

    @Test
    void aLinksProperty_isAPathEndingOnTheLink() {
        UUID approved = UUID.randomUUID();
        Condition c = new Condition(UUID.randomUUID(), new StepToLink(product, false, property(approved)), new IsTruePredicate(null));

        assertThat(ReadPaths.derive(readingOnly(List.of(c)))).containsExactly(new ReadPath(List.of(product), approved, true));
    }

    @Test
    void countingLinks_eachLinksPropertyIsOnTheLink_andItsFarItemsIsOneStepOn() {
        UUID role = UUID.randomUUID();
        Predicate authorSmith = new TotalityPredicate(null, Quantity.ALL, List.of(
                new StringEqualsPredicate(property(role), "Author"),
                new StringEqualsPredicate(new StepToItem(contributors, false, property(owner)), "Smith")));
        Condition c = new Condition(UUID.randomUUID(), null, new CountedPredicate(new StepToLink(contributors, true, new Self()), authorSmith,
                new NumberPredicate(null, ComparisonOperator.GREATER_THAN, 0, null)));

        assertThat(ReadPaths.derive(readingOnly(List.of(c)))).containsExactlyInAnyOrder(
                new ReadPath(List.of(contributors), null),
                new ReadPath(List.of(contributors), role, true),
                new ReadPath(List.of(contributors), owner));
    }

    // A chain whose last step has no next stands on what it reached, as one ending in Self does.
    @Test
    void aStepWithNoNext_endsOnWhatItReached() {
        Condition linked = new Condition(UUID.randomUUID(), new StepToItem(product, false, null), new ExistsPredicate(null));
        Condition counted = new Condition(UUID.randomUUID(), null, new CountedPredicate(new StepToLink(contributors, true, null),
                new StringEqualsPredicate(property(owner), "Smith"), new NumberPredicate(null, ComparisonOperator.GREATER_THAN, 0, null)));

        assertThat(ReadPaths.derive(readingOnly(List.of(linked, counted)))).containsExactlyInAnyOrder(
                new ReadPath(List.of(product), null),
                new ReadPath(List.of(contributors), null),
                new ReadPath(List.of(contributors), owner, true));
    }

    @Test
    void aGroupOfTests_readsWhatEachOfItsTestsReads() {
        Predicate both = new TotalityPredicate(null, Quantity.ALL, List.of(
                new StringEqualsPredicate(property(owner), "Clubs"),
                new IsTruePredicate(new StepToItem(product, false, property(embargoed)))));
        Condition c = new Condition(UUID.randomUUID(), null, both);

        assertThat(ReadPaths.derive(readingOnly(List.of(c)))).contains(new ReadPath(List.of(), owner), new ReadPath(List.of(product), embargoed));
    }

    @Test
    void aLinkCount_readsTheLinkedItemsThemselves() {
        Condition c = new Condition(UUID.randomUUID(), new StepToItem(contributors, true, new Self()),
                new LinkCountPredicate(null, ComparisonOperator.GREATER_THAN, 2, 0));

        assertThat(ReadPaths.derive(readingOnly(List.of(c)))).containsExactly(new ReadPath(List.of(contributors), null));
    }
}
