package com.voltajeba.selenium.mcp.webdriver;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.Map;

/**
 * Decides whether an element can actually be clicked: displayed, enabled, <em>and not covered by
 * another element</em> such as a loading overlay.
 * <p>
 * Selenium's own {@code elementToBeClickable} stops at displayed + enabled, which is why a click on an
 * element it calls clickable can still fail with {@code ElementClickInterceptedException}. The covered
 * check asks the page which element sits at the target's centre - the point WebDriver clicks - via
 * {@code elementFromPoint}, and reports what is on top when it isn't the target or inside it.
 * <p>
 * The check is a JavaScript function, {@link #STATE_FN}, shared with {@link PageSourceInspector} so
 * element listings report the same flags.
 */
public class ClickabilityChecker {

    /**
     * Defines {@code isInteractive(el)} and {@code interactState(el, scroll)}. The latter returns
     * {@code {visible, enabled, clickable[, coveredBy][, offscreen]}}. An element whose centre is outside
     * the viewport is scrolled to when {@code scroll} is true (as a click would); otherwise it is reported
     * {@code offscreen} with {@code clickable} left out, since what covers it can't be known unscrolled.
     */
    static final String STATE_FN = """
            var INTERACTIVE_TAGS = {A: 1, BUTTON: 1, INPUT: 1, SELECT: 1, TEXTAREA: 1, OPTION: 1, SUMMARY: 1};
            var INTERACTIVE_ROLES = {button: 1, link: 1, menuitem: 1, tab: 1, option: 1, checkbox: 1, radio: 1, 'switch': 1};

            function isInteractive(el) {
                if (INTERACTIVE_TAGS[el.tagName]) return el.tagName !== 'A' || el.hasAttribute('href') || el.hasAttribute('onclick');
                if (INTERACTIVE_ROLES[el.getAttribute('role')]) return true;
                return el.hasAttribute('onclick') || (el.hasAttribute('tabindex') && el.tabIndex >= 0);
            }

            function shortDescription(e) {
                var d = e.tagName.toLowerCase();
                if (e.id) d += '#' + e.id;
                var cls = typeof e.className === 'string' ? e.className.trim().split(/\\s+/).slice(0, 3) : [];
                if (cls.length && cls[0]) d += '.' + cls.join('.');
                return d;
            }

            function interactState(el, scroll) {
                var cs = window.getComputedStyle(el);
                var r = el.getBoundingClientRect();
                var visible = r.width > 0 && r.height > 0 && cs.visibility !== 'hidden'
                    && cs.visibility !== 'collapse' && parseFloat(cs.opacity) > 0;
                var enabled = !el.matches(':disabled') && el.getAttribute('aria-disabled') !== 'true'
                    && !el.closest('[inert]');
                var state = {visible: visible, enabled: enabled};
                if (!visible || !enabled) {
                    state.clickable = false;
                    return state;
                }
                var cx = r.left + r.width / 2, cy = r.top + r.height / 2;
                if (cx < 0 || cy < 0 || cx >= window.innerWidth || cy >= window.innerHeight) {
                    if (!scroll) {
                        state.offscreen = true;
                        return state;
                    }
                    el.scrollIntoView({block: 'center', inline: 'center'});
                    r = el.getBoundingClientRect();
                    cx = r.left + r.width / 2;
                    cy = r.top + r.height / 2;
                }
                var root = el.getRootNode();
                var hit = (root.elementFromPoint ? root : document).elementFromPoint(cx, cy);
                state.clickable = !hit || hit === el || el.contains(hit);
                if (!state.clickable) state.coveredBy = shortDescription(hit);
                return state;
            }
            """;

    /**
     * What counts as a loading indicator when it covers a target. No bare {@code .overlay} or
     * {@code .backdrop}: a modal's backdrop covers the page behind it for as long as the modal is open.
     */
    static final String LOADING_SELECTOR = "[aria-busy=true], [role=progressbar], .loading, .loader, .spinner, "
            + ".spinner-border, .spinner-grow, .loading-overlay, .blockUI";

    /**
     * Defines {@code loadingCss(el)}: a CSS selector for an element matching {@link #LOADING_SELECTOR} - its id,
     * else the class or attribute that made it one. Needs {@link FeedbackObserver#CSS_FN}; shared with the
     * {@link FeedbackObserver}, so a loading indicator is named the same way in both.
     */
    static final String LOADING_CSS_FN = """
            var LOADING_CLASSES = ['loading-overlay', 'loading', 'loader', 'spinner-border', 'spinner-grow',
                'spinner', 'blockUI'];

            function loadingCss(el) {
                var id = stableId(el);
                if (id) return id;
                for (var i = 0; i < LOADING_CLASSES.length; i++) {
                    if (el.classList.contains(LOADING_CLASSES[i])) return '.' + LOADING_CLASSES[i];
                }
                if (el.getAttribute('role') === 'progressbar') return "[role='progressbar']";
                return "[aria-busy='true']";
            }
            """;

