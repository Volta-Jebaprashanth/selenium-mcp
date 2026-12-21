package com.voltajeba.selenium.mcp.webdriver;

import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.chromium.HasCdp;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Notices the feedback messages a page shows around each action - toasts, alerts, status and live regions,
 * matched by {@link #SELECTOR} - so the step's result can name them. A "Saved successfully" toast is often
 * what a test should assert, and it is usually gone by the time anyone looks for it.
 * <p>
 * {@code feedback-observer.js} watches the page with a {@code MutationObserver} and records each message
 * that is shown with text. {@link AutoWaiter} calls {@link #beforeStep} and {@link #afterStep} around every
 * action: the first hands over what appeared since the previous step returned (under
 * {@link AutoWaitSettings#NONE}, a toast that follows a request usually lands there), the second what
 * appeared while the step ran. On Chrome/Edge the script is registered with
 * {@code Page.addScriptToEvaluateOnNewDocument}, so it sees messages shown during a page load; elsewhere it
 * is installed on the page before the next action, and sees only what appears after that.
 * <p>
 * For a message still shown when it is handed over, a second script names the controls it covers, since a test
 * runs faster than an agent and can click one before the message has gone. It runs only when there is one.
 * <p>
 * This is reporting only. It is kept out of {@code wait-tracker.js} and {@link ClickabilityChecker#STATE_FN},
 * which ship in the generated {@code Waits} helper, and nothing here makes an action wait. It never runs a
 * script while a JavaScript alert is open: the browser would dismiss the alert ({@link AutoWaiter} checks).
 */
public class FeedbackObserver {

    /**
     * What counts as a feedback message. Shared with the reports that name a covering element, so both
     * recognise the same toasts.
     */
    public static final String SELECTOR = "[role=alert], [role=status], [aria-live]:not([aria-live=off]), "
            + ".toast, .alert, .snackbar, .notification, .Toastify__toast";

    /**
     * Defines {@code locatorCss(el)}: a CSS selector for a feedback message and the ones like it - its id, else
     * the class or attribute that made it one. Shared with {@link ClickabilityChecker}'s covering-element report,
     * so a toast is named the same way in both.
     */
    static final String CSS_FN = """
            var FEEDBACK_STABLE_CLASSES = ['Toastify__toast', 'snackbar', 'toast'];
            var FEEDBACK_LATER_CLASSES = ['alert', 'notification'];

            function stableId(el) {
                return el.id && !/\\d{4,}|^[\\d:]|:/.test(el.id) ? '#' + CSS.escape(el.id) : null;
            }

            function locatorCss(el) {
                var id = stableId(el);
                if (id) return id;
                for (var i = 0; i < FEEDBACK_STABLE_CLASSES.length; i++) {
                    if (el.classList.contains(FEEDBACK_STABLE_CLASSES[i])) return '.' + FEEDBACK_STABLE_CLASSES[i];
                }
                var role = el.getAttribute('role');
                if (role === 'alert' || role === 'status') return "[role='" + role + "']";
                for (var i = 0; i < FEEDBACK_LATER_CLASSES.length; i++) {
                    if (el.classList.contains(FEEDBACK_LATER_CLASSES[i])) return '.' + FEEDBACK_LATER_CLASSES[i];
                }
                var live = el.getAttribute('aria-live');
                if (live) return "[aria-live='" + live + "']";
                return el.tagName.toLowerCase();
            }
            """;

    static final String SOURCE = "(function () {\nvar FEEDBACK_SELECTOR = " + AutoWaiter.jsString(SELECTOR) + ";\n"
            + "var LOADING_SELECTOR = " + AutoWaiter.jsString(ClickabilityChecker.LOADING_SELECTOR) + ";\n"
            + ClickabilityChecker.STATE_FN + CSS_FN + ClickabilityChecker.LOADING_CSS_FN + load() + "\n})();";

    private static final String TAKE_JS =
            "var f = window.__seleniumMcpFeedback; return f ? f.take() : null;";

    static final int MAX_COVERED = 5;

    /**
     * For each message the last {@code take()} handed over: the controls whose centre is under it, as
     * {@code {controls: [...], more: n}}. A message's box can be a wider feedback element around it (a padded
     * {@code .notification} holding the {@code [role=alert]}). Controls behind an open dialog are left out,
     * since the test can't reach them anyway. Nothing is scrolled.
     */
    private static final String COVERS_JS = "var FEEDBACK_SELECTOR = " + AutoWaiter.jsString(SELECTOR) + ";\n"
            + ClickabilityChecker.STATE_FN + ModalScope.MODAL_FN + LocatorSuggester.SUGGEST_FN + PageOutliner.KIND_FN + """
            var observer = window.__seleniumMcpFeedback, max = arguments[0];
            var taken = observer && observer.taken;
            if (!taken) return null;
            observer.taken = [];
            var out = taken.map(function () { return {controls: [], more: 0}; });
            var modal = findOpenModal();
            // a toast with role=alertdialog is the message itself, not a dialog the test works in
            if (modal && taken.some(function (m) { return m && m.contains(modal); })) modal = null;

            function coveringMessage(el) {
                var r = el.getBoundingClientRect();
                var hit = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
                if (!hit) return -1;
                var box = hit.closest(FEEDBACK_SELECTOR);
                if (!box || box.contains(el)) return -1;
                for (var i = 0; i < taken.length; i++) {
                    if (taken[i] && (taken[i].contains(hit) || box.contains(taken[i]))) return i;
                }
                return -1;
            }

            var all = document.body ? document.body.querySelectorAll('*') : [];
            var control = null;
            for (var i = 0; i < all.length; i++) {
                var el = all[i];
                // an icon inside a button or link is the same thing to click
                if (control && control.contains(el)) continue;
                var tag = el.tagName.toUpperCase();
                var kind = itemKind(el, tag);
                if (!kind || kind === 'iframe') continue;
                if (tag === 'BUTTON' || tag === 'A') control = el;
                if (modalPosition(el, modal) === 'behind' || !interactState(el, false).coveredBy) continue;
                var at = coveringMessage(el);
                if (at < 0) continue;
                if (out[at].controls.length >= max) {
                    out[at].more++;
                    continue;
                }
                var s = suggestLocator(el, modal);
                out[at].controls.push(s && s.index === 0 ? s.by : shortDescription(el));
            }
            return out;
            """;

    private final WebDriver driver;
    private boolean registered;
    private String initScriptId;
    private StepFeedback last;

    /**
     * What a message is for: {@code LOADING} is a spinner or a "Loading..." text, matched by
     * {@link ClickabilityChecker#LOADING_SELECTOR} or by its text. A test shouldn't wait for one to appear, as
     * it can be gone before the wait starts. Everything else is a {@code MESSAGE}.
     */
    public enum Kind { MESSAGE, LOADING }

    /**
     * A message the page showed.
     *
     * @param kind        whether it is a loading indicator or a message to the user
     * @param element     a short description, {@code tag#id.class}
     * @param css         a CSS selector for messages like it: its id, else the class or attribute that made it one
     * @param text        its text, whitespace collapsed, up to 120 characters
     * @param firstLine   the start of its first line of text, for a {@code textToBePresentInElement} check
     * @param afterMillis when it appeared: after the step started, or after the previous step returned
     * @param shownMillis how long it was shown before it went, or -1 if it was still shown
     * @param covers      for one still shown, up to {@value #MAX_COVERED} controls whose centre is under it: the
     *                    Java {@code By} for each, or {@code tag#id.class} when no short locator finds it
     * @param moreCovered how many more it covers
     */
    public record Message(Kind kind, String element, String css, String text, String firstLine,
                          long afterMillis, long shownMillis, List<String> covers, int moreCovered) {

        public Message {
            covers = List.copyOf(covers);
        }

        /**
         * A message that covers no control.
         */
        public Message(Kind kind, String element, String css, String text, String firstLine,
                       long afterMillis, long shownMillis) {
            this(kind, element, css, text, firstLine, afterMillis, shownMillis, List.of(), 0);
        }

        Message covering(List<String> controls, int more) {
            return new Message(kind, element, css, text, firstLine, afterMillis, shownMillis, controls, more);
        }

        public boolean coversControls() {
            return !covers.isEmpty();
        }

        public boolean isLoading() {
            return kind == Kind.LOADING;
        }

        public boolean stillShown() {
            return shownMillis < 0;
        }
    }

    /**
     * What one action saw.
     *
     * @param step           the step's number, as in {@link AutoWaiter.Step#number()}
     * @param previous       the step before it, or {@link AutoWaiter.Step#NONE}
     * @param afterPrevious  messages that appeared after {@code previous} returned and before this step
     * @param during         messages that appeared while this step ran
     * @param dropped        messages left out because the page showed too many
     * @param checked        whether the page could be checked after the step; {@code false} when an alert
     *                       was open or the page didn't answer
     */
    public record StepFeedback(int step, AutoWaiter.Step previous, List<Message> afterPrevious, List<Message> during,
                               int dropped, boolean checked) {

        public StepFeedback {
            afterPrevious = List.copyOf(afterPrevious);
            during = List.copyOf(during);
        }

        public boolean isEmpty() {
            return afterPrevious.isEmpty() && during.isEmpty();
        }
    }

    public FeedbackObserver(WebDriver driver) {
        this.driver = driver;
    }

    /**
     * Collects what appeared since the previous step, installing the observer on this page if it has none.
     */
    void beforeStep(AutoWaiter.Step step, AutoWaiter.Step previous) {
        register();
        List<Message> before = new ArrayList<>();
        int dropped = 0;
        Map<?, ?> taken = take();
        if (taken == null) {
            install();
        } else {
            before.addAll(withCovers(messagesOf(taken)));
            dropped = intOf(taken.get("dropped"));
        }
        last = new StepFeedback(step.number(), previous, before, List.of(), dropped, false);
    }

    /**
     * Collects what appeared while the step ran.
     */
    void afterStep() {
        if (last == null) {
            return;
        }
        Map<?, ?> taken = take();
        if (taken == null) {
            // the step loaded a page without the observer: install it now, to see what follows the load
            install();
            return;
        }
        last = new StepFeedback(last.step(), last.previous(), last.afterPrevious(), withCovers(messagesOf(taken)),
                last.dropped() + intOf(taken.get("dropped")), true);
    }

    /**
     * Records a step whose page couldn't be looked at, e.g. because an alert was open: what the page showed
     * stays with the observer and is handed over at the next step that can.
     */
    void skipStep(AutoWaiter.Step step, AutoWaiter.Step previous) {
        last = new StepFeedback(step.number(), previous, List.of(), List.of(), 0, false);
    }

    /**
     * @return what the last action saw so far, leaving it for {@link #consume()}; {@code null} if there is none
     */
    StepFeedback peek() {
        return last;
    }

    /**
     * @return what the last action saw, once: a second call returns {@code null}, so a message is reported
     * with one step only
     */
    public StepFeedback consume() {
        StepFeedback feedback = last;
        last = null;
        return feedback;
    }

    /**
     * Unregisters the observer from the browser, for an attached browser that outlives the session.
     */
    void close() {
        if (initScriptId != null && driver instanceof HasCdp cdp) {
            try {
                cdp.executeCdpCommand("Page.removeScriptToEvaluateOnNewDocument", Map.of("identifier", initScriptId));
            } catch (WebDriverException ignored) {
                // the browser or its debugging connection may already be gone
            }
        }
        initScriptId = null;
    }

    private void register() {
        if (registered) {
            return;
        }
        registered = true;
        if (driver instanceof HasCdp cdp) {
            try {
                Map<String, Object> result = cdp.executeCdpCommand(
                        "Page.addScriptToEvaluateOnNewDocument", Map.of("source", SOURCE));
                initScriptId = String.valueOf(result.get("identifier"));
            } catch (RuntimeException ignored) {
                // falls back to installing the observer on each page before the next action
            }
        }
    }

    /**
     * @return the page's report, or {@code null} if it has no observer or couldn't answer
     */
    private Map<?, ?> take() {
        try {
            Object result = ((JavascriptExecutor) driver).executeScript(TAKE_JS);
            return result instanceof Map<?, ?> map ? map : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Adds the controls each message covers. Asks the page only when a message is still shown.
     */
    private List<Message> withCovers(List<Message> messages) {
        if (messages.stream().noneMatch(Message::stillShown)) {
            return messages;
        }
        Object result;
        try {
            result = ((JavascriptExecutor) driver).executeScript(COVERS_JS, MAX_COVERED);
        } catch (RuntimeException e) {
            return messages;
        }
        if (!(result instanceof List<?> covers) || covers.size() != messages.size()) {
            return messages;
        }
        List<Message> out = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            Message message = messages.get(i);
            if (covers.get(i) instanceof Map<?, ?> m && m.get("controls") instanceof List<?> controls
                    && !controls.isEmpty()) {
                message = message.covering(controls.stream().map(String::valueOf).toList(), intOf(m.get("more")));
            }
            out.add(message);
        }
        return out;
    }

    private void install() {
        try {
            ((JavascriptExecutor) driver).executeScript(SOURCE);
        } catch (RuntimeException ignored) {
            // e.g. mid-navigation; the next step tries again
        }
    }

    private static List<Message> messagesOf(Map<?, ?> taken) {
        List<Message> messages = new ArrayList<>();
        if (taken.get("messages") instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> m) {
                    messages.add(new Message(Boolean.TRUE.equals(m.get("loading")) ? Kind.LOADING : Kind.MESSAGE,
                            stringOf(m.get("element")), stringOf(m.get("css")),
                            stringOf(m.get("text")), stringOf(m.get("firstLine")),
                            longOf(m.get("afterMillis")), m.get("shownMillis") instanceof Number n ? n.longValue() : -1));
                }
            }
        }
        return messages;
    }

    private static String stringOf(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static long longOf(Object value) {
        return value instanceof Number n ? n.longValue() : 0;
    }

    private static int intOf(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }

    private static String load() {
        try (InputStream in = FeedbackObserver.class.getResourceAsStream("feedback-observer.js")) {
            if (in == null) {
                throw new IllegalStateException("feedback-observer.js is missing from the classpath");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
