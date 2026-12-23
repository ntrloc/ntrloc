/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.End;
import org.ntrloc.graph.configuration.access.lang.Gate;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import org.ntrloc.graph.configuration.access.lang.Route;
import org.ntrloc.graph.configuration.access.lang.Start;
import org.ntrloc.graph.runtime.background.BackgroundWorker;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.pipeline.PipelineService;
import org.ntrloc.graph.configuration.changelog.ChangeLogRetention;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebElement;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

// The Operations screen (docs/ntrloc-drafts-plan.md step 2.2): the changelog card shows how long entries
// are kept and what the log holds, and an admin sets the retention in days, or blank to keep everything.
// The Background work card lists what the system is working on (docs/ntrloc-changesets-plan.md step 5.6).
class OperationsUiTest extends AbstractUiIntegrationTest {

    @Autowired
    private ChangeLogRetention retention;

    @Autowired
    private BackgroundWorker worker;

    @Autowired
    private PipelineService pipelineService;

    @Autowired
    private AccessService accessService;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @BeforeEach
    void openOperations() {
        retention.setRetentionDays(null);
        openAdminUiAs(admin(), "/operations");
        await().until(d -> !d.findElements(By.cssSelector("operations-card-actions button")).isEmpty());
    }

    @AfterEach
    void keepEverything() {
        retention.setRetentionDays(null);
        worker.start();
    }

    private WebElement card() {
        return driver.findElement(By.xpath("//operations-card[.//h3[normalize-space()='Changelog']]"));
    }

    private WebElement backgroundWork() {
        return driver.findElement(By.cssSelector("operations-card[data-testid='background-work']"));
    }

    private void click(String label) {
        card().findElement(By.xpath(".//button[normalize-space()='" + label + "']")).click();
    }

    private void typeDays(String value) {
        WebElement input = card().findElement(By.cssSelector("input.input-control-field"));
        input.sendKeys(Keys.chord(Keys.COMMAND, "a"), Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        input.sendKeys(value);
    }

    @Test
    void byDefault_theChangelogKeepsEverything() {
        assertThat(card().getText()).contains("Changelog").contains("Everything");
    }

    @Test
    void anAdminSetsHowManyDaysToKeep_andCanGoBackToKeepingEverything() {
        click("Edit");
        typeDays("abc");
        assertThat(card().getText()).contains("A whole number of days, at least 1, or blank to keep everything.");

        typeDays("30");
        click("Save");
        await().until(d -> card().getText().contains("30 days"));
        assertThat(retention.retentionDays()).contains(30);

        click("Edit");
        typeDays("");
        click("Save");
        await().until(d -> card().getText().contains("Everything"));
        assertThat(retention.retentionDays()).isEmpty();
    }

    @Test
    void aRecalculationUnderWay_isListedWithWhatsLeft_untilItsDone() {
        // Work left from startup (a type moving up to a new revision) may still be finishing.
        await().until(d -> backgroundWork().getText().contains("Nothing under way."));
        worker.stop();
        createProducts(3);
        UUID category = accessService.createCategory("Background " + UUID.randomUUID(), null, "ITEM_TYPE", fixture.productTypeId()).id();

        pipelineService.save(fixture.productTypeId(), addsAlways(category), new PipelineLayout(Map.of(), Map.of()), admin().id());

        await().until(d -> backgroundWork().getText().contains("Recalculating categories: CoordinatorTestProduct"));
        assertThat(backgroundWork().findElement(By.cssSelector("[data-testid='background-work-progress']")).getText())
                .matches("0 items done, \\d+ items left");

        worker.start();

        new org.openqa.selenium.support.ui.WebDriverWait(driver, Duration.ofSeconds(30))
                .until(d -> backgroundWork().getText().contains("Nothing under way."));
    }

    private void createProducts(int count) {
        List<LedgerEntry> creates = IntStream.range(0, count).<LedgerEntry>mapToObj(_ -> new ItemCreateEntry(UUID.randomUUID(),
                fixture.productTypeId(), Map.of(fixture.colorPropertyId(), "green"), Map.of(), Set.of())).toList();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(creates, txn, admin().id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
    }

    // Start -> Add(category) -> End: every item gets it.
    private static Pipeline addsAlways(UUID category) {
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.UNCONDITIONAL, List.of(category));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(UUID.randomUUID(), List.of(), List.of(add), start, end,
                List.of(new Route(start.id(), List.of(add.id())), new Route(add.id(), List.of(end.id()))));
    }
}
