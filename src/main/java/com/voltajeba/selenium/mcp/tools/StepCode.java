package com.voltajeba.selenium.mcp.tools;

import com.voltajeba.selenium.mcp.webdriver.LocatorCode;
import com.voltajeba.selenium.mcp.webdriver.Locators;
import com.voltajeba.selenium.mcp.webdriver.Tools;
import com.voltajeba.selenium.mcp.webdriver.WaitRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The {@code [java]} line an action adds to its result: the Selenium Java for the step, and the wait that
 * follows it, e.g. {@code driver.findElement(By.id("save")).click(); Waits.afterAction(driver);}. The agent
 * can paste it into the test instead of translating the tool call back into Selenium.
 * <p>
 * The wait comes from the same {@link WaitRecord} and the same rules as the {@code [auto-wait]} note
 * ({@link AutoWaitMessages#followUp}), so the two never disagree; a click that had to wait for a covering
 * element finds it with {@code Waits.clickable}. The locator comes from {@link LocatorCode}: when the step's
 * locator has no short Java form, the line says so rather than print a long or wrong one.
 * <p>
 * Text typed into a field is never echoed: {@code sendKeys} prints {@value #TYPED}, since the field may hold a
 * password or a token.
 */
final class StepCode {

    static final String PREFIX = "\n[java] ";
    static final String TYPED = "<text>";
    static final String NO_SHORT_LOCATOR = "no short Java locator for this element; getPageElements with the same "
            + "locator describes it";

    private StepCode() {
    }

    /**
     * For an action on the element {@code matches} located.
     *
     * @param call turns the expression that finds the element ({@code driver.findElement(By...)}) into the
     *             statement, e.g. {@code el -> el + ".click();"}
     */
    static String element(Tools tools, MatchNotes matches, Function<String, String> call) {
        return element(tools, matches.code(), call);
    }

    static String element(Tools tools, LocatorCode.Source source, Function<String, String> call) {
        if (source == null) {
            return PREFIX + NO_SHORT_LOCATOR;
        }
        WaitRecord record = lastRecord(tools);
        String find = record != null && record.needsClickableWait()
                ? "Waits.clickable(driver, " + source.by() + ")"
                : "driver.findElement(" + source.by() + ")";
        List<String> notes = new ArrayList<>();
        if (source.ambiguous()) {
            notes.add("first of " + source.matches() + " matches");
        }
        return line(call.apply(find), record, notes);
    }

    /**
     * For a drag from one element onto another.
     */
    static String dragAndDrop(Tools tools, LocatorCode.Source source, LocatorCode.Source target) {
        if (source == null || target == null) {
            return PREFIX + NO_SHORT_LOCATOR;
        }
        List<String> notes = new ArrayList<>();
        if (source.ambiguous() || target.ambiguous()) {
            notes.add("a locator here matches more than one element; the step used the first");
        }
        return line("new Actions(driver).dragAndDrop(driver.findElement(" + source.by() + "), driver.findElement("
                + target.by() + ")).perform();", lastRecord(tools), notes);
    }

    /**
     * For an action on the page or the browser rather than an element, e.g. {@code driver.navigate().back();}.
     */
    static String page(Tools tools, String statement) {
        return line(statement, lastRecord(tools), new ArrayList<>());
    }

    static String string(String value) {
        return Locators.javaString(value);
    }

    private static String line(String statement, WaitRecord record, List<String> notes) {
        StringBuilder sb = new StringBuilder(PREFIX).append(statement);
        if (record != null && AutoWaitMessages.needsFollowUp(record)) {
            sb.append(' ').append(AutoWaitMessages.followUp(record)).append(';');
        }
        if (record != null && record.networkTimedOut()) {
            notes.add("then wait for the element the next step uses, see [auto-wait]");
        }
        if (!notes.isEmpty()) {
            sb.append(" // ").append(String.join("; ", notes));
        }
        return sb.toString();
    }

    private static WaitRecord lastRecord(Tools tools) {
        try {
            return tools.getLastWaitRecord();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
