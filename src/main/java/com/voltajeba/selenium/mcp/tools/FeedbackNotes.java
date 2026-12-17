package com.voltajeba.selenium.mcp.tools;

import com.voltajeba.selenium.mcp.webdriver.AutoWaiter;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver.Message;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver.StepFeedback;
import com.voltajeba.selenium.mcp.webdriver.Locators;
import com.voltajeba.selenium.mcp.webdriver.Tools;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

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
 */
final class FeedbackNotes {

    static final String PREFIX = "\n[feedback] ";
    static final int MAX_LISTED = 3;

    private FeedbackNotes() {
    }

    /**
     * @return the note for the last action, or an empty string; each action's feedback is reported once
     */
    static String forLastStep(Tools tools) {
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
        return of(feedback);
    }

    static String of(StepFeedback feedback) {
        if (feedback.isEmpty() && feedback.dropped() == 0) {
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
        if (!feedback.during().isEmpty()) {
            parts.add("During this step the page showed " + list(feedback.during(), "in") + ".");
        }
        if (feedback.dropped() > 0) {
            parts.add(feedback.dropped() + " more message(s) not listed.");
        }
        Message first = !feedback.during().isEmpty() ? feedback.during().getFirst()
                : !feedback.afterPrevious().isEmpty() ? feedback.afterPrevious().getFirst() : null;
        if (first != null) {
            parts.add(advice(first));
        }
        return PREFIX + String.join(" ", parts);
    }

    private static String list(List<Message> messages, String relation) {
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
     * @return twice how long the message took to appear, in whole seconds, and at least 5
     */
    static long timeoutSeconds(Message m) {
        return Math.max(5, (long) Math.ceil(m.afterMillis() * 2 / 1000.0));
    }

    private static Duration millis(long millis) {
        return Duration.ofMillis(Math.max(0, millis));
    }
}
