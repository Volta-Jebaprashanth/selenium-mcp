package com.voltajeba.selenium.mcp.webdriver;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class ClickabilityCheckerTest {

    private final WebDriver driver = mock(WebDriver.class, withSettings().extraInterfaces(JavascriptExecutor.class));
    private final WebElement element = mock(WebElement.class);
    private final ClickabilityChecker checker = new ClickabilityChecker(driver);

    @Test
    void aToastOnTopIsNamedWithTheWaitForItToGo() {
        returns(Map.of("visible", true, "enabled", true, "clickable", false,
                "coveredBy", "div.Toastify__toast-body",
                "cover", Map.of("kind", "toast", "element", "div.Toastify__toast", "css", ".Toastify__toast")));

        ClickabilityChecker.Clickability state = checker.check(element);

        assertEquals(new ClickabilityChecker.Cover("toast", "div.Toastify__toast", ".Toastify__toast"), state.cover());
        assertEquals("div.Toastify__toast-body", state.coveredBy());
        assertEquals("false: covered by div.Toastify__toast-body (inside toast div.Toastify__toast, likely transient: "
                + "wait until invisibilityOfElementLocated(By.cssSelector(\".Toastify__toast\")) first)", state.describe());
    }

    @Test
    void aCoverThatIsTheIndicatorItselfIsNotNamedTwice() {
        returns(Map.of("visible", true, "enabled", true, "clickable", false, "coveredBy", "div#busy.loading",
                "cover", Map.of("kind", "loading indicator", "element", "div#busy.loading", "css", "#busy")));

        assertEquals("false: covered by div#busy.loading (a loading indicator, likely transient: wait until "
                + "invisibilityOfElementLocated(By.cssSelector(\"#busy\")) first)", checker.check(element).describe());
    }

    @Test
    void anyOtherCoverIsNamedAsBefore() {
        returns(Map.of("visible", true, "enabled", true, "clickable", false, "coveredBy", "div.modal-backdrop"));

        ClickabilityChecker.Clickability state = checker.check(element);

        assertNull(state.cover());
        assertEquals("false: covered by div.modal-backdrop", state.describe());
        assertEquals("div.modal-backdrop", state.coveredDescription());
    }

    @Test
    void anUncoveredElementHasNoCoverDescription() {
        returns(Map.of("visible", true, "enabled", true, "clickable", true));

        assertNull(checker.check(element).coveredDescription());
        assertEquals("true", checker.check(element).describe());
    }

    @Test
    void theCoverReportStaysOutOfTheScriptTheWaitsHelperShips() {
        assertFalse(ClickabilityChecker.STATE_FN.contains("describeCover"));
        assertTrue(ClickabilityChecker.COVER_FN.contains(".Toastify__toast"));
        assertTrue(ClickabilityChecker.COVER_FN.contains("function locatorCss"));
    }

    private void returns(Map<String, Object> state) {
        when(((JavascriptExecutor) driver).executeScript(anyString(), eq(element))).thenReturn(state);
    }
}
