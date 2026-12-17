package com.voltajeba.selenium.mcp.webdriver;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WaitHelperTest {

    private static final String WAITING_FOR =
            "element located by By.id: save to be visible, enabled and not covered by another element";

    private final WebDriver driver = mock(WebDriver.class);
    private final WebElement element = mock(WebElement.class);
    private final ClickabilityChecker checker = mock(ClickabilityChecker.class);
    private final WaitHelper.ClickableCondition condition = new WaitHelper.ClickableCondition(By.id("save"), checker);

    @Test
    void nothingIsAddedBeforeTheFirstCheck() {
        assertEquals(WAITING_FOR, condition.toString());
    }

    @Test
    void aMissingElementIsReported() {
        when(driver.findElements(By.id("save"))).thenReturn(List.of());

        assertNull(condition.apply(driver));
        assertEquals(WAITING_FOR + " (last check: no element matched)", condition.toString());
    }

    @Test
    void aHiddenElementIsReported() {
        found(false, true);

        assertNull(condition.apply(driver));
        assertEquals(WAITING_FOR + " (last check: found but not displayed)", condition.toString());
    }

    @Test
    void aDisabledElementIsReported() {
        found(true, false);

        assertNull(condition.apply(driver));
        assertEquals(WAITING_FOR + " (last check: displayed but disabled)", condition.toString());
    }

    @Test
    void whatThePageScriptAddsIsReported() {
        found(true, true);
        when(checker.check(element)).thenReturn(new ClickabilityChecker.Clickability(true, false, false, null));
        assertNull(condition.apply(driver));
        assertEquals(WAITING_FOR + " (last check: enabled to Selenium, but aria-disabled=\"true\" or inside an "
                + "[inert] element)", condition.toString());

        when(checker.check(element)).thenReturn(new ClickabilityChecker.Clickability(false, true, false, null));
        assertNull(condition.apply(driver));
        assertEquals(WAITING_FOR + " (last check: displayed to Selenium, but zero-size, visibility:hidden or opacity:0)",
                condition.toString());
    }

    @Test
    void aCoverIsNamed() {
        found(true, true);
        when(checker.check(element)).thenReturn(new ClickabilityChecker.Clickability(true, true, false,
                "div#busy.loading", new ClickabilityChecker.Cover("loading indicator", "div#busy.loading", "#busy")));

        assertNull(condition.apply(driver));
        assertEquals(WAITING_FOR + " (last check: covered by div#busy.loading (a loading indicator, likely transient: "
                + "wait until invisibilityOfElementLocated(By.cssSelector(\"#busy\")) first))", condition.toString());
    }

    @Test
    void theLastCheckWinsAndSuccessClearsTheReason() {
        when(driver.findElements(By.id("save"))).thenReturn(List.of());
        condition.apply(driver);

        found(true, true);
        when(checker.check(element)).thenReturn(new ClickabilityChecker.Clickability(true, true, true, null));
        assertSame(element, condition.apply(driver));
        assertEquals(WAITING_FOR, condition.toString());
    }

    @Test
    void aStaleElementIsReportedAndRetried() {
        when(driver.findElements(By.id("save"))).thenReturn(List.of(element));
        when(element.isDisplayed()).thenThrow(new StaleElementReferenceException("gone"));

        assertNull(condition.apply(driver));
        assertEquals(WAITING_FOR + " (last check: the element was replaced in the DOM (stale) during the check)",
                condition.toString());
    }

    private void found(boolean displayed, boolean enabled) {
        when(driver.findElements(By.id("save"))).thenReturn(List.of(element));
        when(element.isDisplayed()).thenReturn(displayed);
        when(element.isEnabled()).thenReturn(enabled);
    }
}
