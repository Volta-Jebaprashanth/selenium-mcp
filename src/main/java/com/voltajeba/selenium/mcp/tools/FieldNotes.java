package com.voltajeba.selenium.mcp.tools;

import com.voltajeba.selenium.mcp.webdriver.AutoWaiter;
import com.voltajeba.selenium.mcp.webdriver.FieldObserver.Change;
import com.voltajeba.selenium.mcp.webdriver.FieldObserver.Changes;
import com.voltajeba.selenium.mcp.webdriver.FieldObserver.StepFields;
import com.voltajeba.selenium.mcp.webdriver.Tools;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The {@code [fields]} note an action adds to its result: the form fields the page itself filled in, changed or
 * cleared, with the Java that waits for it. In the Playwright comparison the app generated a batch number once
 * another field lost focus, and it took a screenshot and an extra read to notice.
 * <p>
 * The value shown is what this session saw. The wait never contains it, since a generated number differs on the
 * next run. A field that had a value before is described as changed without showing the old value, which may be
 * text the agent typed.
 */
final class FieldNotes {

    static final String PREFIX = "\n[fields] ";
    static final int TIMEOUT_SECONDS = 10;

    private FieldNotes() {
    }

    /**
     * @return the note for the last action, or an empty string
     */
    static String forLastStep(Tools tools) {
        StepFields fields;
        int current;
        try {
            fields = tools.getLastFieldChanges();
            current = tools.getCurrentStep().number();
        } catch (RuntimeException e) {
            return "";
        }
        return fields == null || fields.step() != current ? "" : of(fields);
    }

    static String of(StepFields fields) {
        List<String> parts = new ArrayList<>();
        if (!fields.afterPrevious().isEmpty()) {
            AutoWaiter.Step previous = fields.previous();
            parts.add(previous.number() > 0
                    ? "After step " + previous.number() + " (" + previous.action() + ") returned, the page itself "
                            + list(fields.afterPrevious()) + " - that step's effect, not this one's."
                    : "Before this step, the page itself " + list(fields.afterPrevious()) + ".");
        }
        if (!fields.during().isEmpty()) {
            parts.add("During this step the page itself " + list(fields.during()) + ".");
        }
        if (parts.isEmpty()) {
            return "";
        }
        Stream.concat(fields.during().listed().stream(), fields.afterPrevious().listed().stream())
                .min(Comparator.comparingInt(FieldNotes::rank))
                .ifPresent(change -> parts.add(advice(change)));
        return PREFIX + String.join(" ", parts);
    }

    /**
     * A filled field is the likeliest to be needed by the test, a cleared one the least.
     */
    private static int rank(Change change) {
        if (change.empty()) {
            return 2;
        }
        return change.wasEmpty() ? 0 : 1;
    }

    private static String list(Changes changes) {
        List<String> items = new ArrayList<>();
        changes.listed().forEach(change -> items.add(describe(change)));
        if (changes.more() > 0) {
            items.add("changed " + changes.more() + " more field(s)");
        }
        return String.join("; ", items);
    }

    private static String describe(Change change) {
        if (change.empty()) {
            return "cleared " + change.field();
        }
        String value = change.value() == null ? "value not shown" : "now \"" + change.value() + "\"";
        return change.wasEmpty()
                ? "filled in " + change.field() + " (was empty, " + value + ")"
                : "changed " + change.field() + " (" + value + ")";
    }

    private static String advice(Change change) {
        String wait = "new WebDriverWait(driver, Duration.ofSeconds(" + TIMEOUT_SECONDS + ")).until("
                + condition(change) + ");";
        if (change.empty()) {
            return "If the test uses " + change.field() + " next, wait until it is cleared: " + wait;
        }
        String keep = " Don't hard-code a generated value, which differs on the next run: read it with "
                + "getDomProperty(\"value\").";
        if (change.wasEmpty()) {
            return "If the test needs the value of " + change.field() + ", wait for it after the step that caused it: "
                    + wait + keep;
        }
        return "If the test needs the new value of " + change.field() + ", read the old one before the step that "
                + "causes the change (String before = driver.findElement(" + locator(change)
                + ").getDomProperty(\"value\");) and wait after it: " + wait + keep;
    }

    /**
     * @return the condition that holds once the page has made the change; for a field that had a value,
     * {@code before} is that value, read before the step
     */
    static String condition(Change change) {
        if (change.empty()) {
            return "ExpectedConditions.attributeToBe(" + locator(change) + ", \"value\", \"\")";
        }
        return change.wasEmpty()
                ? "ExpectedConditions.attributeToBeNotEmpty(driver.findElement(" + locator(change) + "), \"value\")"
                : "d -> !before.equals(d.findElement(" + locator(change) + ").getDomProperty(\"value\"))";
    }

    /**
     * @return the wait report's words for a field the page changed after a step
     */
    static String reportNeed(Change change) {
        String what = "cleared";
        String before = "";
        if (!change.empty()) {
            what = change.wasEmpty() ? "filled in" : "changed";
            before = change.wasEmpty() ? "" : " (before: its value read before this step)";
        }
        return "the page itself " + what + " " + change.field() + " -> before using it, wait until "
                + condition(change) + before;
    }

    private static String locator(Change change) {
        return change.hasLocator() ? change.field() : "<locator>";
    }
}
