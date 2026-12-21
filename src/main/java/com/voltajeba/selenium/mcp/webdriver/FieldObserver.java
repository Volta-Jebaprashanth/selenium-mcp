package com.voltajeba.selenium.mcp.webdriver;

import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Notices the form fields the page itself fills in, changes or clears around each action, such as a number the
 * app generates once another field loses focus. A test that uses such a value has to wait for it, and nothing
 * else in a step's result says so.
 * <p>
 * {@link AutoWaiter} calls {@link #beforeStep} and {@link #afterStep} around every action. Each compares the
 * visible text fields and selects with how they were at the check before, and remembers them for the next one, so
 * the first finds what changed since the previous step returned (under {@link AutoWaitSettings#NONE}, a value
 * that follows a response usually lands there) and the second what changed while the step ran. The field the step
 * acted on is left out. A field the page replaced with a new element is compared by its id or name.
 * <p>
 * The comparison is one short script. A second one, which finds locators, runs only when a field changed. Values
 * stay in the page until then. A password field is never reported, also once it is switched to plain text, and
 * the value of a field that looks sensitive, or that repeats a password, is left out.
 * <p>
 * Only checks that follow each other on the same page are compared: a page load, a switch to another frame or
 * window, or a step whose page couldn't be read starts afresh. This is reporting only, like
 * {@link FeedbackObserver}: it isn't part of the generated {@code Waits} helper, changes nothing a user would
 * see, and must not run while a JavaScript alert is open ({@link AutoWaiter} checks).
 */
public class FieldObserver {

    static final int MAX_LISTED = 5;

    /**
     * Compares the fields with those of the check named {@code expected}, if that is the page's last one, and
     * returns how many changed. {@code target} is the element the step acted on; {@code keys} says it was
     * whatever had the focus. {@code targetGone} says the target has left the page: then a field that was
     * replaced may be the target, and isn't reported.
     */
    static final String CHECK_JS = """
            var token = arguments[0], expected = arguments[1], target = arguments[2];
            var keys = arguments[3], targetGone = arguments[4];
            var old = window.__seleniumMcpFields;
            var secrets = old ? old.secrets : new WeakSet();
            var untracked = /^(button|submit|reset|image|checkbox|radio|file|hidden|range|color)$/i;

            function valueOf(el) {
                if (el.tagName !== 'SELECT' || !el.multiple) return el.value;
                return Array.prototype.map.call(el.selectedOptions, function (o) { return o.value; }).join(',');
            }

            var fields = [], keyCount = {};
            var all = document.querySelectorAll('input, textarea, select');
            for (var i = 0; i < all.length; i++) {
                var el = all[i];
                if (el.tagName === 'INPUT') {
                    if (el.type === 'password') secrets.add(el);
                    if (untracked.test(el.type)) continue;
                }
                if (secrets.has(el)) continue;
                var name = el.id || el.getAttribute('name') || '';
                var key = el.tagName + ' ' + name;
                keyCount[key] = (keyCount[key] || 0) + 1;
                fields.push({el: el, key: key, named: !!name, value: valueOf(el),
                    shown: el.getClientRects().length > 0 && getComputedStyle(el).visibility === 'visible'});
            }

            var changed = [];
            if (expected && old && old.token === expected) {
                if (keys) {
                    target = old.focused;
                    targetGone = !!target && !target.isConnected;
                }
                if (target && target.tagName === 'OPTION') target = target.closest('select');
                if (target && target.tagName === 'LABEL') target = target.control;
                var byElement = new Map(), replaced = {};
                old.fields.forEach(function (f) {
                    byElement.set(f.el, f);
                    if (f.named && !f.el.isConnected) replaced[f.key] = replaced[f.key] ? 'several' : f;
                });
                fields.forEach(function (f) {
                    if (f.el === target || !f.shown) return;
                    var was = byElement.get(f.el);
                    if (!was && !targetGone && keyCount[f.key] === 1 && replaced[f.key] !== 'several') {
                        was = replaced[f.key];
                    }
                    if (was && was.shown && was.value !== f.value) changed.push({el: f.el, wasEmpty: !was.value});
                });
            }
            window.__seleniumMcpFields = {token: token, fields: fields, secrets: secrets,
                focused: document.activeElement, changed: changed};
            return changed.length;
            """;

    /**
     * Describes the first fields the last check found changed.
     */
    private static final String DESCRIBE_JS = ClickabilityChecker.STATE_FN + ModalScope.MODAL_FN
            + LocatorSuggester.SUGGEST_FN + """
            var state = window.__seleniumMcpFields, max = arguments[0];
            if (!state) return [];
            var changed = state.changed;
            state.changed = [];
            var sensitive = new RegExp('pass(word|wd|code|phrase)|pwd|secret|token|otp|one-time|cvv|cvc|csc|ssn|iban|'
                + 'cc-|card.?(no|num)', 'i');
            var secretValues = Array.prototype.filter.call(document.querySelectorAll('input'), function (el) {
                return el.value && (el.type === 'password' || state.secrets.has(el));
            }).map(function (el) { return el.value; });

            function isSensitive(el) {
                return secretValues.indexOf(el.value) >= 0 || sensitive.test([el.id, el.getAttribute('name'),
                    el.getAttribute('autocomplete'), el.getAttribute('aria-label'), el.getAttribute('placeholder')].join(' '));
            }

            function shownValue(el) {
                var text = el.tagName === 'SELECT'
                    ? Array.prototype.map.call(el.selectedOptions, function (o) { return o.text; }).join(', ') : el.value;
                text = text.replace(/\\s+/g, ' ').trim();
                return text.length > 40 ? text.slice(0, 40) + '...' : text;
            }

            var modal = findOpenModal();
            return changed.slice(0, max).map(function (c) {
                var s = suggestLocator(c.el, modal);
                return {field: s && s.index === 0 ? s.by : shortDescription(c.el), wasEmpty: c.wasEmpty,
                    empty: !c.el.value, value: isSensitive(c.el) ? null : shownValue(c.el)};
            });
            """;

    /**
     * A field whose value changed without the step acting on it.
     *
     * @param field    the Java {@code By} for it, or {@code tag#id.class} when no short locator finds it
     * @param wasEmpty whether it had no value before
     * @param empty    whether it has none now
     * @param value    its value now, up to 40 characters, or the chosen option's text for a select; {@code null}
     *                 when it looks sensitive
     */
    public record Change(String field, boolean wasEmpty, boolean empty, String value) {

        public boolean hasLocator() {
            return field.startsWith("By.");
        }
    }

    /**
     * The changes one check found.
     *
     * @param listed up to {@value #MAX_LISTED} of them, in page order
     * @param more   how many more there were
     */
    public record Changes(List<Change> listed, int more) {
        public static final Changes NONE = new Changes(List.of(), 0);

        public Changes {
            listed = List.copyOf(listed);
        }

        public boolean isEmpty() {
            return listed.isEmpty();
        }
    }

    /**
     * What one action saw.
     *
     * @param step          the step's number, as in {@link AutoWaiter.Step#number()}
     * @param previous      the step before it, or {@link AutoWaiter.Step#NONE}
     * @param afterPrevious fields that changed after {@code previous} returned and before this step
     * @param during        fields that changed while this step ran, other than the one it acted on
     */
    public record StepFields(int step, AutoWaiter.Step previous, Changes afterPrevious, Changes during) {
    }

    private final WebDriver driver;
    private final String id = UUID.randomUUID().toString();
    private int checks;
    /** The check to compare the next one with, or {@code null} to start afresh. */
    private String lastCheck;
    private StepFields last;

    public FieldObserver(WebDriver driver) {
        this.driver = driver;
    }

    void beforeStep(AutoWaiter.Step step, AutoWaiter.Step previous) {
        last = new StepFields(step.number(), previous, check(null, false), Changes.NONE);
    }

    /**
     * @param target the element the step acted on, or {@code null}
     * @param keys   whether the step typed into whatever had the focus
     */
    void afterStep(WebElement target, boolean keys) {
        Changes during = check(target, keys);
        if (last != null) {
            last = new StepFields(last.step(), last.previous(), last.afterPrevious(), during);
        }
    }

    /**
     * Compares the next check with nothing, because this one couldn't be made or something other than the page
     * may have changed its fields.
     */
    void startAfresh() {
        lastCheck = null;
    }

    /**
     * Records a step before which the page couldn't be read, e.g. because an alert was open.
     */
    void skipStep(AutoWaiter.Step step, AutoWaiter.Step previous) {
        startAfresh();
        last = new StepFields(step.number(), previous, Changes.NONE, Changes.NONE);
    }

    /**
     * @return what the last action saw, or {@code null} before the first
     */
    StepFields last() {
        return last;
    }

    private Changes check(WebElement target, boolean keys) {
        String expected = lastCheck;
        lastCheck = null;
        String token = id + ":" + ++checks;
        try {
            JavascriptExecutor js = (JavascriptExecutor) driver;
            Object count;
            try {
                count = js.executeScript(CHECK_JS, token, expected, target, keys, false);
            } catch (StaleElementReferenceException e) {
                count = js.executeScript(CHECK_JS, token, expected, null, keys, true);
            }
            if (!(count instanceof Number changed)) {
                return Changes.NONE;
            }
            lastCheck = token;
            if (changed.intValue() == 0
                    || !(js.executeScript(DESCRIBE_JS, MAX_LISTED) instanceof List<?> described)) {
                return Changes.NONE;
            }
            List<Change> changes = new ArrayList<>();
            for (Object item : described) {
                if (item instanceof Map<?, ?> m) {
                    changes.add(new Change(String.valueOf(m.get("field")), Boolean.TRUE.equals(m.get("wasEmpty")),
                            Boolean.TRUE.equals(m.get("empty")), (String) m.get("value")));
                }
            }
            return new Changes(changes, Math.max(0, changed.intValue() - changes.size()));
        } catch (RuntimeException e) {
            // e.g. mid-navigation; reporting must never replace the action's own outcome
            return Changes.NONE;
        }
    }
}
