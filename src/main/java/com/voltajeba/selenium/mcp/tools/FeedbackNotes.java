package com.voltajeba.selenium.mcp.tools;

import com.voltajeba.selenium.mcp.webdriver.AutoWaiter;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver.Message;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver.StepFeedback;
import com.voltajeba.selenium.mcp.webdriver.Locators;
import com.voltajeba.selenium.mcp.webdriver.Tools;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The {@code [feedback]} note an action adds to its result: the toasts and alerts the page showed while the
 * step ran, or after the previous step returned, with the Java that waits for one. A confirmation toast is
 * often the very thing a test should check, and it is usually gone before anyone looks; Run 1 of the
 * Playwright comparison lost its "Saved Successfully" toast that way.
 * <p>
 * The advice is to wait for the message right after the step that caused it, and to make a lasting result
 * the main assertion, since a message that is gone before the wait starts fails the test. A message that
 * appeared after the previous step returned is attributed to that step: under {@code AutoWaitSettings.NONE}
 * the step returns before the response that shows the toast, so it only turns up at the next action.
 * <p>
 * A message still on top of a control is named with that control, and {@code Waits.clickable} for the click: by
 * the time the agent clicks there it has usually gone, but a test gets there sooner.
 * <p>
 * A loading indicator gets the opposite advice: never wait for it to appear, since it can be gone before the
 * wait starts. That is said once per session. From then on, one that came and went during a step is left out;
 * one still shown when the step ended, or that started after the previous step returned, is still reported,
 * because it says the page was busy when the next step began.
 */
final class FeedbackNotes {

    static final String PREFIX = "\n[feedback] ";
    static final int MAX_LISTED = 3;

    private FeedbackNotes() {
    }

    /**
     * @return the note for the last action, or an empty string; each action's feedback is reported once
     */
    static String forLastStep(BrowserSessions sessions, Tools tools) {
        StepFeedback feedback;
        int current;
        try {
            feedback = tools.consumeStepFeedback();
            current = tools.getCurrentStep().number();
        } catch (RuntimeException e) {
            return "";
        }
        if (feedback == null || feedback.step() != current) {
            return "";
        }
        String note = of(feedback, sessions.loadingAdviceGiven(tools));
        if (firstOf(feedback, true) != null) {
            sessions.rememberLoadingAdvice(tools);
        }
        return note;
    }

    /**
     * @param loadingAdviceGiven whether this session's results have already said how to handle a loading indicator
     */
    static String of(StepFeedback feedback, boolean loadingAdviceGiven) {
        List<Message> during = loadingAdviceGiven
                ? feedback.during().stream().filter(m -> !m.isLoading() || m.stillShown()).toList()
                : feedback.during();
        if (feedback.afterPrevious().isEmpty() && during.isEmpty() && feedback.dropped() == 0) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        if (!feedback.afterPrevious().isEmpty()) {
            AutoWaiter.Step previous = feedback.previous();
            String when = previous.number() > 0
                    ? "After step " + previous.number() + " (" + previous.action() + ") returned"
                    : "Before this step";
            String owner = previous.number() > 0 ? " - that step's feedback, not this one's." : ".";
            parts.add(when + ", the page showed " + list(feedback.afterPrevious(), "after") + owner);
        }
        if (!during.isEmpty()) {
            parts.add("During this step the page showed " + list(during, "in") + ".");
        }
        if (feedback.dropped() > 0) {
            parts.add(feedback.dropped() + " more message(s) not listed.");
        }
        Stream.concat(feedback.afterPrevious().stream(), during.stream())
                .filter(Message::coversControls)
                .limit(MAX_LISTED)
                .forEach(m -> parts.add(coverAdvice(m)));
        Message message = firstOf(feedback, false);
        if (message != null) {
            parts.add(advice(message));
        }
        Message indicator = firstOf(feedback, true);
        if (indicator != null && !loadingAdviceGiven) {
            parts.add(loadingAdvice(indicator));
        }
        return PREFIX + String.join(" ", parts);
    }

    /**
     * @return the first loading indicator, or the first message that isn't one, preferring this step's over the
     * previous step's; {@code null} if there is none
     */
    private static Message firstOf(StepFeedback feedback, boolean loading) {
        return Stream.concat(feedback.during().stream(), feedback.afterPrevious().stream())
                .filter(m -> m.isLoading() == loading)
                .findFirst().orElse(null);
    }

