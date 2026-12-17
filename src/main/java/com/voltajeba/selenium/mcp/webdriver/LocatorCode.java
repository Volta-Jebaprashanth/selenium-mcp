package com.voltajeba.selenium.mcp.webdriver;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.util.List;

/**
 * Gives the {@code By} a test can paste for the element a step acts on, so an action's result can show the
 * Java line for that step.
 * <p>
 * A plain {@code id}, {@code name}, {@code css}, {@code xpath}, {@code className}, {@code linkText},
 * {@code partialLinkText} or {@code tagName} locator is its own answer: {@code driver.findElement} in the test
 * finds what the step found. The rest have no short Java form: {@code text}/{@code partialText}/{@code label}
 * are XPath hundreds of characters long, and {@code index}/{@code visibleOnly} would print as
 * {@code findElements(...).get(n)}, the fragile locator the duplicate-match note steers away from. For those
 * the element is found and {@link LocatorSuggester} proposes a locator, which is used only if the element is
 * its <em>first</em> match, so that {@code findElement} with it reaches the same element. Otherwise there is no
 * answer, rather than a long or wrong one.
 * <p>
 * It only reads the page, and runs before the step, so it describes the element the step is about to use.
 */
public class LocatorCode {

    /**
     * @param by      the Java source, e.g. {@code By.id("save")}
     * @param matches how many elements it matches, when that was counted (a suggested locator); 0 when the
     *                step's own locator was used as it is
     */
    public record Source(String by, int matches) {

        /**
         * @return whether the locator is known to match more than this element (it is the first match)
         */
        public boolean ambiguous() {
            return matches > 1;
        }
    }

    private final WebDriver driver;
    private final LocatorSuggester suggester;

    public LocatorCode(WebDriver driver, LocatorSuggester suggester) {
        this.driver = driver;
        this.suggester = suggester;
    }

    /**
     * @param locator      the step's locator, as {@link Locators#toBy(String, String, Integer, boolean)} built it
     * @param locatorType  its strategy name
     * @param locatorValue its value
     * @param implicitWait the session's implicit wait, turned off for the lookup
     * @return a pasteable locator for the element the step uses, or {@code null} if there is none (or the
     * element isn't on the page yet)
     */
    public Source forStep(By locator, String locatorType, String locatorValue, Duration implicitWait) {
        String own = Locators.javaSource(locatorType, locatorValue);
        FilteredBy filtered = locator instanceof FilteredBy f ? f : null;
        if (own != null && filtered == null) {
            return new Source(own, 0);
        }
        By base = filtered == null ? locator : filtered.base();
        List<WebElement> found = MatchInspector.findWithoutWaiting(driver, base, implicitWait);
        int position = filtered == null ? (found.isEmpty() ? -1 : 0) : filtered.position(found);
        if (position < 0) {
            return null;
        }
        if (position == 0 && own != null) {
            // e.g. visibleOnly where the first match is the visible one: the plain locator finds it too
            return new Source(own, 0);
        }
        LocatorSuggester.Suggestion suggestion = suggester.suggest(found.get(position));
        if (suggestion == null || suggestion.index() != 0) {
            return null;
        }
        return new Source(suggestion.by(), suggestion.matches());
    }
}
