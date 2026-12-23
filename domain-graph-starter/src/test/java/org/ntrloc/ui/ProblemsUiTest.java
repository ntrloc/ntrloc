/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.runtime.problem.TestProblems;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;
import org.springframework.beans.factory.annotation.Autowired;

// The Operations screen's Problems card and the sidebar's count (docs/ntrloc-operational-problems-design.md §2.5): the
// server's problems, by area, kept up to date as they appear and clear, with their actions; a kind without a layout of
// its own shown with its general view.
class ProblemsUiTest extends AbstractUiIntegrationTest {

    private static final TestProblems.Machine PRESS = new TestProblems.Machine("press-1", "The press");
    private static final TestProblems.Machine LATHE = new TestProblems.Machine("lathe-2", "The lathe");

    @Autowired
    private TestProblems testProblems;

    @BeforeEach
    void openOperations() {
        testProblems.clear();
        openAdminUiAs(admin(), "/operations");
        await().until(d -> card().getText().contains("No problems."));
    }

    @AfterEach
    void noProblems() {
        testProblems.clear();
    }

    private WebElement card() {
        return driver.findElement(By.cssSelector("operations-card[data-testid='problems']"));
    }

    private String count() {
        var counts = driver.findElements(By.cssSelector("a[aria-label='Operations'] .sidebar-nav-count"));
        return counts.isEmpty() ? null : counts.getFirst().getText();
    }

    @Test
    void withNoProblems_theCardSaysSo_andOperationsHasNoCount() {
        assertThat(card().getText()).contains("No problems.");
        assertThat(count()).isNull();
    }

    @Test
    void aProblemAppearsAsItHappens_byArea_withItsGeneralView_andIsCountedOnOperations() {
        testProblems.report(new TestProblems.Stopped(PRESS, "Out of paper", Instant.now().minus(3, ChronoUnit.MINUTES)));
        testProblems.report(new TestProblems.Unreachable(LATHE, Instant.now()));

        await().until(d -> card().findElements(By.cssSelector("problem-row")).size() == 2);
        WebElement area = card().findElement(By.cssSelector("problem-area[data-area='test']"));
        assertThat(area.findElement(By.tagName("h4")).getText()).isEqualTo("Test machines");
        WebElement stopped = card().findElement(By.cssSelector("problem-row[data-kind='test.stopped']"));
        assertThat(stopped.findElement(By.tagName("problem-summary")).getText()).isEqualTo("The press has stopped");
        assertThat(stopped.findElement(By.tagName("problem-detail")).getText()).isEqualTo("Out of paper");
        assertThat(stopped.findElement(By.cssSelector("a.problem-link")).getAttribute("href")).endsWith("/machines/press-1");
        assertThat(stopped.getText()).contains("Since ");
        WebElement unreachable = card().findElement(By.cssSelector("problem-row[data-kind='test.unreachable']"));
        assertThat(unreachable.findElements(By.tagName("button"))).isEmpty();
        // Newest first.
        assertThat(card().findElements(By.cssSelector("problem-row")).getFirst().getAttribute("data-kind")).isEqualTo("test.unreachable");
        await().until(d -> "2".equals(count()));
    }

    // Come from the Peering screen's pointer: the relationship's problems are marked, the others not.
    @Test
    void pointedAtARelationship_itsProblemsAreMarked() {
        testProblems.report(new TestProblems.PeerHeld(new TestProblems.Peer("rel-warehouse", "warehouse"), Instant.now()));
        testProblems.report(new TestProblems.PeerHeld(new TestProblems.Peer("rel-shop", "shop"), Instant.now()));
        testProblems.report(new TestProblems.Stopped(PRESS, "Jammed", Instant.now()));
        openAdminUiAs(admin(), "/operations?peer=rel-warehouse");

        await().until(d -> card().findElements(By.cssSelector("problem-row")).size() == 3);
        var marked = card().findElements(By.cssSelector("problem-row[data-focused]"));
        assertThat(marked).singleElement().satisfies(row ->
                assertThat(row.findElement(By.tagName("problem-summary")).getText()).isEqualTo("Changes to warehouse are held up"));
    }

    // A notice (something as it should be, like a peer down for maintenance) is shown apart, and isn't counted: the count
    // asks for action.
    @Test
    void aNotice_isShownApart_andNotCounted() {
        testProblems.report(new TestProblems.Serviced(LATHE, Instant.now()));
        testProblems.report(new TestProblems.Stopped(PRESS, "Jammed", Instant.now()));

        await().until(d -> card().findElements(By.cssSelector("problem-row")).size() == 2);
        assertThat(card().findElement(By.cssSelector("problem-row[data-kind='test.serviced']")).getAttribute("data-severity")).isEqualTo("NOTICE");
        assertThat(card().findElement(By.cssSelector("problem-row[data-kind='test.stopped']")).getAttribute("data-severity")).isEqualTo("ALERT");
        await().until(d -> "1".equals(count()));
    }

    @Test
    void anAction_resolvesWhatItFixes_andTheCountGoes() {
        testProblems.report(new TestProblems.Stopped(PRESS, "Jammed", Instant.now()));
        await().until(d -> "1".equals(count()));

        card().findElement(By.xpath(".//problem-row//button[normalize-space()='Restart']")).click();

        await().until(d -> card().getText().contains("No problems."));
        await().until(d -> count() == null);
        assertThat(testProblems.acted()).singleElement().satisfies(a -> assertThat(a.actionId()).isEqualTo("restart"));
    }

    @Test
    void anActionOnAProblemResolvedMeanwhile_saysSo_andTheListCatchesUp() {
        testProblems.report(new TestProblems.Stopped(PRESS, "Jammed", Instant.now()));
        await().until(d -> !card().findElements(By.cssSelector("problem-row")).isEmpty());
        testProblems.resolveQuietly("test.stopped:press-1");

        card().findElement(By.xpath(".//problem-row//button[normalize-space()='Restart']")).click();

        await().until(d -> card().getText().contains("No problems."));
        assertThat(card().findElement(By.cssSelector(".problems-error")).getText())
                .isEqualTo("The press has stopped: This problem has been resolved meanwhile");
        assertThat(testProblems.acted()).isEmpty();
    }
}
