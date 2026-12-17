package com.voltajeba.selenium.mcp.webdriver;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Covers which locator {@link LocatorCode} gives a step: its own when it is pasteable, otherwise a suggestion,
 * and only one that finds the step's element first. Real pages are covered by {@code ChromeIntegrationTest}.
 */
class LocatorCodeTest {

    private final WebDriver driver = mock(WebDriver.class, withSettings().extraInterfaces(JavascriptExecutor.class));
    private final LocatorSuggester suggester = mock(LocatorSuggester.class);
    private final LocatorCode code = new LocatorCode(driver, suggester);
    private final Locators locators = new Locators();
    private final WebElement first = mock(WebElement.class);
    private final WebElement second = mock(WebElement.class);

    @Test
    void aPasteableLocatorIsItsOwnAnswerWithoutTouchingThePage() {
        LocatorCode.Source source = code.forStep(By.id("jobCode"), "id", "jobCode", Duration.ZERO);

        assertEquals(new LocatorCode.Source("By.id(\"jobCode\")", 0), source);
        assertFalse(source.ambiguous());
        verifyNoInteractions(driver, suggester);
    }

    @Test
    void aTextLocatorGetsASuggestionForItsFirstMatch() {
        By text = locators.toBy("text", "Go");
        when(driver.findElements(text)).thenReturn(List.of(first, second));
        when(suggester.suggest(first)).thenReturn(
                new LocatorSuggester.Suggestion("By.cssSelector(\"#panel button\")", "css", "#panel button", 1, 0));

        assertEquals("By.cssSelector(\"#panel button\")", code.forStep(text, "text", "Go", Duration.ZERO).by());
    }

    @Test
    void aSuggestionThatFindsAnotherElementFirstIsNotUsed() {
        By text = locators.toBy("text", "Go");
        when(driver.findElements(text)).thenReturn(List.of(first));
        when(suggester.suggest(first)).thenReturn(
                new LocatorSuggester.Suggestion("By.xpath(\"//button[.='Go']\")", "xpath", "//button[.='Go']", 2, 1));

        assertNull(code.forStep(text, "text", "Go", Duration.ZERO));
    }

    @Test
    void anAmbiguousSuggestionThatFindsTheElementFirstIsUsedAndSaysSo() {
        By text = locators.toBy("text", "Go");
        when(driver.findElements(text)).thenReturn(List.of(first));
        when(suggester.suggest(first)).thenReturn(
                new LocatorSuggester.Suggestion("By.xpath(\"//button[.='Go']\")", "xpath", "//button[.='Go']", 2, 0));

        LocatorCode.Source source = code.forStep(text, "text", "Go", Duration.ZERO);
        assertTrue(source.ambiguous());
        assertEquals(2, source.matches());
    }

    @Test
    void anIndexIsReplacedByALocatorForThatMatch() {
        By indexed = locators.toBy("id", "jobCode", 1, false);
        when(driver.findElements(By.id("jobCode"))).thenReturn(List.of(first, second));
        when(suggester.suggest(second)).thenReturn(
                new LocatorSuggester.Suggestion("By.cssSelector(\"#batch #jobCode\")", "css", "#batch #jobCode", 1, 0));

        assertEquals("By.cssSelector(\"#batch #jobCode\")", code.forStep(indexed, "id", "jobCode", Duration.ZERO).by());
    }

    @Test
    void visibleOnlyWhoseFirstMatchIsVisibleKeepsThePlainLocator() {
        By visible = locators.toBy("css", ".b", null, true);
        when(first.isDisplayed()).thenReturn(true);
        when(driver.findElements(By.cssSelector(".b"))).thenReturn(List.of(first, second));

        assertEquals("By.cssSelector(\".b\")", code.forStep(visible, "css", ".b", Duration.ZERO).by());
        verify(suggester, never()).suggest(any(WebElement.class));
    }

    @Test
    void anElementNotThereYetHasNoAnswer() {
        By text = locators.toBy("text", "Later");
        when(driver.findElements(text)).thenReturn(List.of());

        assertNull(code.forStep(text, "text", "Later", Duration.ZERO));
        verifyNoInteractions(suggester);
    }
}
