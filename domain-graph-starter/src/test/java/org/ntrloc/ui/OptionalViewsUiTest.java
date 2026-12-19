package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;

// Optional views are offered only when what they need is on. The test domain has no peering identity
// (ntrloc.peering.domain), so its admin offers no Peering screen and the path shows nothing.
class OptionalViewsUiTest extends AbstractUiIntegrationTest {

    @Test
    void withoutPeeringInstalled_thereIsNoPeeringScreen() {
        openAdminUiAs(admin(), "/peering");
        await().until(d -> !d.findElements(By.cssSelector("a[aria-label='Operations']")).isEmpty());

        assertThat(driver.findElements(By.cssSelector("a[aria-label='Peering']"))).isEmpty();
        assertThat(driver.findElements(By.cssSelector("peering-view"))).isEmpty();
    }
}
