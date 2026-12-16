package com.voltajeba.selenium.mcp.webdriver;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Covers the Java side of {@link LocatorSuggester}: every element goes to one script, and its results come back
 * in order. Which locator the script picks on a real page is covered by {@code ChromeIntegrationTest}.
 */
class LocatorSuggesterTest {

    private final WebDriver driver = mock(WebDriver.class, withSettings().extraInterfaces(JavascriptExecutor.class));
    private final JavascriptExecutor js = (JavascriptExecutor) driver;
    private final LocatorSuggester suggester = new LocatorSuggester(driver);

    @Test
    void everyElementGoesToOneScriptAndComesBackInOrder() {
        WebElement save = mock(WebElement.class);
        WebElement shadow = mock(WebElement.class);
        WebElement field = mock(WebElement.class);
        when(js.executeScript(anyString(), eq(List.of(save, shadow, field)))).thenReturn(Arrays.asList(
                Map.of("by", "By.id(\"save\")", "type", "id", "value", "save", "matches", 1L, "index", 0L),
                null,
                Map.of("by", "By.id(\"jobCode\")", "type", "id", "value", "jobCode", "matches", 2L, "index", 1L)));

        List<LocatorSuggester.Suggestion> out = suggester.suggest(List.of(save, shadow, field));

        assertEquals(new LocatorSuggester.Suggestion("By.id(\"save\")", "id", "save", 1, 0), out.get(0));
        assertTrue(out.get(0).unique());
        assertNull(out.get(1));
        assertFalse(out.get(2).unique());
        assertEquals(1, out.get(2).index());
        verify(js, times(1)).executeScript(anyString(), eq(List.of(save, shadow, field)));
    }

    @Test
    void noElementsMakeNoScriptCall() {
        assertEquals(List.of(), suggester.suggest(List.of()));
        verifyNoInteractions(driver);
    }
}
