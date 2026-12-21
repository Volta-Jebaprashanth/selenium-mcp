package com.voltajeba.selenium.mcp.webdriver;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Tells how many elements a locator matches and, when it is more than one, the state of each: hidden,
 * disabled, covered and by what, offscreen, inside or behind the open dialog. A plain Selenium step acts on
 * the first match, which on a page with a popup is often a duplicate behind it; this is how the agent
 * learns that, and which index or scope reaches the element it meant.
 * <p>
 * It only reads. Every match goes to one script that checks it with {@code interactState(el, false)}, so
 * nothing is scrolled, and a match whose centre is outside the viewport is reported {@code offscreen}.
 * {@link LocatorSuggester} then proposes a locator for the match the step most likely meant.
 * The modal detection comes from {@link ModalScope#MODAL_FN}, a reporting script that is not part of the
 * generated {@code Waits} helper.
 */
public class MatchInspector {

    private static final String SCRIPT = ClickabilityChecker.STATE_FN + ModalScope.MODAL_FN + """
            var els = arguments[0], modal = findOpenModal(), states = [];
            for (var i = 0; i < els.length; i++) {
                var s = interactState(els[i], false);
                var p = modalPosition(els[i], modal);
                if (p) s.modal = p;
                states.push(s);
            }
            return {modal: modal ? shortDescription(modal) : null, matches: states};
            """;

    /**
     * One match's state, from the {@link ClickabilityChecker} definition.
     *
     * @param clickable false when {@code offscreen}, since what covers it can't be known without scrolling
     * @param modal     {@code "in"}, {@code "behind"} or {@code null} (no open modal, or the match contains it)
     */
    public record Match(boolean visible, boolean enabled, boolean clickable, String coveredBy, boolean offscreen,
                        String modal) {

        public boolean inModal() {
            return "in".equals(modal);
        }

        public boolean behindModal() {
            return "behind".equals(modal);
        }
    }

    /**
     * @param locator    the locator without any {@code index}/{@code visibleOnly} narrowing: what a test's
     *                   {@code By} would be
     * @param index      the {@code index} the step was given, or {@code null}
     * @param count      how many elements {@code locator} matches
     * @param used       the position of the match the step uses (what {@code findElement} returns), or -1 if
     *                   none does; only known when {@code count > 1}
     * @param openModal  a short description of the open modal, or {@code null}
     * @param matches    each match's state, in document order; empty unless {@code count > 1}
     * @param suggestion a locator that finds only the {@link #likelyTarget()}, or {@code null} if there is none
     */
    public record Matches(By locator, Integer index, boolean visibleOnly, int count, int used, String openModal,
                          List<Match> matches, LocatorSuggester.Suggestion suggestion) {

        public boolean ambiguous() {
            return count > 1;
        }

        /**
         * @return the state of the match the step uses, or {@code null}
         */
        public Match usedMatch() {
            return used >= 0 && used < matches.size() ? matches.get(used) : null;
        }

        /**
         * @return the position of the match the step most likely meant: inside the open dialog if there is one,
         * clickable rather than merely visible; -1 if none is visible
         */
        public int likelyTarget() {
            if (openModal != null) {
                int inModal = first(m -> m.inModal() && m.clickable());
                if (inModal < 0) inModal = first(m -> m.inModal() && m.visible());
                if (inModal >= 0) return inModal;
            }
            int clickable = first(Match::clickable);
            if (clickable >= 0) return clickable;
            int onscreen = first(m -> m.visible() && m.enabled() && m.coveredBy() == null);
            return onscreen >= 0 ? onscreen : first(Match::visible);
        }

        /**
         * @return the position of the first match {@code test} accepts, or -1
         */
        public int first(Predicate<Match> test) {
            for (int i = 0; i < matches.size(); i++) {
                if (test.test(matches.get(i))) return i;
            }
            return -1;
        }

        Matches suggesting(LocatorSuggester.Suggestion locatorForTarget) {
            return new Matches(locator, index, visibleOnly, count, used, openModal, matches, locatorForTarget);
        }
    }

    private final WebDriver driver;
    private final LocatorSuggester suggester;

    public MatchInspector(WebDriver driver, LocatorSuggester suggester) {
        this.driver = driver;
        this.suggester = suggester;
    }

    /**
     * Finds {@code locator}'s matches without its {@code index}/{@code visibleOnly} narrowing, and checks
     * each one if there are several.
     *
     * @param implicitWait the session's implicit wait; if it isn't zero it is turned off for the lookup and
     *                     restored afterwards, so a locator that matches nothing doesn't wait a second time
     */
    public Matches inspect(By locator, Duration implicitWait) {
        FilteredBy filtered = locator instanceof FilteredBy f ? f : null;
        By base = filtered == null ? locator : filtered.base();
        Integer index = filtered == null ? null : filtered.index();
        boolean visibleOnly = filtered != null && filtered.visibleOnly();

        List<WebElement> found = findWithoutWaiting(driver, base, implicitWait);
        if (found.size() < 2) {
            return new Matches(base, index, visibleOnly, found.size(), found.isEmpty() ? -1 : 0, null, List.of(), null);
        }
        int used = filtered == null ? 0 : filtered.position(found);
        Map<?, ?> result = (Map<?, ?>) ((JavascriptExecutor) driver).executeScript(SCRIPT, found);
        List<Match> matches = new ArrayList<>();
        for (Object item : (List<?>) result.get("matches")) {
            Map<?, ?> state = (Map<?, ?>) item;
            matches.add(new Match(
                    Boolean.TRUE.equals(state.get("visible")),
                    Boolean.TRUE.equals(state.get("enabled")),
                    Boolean.TRUE.equals(state.get("clickable")),
                    (String) state.get("coveredBy"),
                    Boolean.TRUE.equals(state.get("offscreen")),
                    (String) state.get("modal")));
        }
        Matches inspected = new Matches(base, index, visibleOnly, found.size(), used, (String) result.get("modal"),
                List.copyOf(matches), null);
        int target = inspected.likelyTarget();
        return target < 0 ? inspected : inspected.suggesting(uniqueLocator(found.get(target)));
    }

    private LocatorSuggester.Suggestion uniqueLocator(WebElement element) {
        try {
            LocatorSuggester.Suggestion suggestion = suggester.suggest(element);
            return suggestion != null && suggestion.unique() ? suggestion : null;
        } catch (RuntimeException e) {
            // e.g. the element has gone since; the states are still worth reporting
            return null;
        }
    }

    /**
     * @return {@code base}'s matches, with the implicit wait turned off for the lookup if it isn't zero, so a
     * reporting check on a locator that matches nothing doesn't wait as long as the step itself
     */
    static List<WebElement> findWithoutWaiting(WebDriver driver, By base, Duration implicitWait) {
        if (implicitWait.isZero()) {
            return driver.findElements(base);
        }
        driver.manage().timeouts().implicitlyWait(Duration.ZERO);
        try {
            return driver.findElements(base);
        } finally {
            driver.manage().timeouts().implicitlyWait(implicitWait);
        }
    }
}