    private static String list(List<Message> shownMessages, String relation) {
        // loading indicators last, so they don't push a real message off the end of the list
        List<Message> messages = shownMessages.stream().sorted(Comparator.comparing(Message::isLoading)).toList();
        List<String> items = new ArrayList<>();
        for (int i = 0; i < Math.min(MAX_LISTED, messages.size()); i++) {
            Message m = messages.get(i);
            String shown = m.stillShown() ? "still shown" : "gone after " + AutoWaitMessages.format(millis(m.shownMillis()));
            String at = AutoWaitMessages.format(millis(m.afterMillis())) + " " + relation;
            items.add(m.element() + " \"" + m.text() + "\" (" + at + ", " + shown + ")");
        }
        if (messages.size() > MAX_LISTED) {
            items.add("and " + (messages.size() - MAX_LISTED) + " more");
        }
        return String.join("; ", items);
    }

    /**
     * @return the wait for a message like {@code m}, and why the test shouldn't rest on it alone
     */
    static String advice(Message m) {
        String by = "By.cssSelector(" + Locators.javaString(m.css()) + ")";
        String condition = m.firstLine().isEmpty()
                ? "ExpectedConditions.visibilityOfElementLocated(" + by + ")"
                : "ExpectedConditions.textToBePresentInElementLocated(" + by + ", " + Locators.javaString(m.firstLine()) + ")";
        String shown = !m.stillShown() && m.shownMillis() < 2000
                ? " (shown only " + AutoWaitMessages.format(millis(m.shownMillis())) + ")"
                : "";
        return "To check it, right after the step that caused it: new WebDriverWait(driver, Duration.ofSeconds("
                + timeoutSeconds(m) + ")).until(" + condition + "); It is transient" + shown + ", so make a lasting "
                + "result (the saved row, a now-disabled field) the main assertion.";
    }

    /**
     * @return which controls {@code m} was on top of, and how the test clicks one of them
     */
    static String coverAdvice(Message m) {
        return m.element() + " covers " + coveredControls(m) + ". A test gets there sooner than this session, and a "
                + "click while it is covered can fail with ElementClickInterceptedException, so before clicking "
                + (coversOne(m) ? "it" : "one of them") + ": " + clickableWait(m) + ";";
    }

    /**
     * @return e.g. {@code By.id("close"), By.id("next") and 2 more control(s)}
     */
    static String coveredControls(Message m) {
        String listed = String.join(", ", m.covers());
        return m.moreCovered() == 0 ? listed : listed + " and " + m.moreCovered() + " more control(s)";
    }

    static boolean coversOne(Message m) {
        return m.covers().size() + m.moreCovered() == 1;
    }

    /**
     * @return the {@code Waits.clickable} call, with the control's locator when there is just one and it has one
     */
    static String clickableWait(Message m) {
        String only = coversOne(m) ? m.covers().getFirst() : "";
        return "Waits.clickable(driver, " + (only.startsWith("By.") ? only : "<locator>") + ")";
    }

    /**
     * @return why the test shouldn't wait for the indicator {@code m} to appear, and the wait for it to go
     */
    static String loadingAdvice(Message m) {
        return "\"" + m.text() + "\" is a loading indicator: don't wait for it to appear in the test, since it can be "
                + "gone before the wait starts. Wait for the step's outcome (the element or text the next step needs). "
                + "If the indicator can cover that, also wait for it to go: new WebDriverWait(driver, Duration.ofSeconds("
                + loadingTimeoutSeconds(m) + ")).until(ExpectedConditions.invisibilityOfElementLocated(By.cssSelector("
                + Locators.javaString(m.css()) + "))); That alone is not enough: it also passes before the indicator "
                + "appears. (Said once per session.)";
    }

    /**
     * @return twice how long the indicator was shown, in whole seconds, and at least 10
     */
    static long loadingTimeoutSeconds(Message m) {
        return Math.max(10, (long) Math.ceil(m.shownMillis() * 2 / 1000.0));
    }

    /**
     * @return twice how long the message took to appear, in whole seconds, and at least 5
     */
    static long timeoutSeconds(Message m) {
        return Math.max(5, (long) Math.ceil(m.afterMillis() * 2 / 1000.0));
    }

    private static Duration millis(long millis) {
        return Duration.ofMillis(Math.max(0, millis));
    }
}
