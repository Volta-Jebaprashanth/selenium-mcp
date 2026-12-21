package com.voltajeba.selenium.mcp.webdriver;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Covers the Java side of {@link MatchInspector}: which elements reach the one script, which match the step
 * used, and that the implicit wait is restored. What the script reports from a real page is covered by
 * {@code ChromeIntegrationTest}.
 */
class MatchInspectorTest {

    private final WebDriver driver = mock(WebDriver.class,
            withSettings().extraInterfaces(JavascriptExecutor.class).defaultAnswer(RETURNS_DEEP_STUBS));
    private final JavascriptExecutor js = (JavascriptExecutor) driver;
    private final LocatorSuggester suggester = mock(LocatorSuggester.class);
    private final MatchInspector inspector = new MatchInspector(driver, suggester);
    private final WebElement hidden = mock(WebElement.class);
    private final WebElement covered = mock(WebElement.class);
    private final WebElement clickable = mock(WebElement.class);
    private final By locator = By.id("jobCode");

    MatchInspectorTest() {
        when(driver.findElements(locator)).thenReturn(List.of(hidden, covered, clickable));
        when(hidden.isDisplayed()).thenReturn(false);
        when(covered.isDisplayed()).thenReturn(true);
        when(clickable.isDisplayed()).thenReturn(true);
        when(js.executeScript(anyString(), eq(List.of(hidden, covered, clickable)))).thenReturn(Map.of(
                "modal", "div#batch.modal.show",
                "matches", List.of(
                        state(false, null, null),
                        state(true, "div.modal-header", "behind"),
                        state(true, null, "in"))));
    }

    @Test
    void everyMatchIsCheckedInOneScriptAndTheFirstIsTheOneUsed() {
        MatchInspector.Matches matches = inspector.inspect(locator, Duration.ZERO);

        verify(js, times(1)).executeScript(anyString(), eq(List.of(hidden, covered, clickable)));
        assertEquals(3, matches.count());
        assertEquals(0, matches.used());
        assertEquals("div#batch.modal.show", matches.openModal());
        assertFalse(matches.usedMatch().visible());
        MatchInspector.Match second = matches.matches().get(1);
        assertTrue(second.visible());
        assertFalse(second.clickable());
        assertEquals("div.modal-header", second.coveredBy());
        assertTrue(second.behindModal());
        assertTrue(matches.matches().get(2).inModal());
        assertTrue(matches.matches().get(2).clickable());
    }

    @Test
    void indexAndVisibleOnlyAreDroppedFromTheLocatorButTellWhichMatchWasUsed() {
        MatchInspector.Matches visible = inspector.inspect(new FilteredBy(locator, null, true), Duration.ZERO);
        assertEquals(locator, visible.locator());
        assertEquals(1, visible.used());
        assertTrue(visible.visibleOnly());
        assertNull(visible.index());

        MatchInspector.Matches secondVisible = inspector.inspect(new FilteredBy(locator, 1, true), Duration.ZERO);
        assertEquals(2, secondVisible.used());
        assertEquals(1, secondVisible.index());

        assertEquals(-1, inspector.inspect(new FilteredBy(locator, 5, false), Duration.ZERO).used());
    }

    @Test
    void onlyTheLikelyTargetGetsASuggestionAndOnlyAUniqueOne() {
        LocatorSuggester.Suggestion unique = new LocatorSuggester.Suggestion(
                "By.cssSelector(\"#batch #jobCode\")", "css", "#batch #jobCode", 1, 0);
        when(suggester.suggest(clickable)).thenReturn(unique);

        assertEquals(unique, inspector.inspect(locator, Duration.ZERO).suggestion());
        verify(suggester, never()).suggest(hidden);
        verify(suggester, never()).suggest(covered);

        when(suggester.suggest(clickable)).thenReturn(new LocatorSuggester.Suggestion(
                "By.name(\"job\")", "name", "job", 2, 0));
        assertNull(inspector.inspect(locator, Duration.ZERO).suggestion());

        when(suggester.suggest(clickable)).thenThrow(new IllegalStateException("gone"));
        assertEquals(3, inspector.inspect(locator, Duration.ZERO).count(), "the states are reported without it");
    }

    @Test
    void aSingleMatchNeedsNoScript() {
        when(driver.findElements(By.id("save"))).thenReturn(List.of(clickable));

        MatchInspector.Matches matches = inspector.inspect(By.id("save"), Duration.ZERO);

        assertEquals(1, matches.count());
        assertFalse(matches.ambiguous());
        assertTrue(matches.matches().isEmpty());
        verify(js, never()).executeScript(anyString(), any());
        verify(driver, never()).manage();
    }

    @Test
    void anImplicitWaitIsTurnedOffForTheLookupAndRestored() {
        when(driver.findElements(By.id("missing"))).thenReturn(List.of());

        assertEquals(0, inspector.inspect(By.id("missing"), Duration.ofSeconds(4)).count());

        var timeouts = driver.manage().timeouts();
        var order = inOrder(timeouts, driver);
        order.verify(timeouts).implicitlyWait(Duration.ZERO);
        order.verify(driver).findElements(By.id("missing"));
        order.verify(timeouts).implicitlyWait(Duration.ofSeconds(4));
    }

    private static Map<String, Object> state(boolean visible, String coveredBy, String modal) {
        Map<String, Object> state = new HashMap<>();
        state.put("visible", visible);
        state.put("enabled", true);
        state.put("clickable", visible && coveredBy == null);
        if (coveredBy != null) state.put("coveredBy", coveredBy);
        if (modal != null) state.put("modal", modal);
        return state;
    }
}
