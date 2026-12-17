package com.voltajeba.selenium.mcp.tools;

import org.junit.jupiter.api.Test;
import com.voltajeba.selenium.mcp.webdriver.LocatorCode;
import com.voltajeba.selenium.mcp.webdriver.Tools;
import com.voltajeba.selenium.mcp.webdriver.WaitRecord;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The {@code [java]} line: the step's statement, then the same wait the {@code [auto-wait]} note prescribes.
 */
class StepCodeTest {

    private static final LocatorCode.Source SAVE = new LocatorCode.Source("By.id(\"save\")", 0);

    private final Tools tools = mock(Tools.class);

    @Test
    void aStepThatSetOffNothingIsJustTheStatement() {
        assertEquals("\n[java] driver.findElement(By.id(\"save\")).click();",
                StepCode.element(tools, SAVE, el -> el + ".click();"));
    }

    @Test
    void theWaitTheAutoWaitNotePrescribesFollowsTheStatement() {
        when(tools.getLastWaitRecord()).thenReturn(record(null, 2, 1, false));
        assertEquals("\n[java] driver.findElement(By.id(\"save\")).click(); Waits.afterAction(driver);",
                StepCode.element(tools, SAVE, el -> el + ".click();"));

        when(tools.getLastWaitRecord()).thenReturn(record(null, 1, 0, false));
        assertEquals("\n[java] driver.navigate().back(); Waits.networkIdle(driver);",
                StepCode.page(tools, "driver.navigate().back();"));
    }

    @Test
    void aCoveredClickFindsItsTargetWithWaitsClickable() {
        when(tools.getLastWaitRecord()).thenReturn(record("div#overlay", 0, 0, false));
        assertEquals("\n[java] Waits.clickable(driver, By.id(\"save\")).click();",
                StepCode.element(tools, SAVE, el -> el + ".click();"));
    }

    @Test
    void aTimedOutNetworkWaitPrescribesNoNetworkWait() {
        when(tools.getLastWaitRecord()).thenReturn(record(null, 1, 0, true));
        assertEquals("\n[java] driver.findElement(By.id(\"save\")).click(); // then wait for the element the next "
                        + "step uses, see [auto-wait]",
                StepCode.element(tools, SAVE, el -> el + ".click();"));
    }

    @Test
    void anAmbiguousLocatorSaysTheStepUsedItsFirstMatch() {
        LocatorCode.Source go = new LocatorCode.Source("By.xpath(\"//button[normalize-space()='Go']\")", 2);
        assertEquals("\n[java] driver.findElement(By.xpath(\"//button[normalize-space()='Go']\")).click(); "
                + "// first of 2 matches", StepCode.element(tools, go, el -> el + ".click();"));
    }

    @Test
    void noShortLocatorIsSaidRatherThanGuessed() {
        assertEquals("\n[java] " + StepCode.NO_SHORT_LOCATOR, StepCode.element(tools, (LocatorCode.Source) null,
                el -> el + ".click();"));
        assertEquals("\n[java] " + StepCode.NO_SHORT_LOCATOR, StepCode.dragAndDrop(tools, SAVE, null));
    }

    @Test
    void aDragNamesBothElements() {
        assertEquals("\n[java] new Actions(driver).dragAndDrop(driver.findElement(By.id(\"save\")), "
                        + "driver.findElement(By.id(\"bin\"))).perform();",
                StepCode.dragAndDrop(tools, SAVE, new LocatorCode.Source("By.id(\"bin\")", 0)));
    }

    @Test
    void aFailingRecordLookupOnlyCostsTheWait() {
        when(tools.getLastWaitRecord()).thenThrow(new IllegalStateException("no browser"));
        assertEquals("\n[java] driver.get(\"https://x.test/a?q=\\\"1\\\"\");",
                StepCode.page(tools, "driver.get(" + StepCode.string("https://x.test/a?q=\"1\"") + ");"));
    }

    private static WaitRecord record(String coveredBy, int requests, int animations, boolean networkTimedOut) {
        return new WaitRecord(1, "click By.id: save", coveredBy, Duration.ofMillis(coveredBy == null ? 0 : 400),
                requests, animations, Duration.ofMillis(600), networkTimedOut, networkTimedOut ? 1 : 0,
                networkTimedOut ? List.of("/api/hang") : List.of(), Duration.ZERO, false, false);
    }
}