    /**
     * Defines {@code describeCover(el, state)}, which adds {@code cover: {kind, element, css}} to a covered
     * {@code state} when the element on top is, or is inside, a toast ({@link FeedbackObserver#SELECTOR}) or a
     * loading indicator ({@link #LOADING_SELECTOR}) that doesn't also hold the target. Such covers usually go
     * by themselves, and the report says which element to wait for.
     * <p>
     * A reporting script: it is kept out of {@link #STATE_FN}, which ships in the generated {@code Waits} helper.
     */
    static final String COVER_FN = "var COVER_KINDS = [['toast', " + AutoWaiter.jsString(FeedbackObserver.SELECTOR)
            + "], ['loading indicator', " + AutoWaiter.jsString(LOADING_SELECTOR) + "]];\n"
            + FeedbackObserver.CSS_FN + LOADING_CSS_FN + """
            function describeCover(el, state) {
                var r = el.getBoundingClientRect();
                var root = el.getRootNode();
                var hit = (root.elementFromPoint ? root : document)
                    .elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
                if (!hit || hit === el || el.contains(hit)) return;
                for (var i = 0; i < COVER_KINDS.length; i++) {
                    var cover = hit.closest(COVER_KINDS[i][1]);
                    if (cover && !cover.contains(el)) {
                        state.cover = {kind: COVER_KINDS[i][0], element: shortDescription(cover),
                            css: i === 0 ? locatorCss(cover) : loadingCss(cover)};
                        return;
                    }
                }
            }
            """;

    private static final String CHECK_JS = STATE_FN + COVER_FN
            + "var state = interactState(arguments[0], true);\n"
            + "if (state.coveredBy) describeCover(arguments[0], state);\n"
            + "return state;";

    /**
     * An element on top that is likely to go by itself.
     *
     * @param kind    {@code "toast"} or {@code "loading indicator"}
     * @param element a short description ({@code tag#id.class}) of the toast or indicator, which may be an
     *                ancestor of the element actually on top
     * @param css     a CSS selector for it, to wait for it to go
     */
    public record Cover(String kind, String element, String css) {

        /**
         * @return e.g. {@code toast div.Toastify__toast, likely transient: wait until
         * invisibilityOfElementLocated(By.cssSelector(".Toastify__toast")) first}
         */
        public String describe(String coveredBy) {
            String what = element.equals(coveredBy) ? "a " + kind : "inside " + kind + " " + element;
            return what + ", likely transient: wait until invisibilityOfElementLocated(By.cssSelector("
                    + Locators.javaString(css) + ")) first";
        }
    }

    /**
     * @param coveredBy a short description ({@code tag#id.class}) of the element on top, or {@code null}
     * @param cover     the toast or loading indicator that element belongs to, or {@code null}
     */
    public record Clickability(boolean visible, boolean enabled, boolean clickable, String coveredBy, Cover cover) {

        public Clickability(boolean visible, boolean enabled, boolean clickable, String coveredBy) {
            this(visible, enabled, clickable, coveredBy, null);
        }

        /**
         * @return {@code "true"}, or {@code "false"} with the reason, e.g. {@code "false: covered by div.loader"}
         */
        public String describe() {
            if (clickable) return "true";
            if (!visible) return "false: not displayed";
            if (!enabled) return "false: disabled";
            return "false: covered by " + coveredDescription();
        }

        /**
         * @return what covered the element, and when it is a toast or loading indicator, the wait for it to go;
         * {@code null} when nothing did
         */
        public String coveredDescription() {
            if (coveredBy == null) return null;
            return cover == null ? coveredBy : coveredBy + " (" + cover.describe(coveredBy) + ")";
        }
    }

    private final WebDriver driver;

    public ClickabilityChecker(WebDriver driver) {
        this.driver = driver;
    }

    /**
     * Checks {@code element}, scrolling it into view first if its centre is outside the viewport.
     */
    public Clickability check(WebElement element) {
        Map<?, ?> state = (Map<?, ?>) ((JavascriptExecutor) driver).executeScript(CHECK_JS, element);
        return new Clickability(
                Boolean.TRUE.equals(state.get("visible")),
                Boolean.TRUE.equals(state.get("enabled")),
                Boolean.TRUE.equals(state.get("clickable")),
                (String) state.get("coveredBy"),
                cover(state.get("cover")));
    }

    static Cover cover(Object value) {
        if (!(value instanceof Map<?, ?> map)) return null;
        return new Cover((String) map.get("kind"), (String) map.get("element"), (String) map.get("css"));
    }

    public Clickability check(By locator) {
        return check(driver.findElement(locator));
    }
}
