package com.voltajeba.selenium.mcp.webdriver;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Covers the Java side of {@link PageOutliner}: what reaches the script, how its result is read and how
 * lines render. What the script finds in a real DOM is covered by {@code ChromeIntegrationTest}.
 */
class PageOutlinerTest {

    private final WebDriver driver = mock(WebDriver.class, withSettings().extraInterfaces(JavascriptExecutor.class));
    private final JavascriptExecutor js = (JavascriptExecutor) driver;
    private final PageOutliner outliner = new PageOutliner(driver);

    @Test
    void thePageIsOutlinedWithNoRootAndTheScriptResultIsRead() {
        when(js.executeScript(anyString(), isNull(), eq(10))).thenReturn(Map.of(
                "lines", List.of(
                        Map.of("type", "group", "depth", 0L, "kind", "dialog", "element", "div#batch.modal.show",
                                "name", "Batch", "flags", List.of()),
                        Map.of("type", "heading", "depth", 1L, "kind", "h5", "name", "Batch"),
                        Map.of("type", "item", "depth", 1L, "kind", "select", "name", "Batch status",
                                "value", "F - FUTURE", "by", "By.id(\"status\")", "byMatches", 1L, "byIndex", 0L,
                                "flags", List.of()),
                        Map.of("type", "item", "depth", 1L, "kind", "input", "name", "Job code",
                                "by", "By.id(\"jobCode\")", "byMatches", 2L, "byIndex", 1L,
                                "flags", List.of("covered by div.toast", "offscreen"))),
                "listed", 2L, "hidden", 3L, "notListed", 0L, "behindDialog", 7L,
                "openModal", "div#batch.modal.show", "dialogOnly", true, "frames", false));

        PageOutliner.Outline outline = outliner.outline(10);

        assertEquals(2, outline.listed());
        assertEquals(3, outline.hidden());
        assertEquals(7, outline.behindDialog());
        assertTrue(outline.dialogOnly());
        assertEquals(0, outline.rootMatches());
        assertEquals("""
                dialog div#batch.modal.show "Batch":
                  h5 "Batch"
                  select "Batch status" = "F - FUTURE" By.id("status")
                  input "Job code" By.id("jobCode") (2 matches, index=1) [covered by div.toast, offscreen]
                """, outline.render());
    }

    @Test
    void theFirstMatchOfARootLocatorIsOutlined() {
        WebElement first = mock(WebElement.class);
        WebElement second = mock(WebElement.class);
        when(driver.findElements(By.cssSelector("form"))).thenReturn(List.of(first, second));
        when(js.executeScript(anyString(), eq(first), eq(5))).thenReturn(Map.of("lines", List.of(), "listed", 0L));

        assertEquals(2, outliner.outline(By.cssSelector("form"), 5).rootMatches());
    }

    @Test
    void aRootLocatorThatMatchesNothingFailsLikeFindElement() {
        when(driver.findElements(By.id("nope"))).thenReturn(List.of());

        assertThrows(NoSuchElementException.class, () -> outliner.outline(By.id("nope"), 5));
    }

    @Test
    void groupsShowTheirElementOnceAndItemsWithoutALocatorSaySo() {
        PageOutliner.Line nav = new PageOutliner.Line(PageOutliner.Line.Type.GROUP, 0, "nav", "nav.navbar", "",
                null, null, 0, 0, List.of());
        PageOutliner.Line search = new PageOutliner.Line(PageOutliner.Line.Type.GROUP, 1, "search", "div#find",
                "Find batch", null, null, 0, 0, List.of());
        PageOutliner.Line first = new PageOutliner.Line(PageOutliner.Line.Type.ITEM, 2, "button", "", "Go",
                null, "By.xpath(\"//button[normalize-space()='Go']\")", 2, 0, List.of("disabled"));
        PageOutliner.Line none = new PageOutliner.Line(PageOutliner.Line.Type.ITEM, 0, "div", "", "",
                null, null, 0, 0, List.of());

        assertEquals("nav.navbar:", nav.render());
        assertEquals("  search div#find \"Find batch\":", search.render());
        assertEquals("    button \"Go\" By.xpath(\"//button[normalize-space()='Go']\") (2 matches, first) [disabled]",
                first.render());
        assertEquals("div (no locator found; getPageElements describes it)", none.render());
    }
}
