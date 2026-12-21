package com.voltajeba.selenium.mcp.webdriver;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.Alert;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.NoAlertPresentException;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

class FieldObserverTest {

    /** The arguments of each check: token, expected token, target, keys, target gone. */
    private final List<Object[]> checks = new ArrayList<>();
    /** How many fields each check finds changed, in order; then none. */
    private final Deque<Long> counts = new ArrayDeque<>();
    private int scripts;
    private boolean alertOpen;
    private boolean targetStale;
    private final WebDriver driver = mock(WebDriver.class, withSettings()
            .extraInterfaces(JavascriptExecutor.class)
            .defaultAnswer(invocation -> {
                String method = invocation.getMethod().getName();
                if (method.equals("switchTo")) {
                    return mock(WebDriver.TargetLocator.class, call -> {
                        if (!alertOpen) {
                            throw new NoAlertPresentException();
                        }
                        return mock(Alert.class);
                    });
                }
                if (!method.equals("executeScript")) {
                    return null;
                }
                scripts++;
                if (!invocation.getArgument(0).equals(FieldObserver.CHECK_JS)) {
                    return List.of(Map.of("field", "By.id(\"batchNo\")", "wasEmpty", true, "empty", false, "value", "C1"));
                }
                Object[] all = invocation.getArguments();
                Object[] args = Arrays.copyOfRange(all, 1, all.length);
                if (targetStale && args[2] != null) {
                    throw new StaleElementReferenceException("gone");
                }
                checks.add(args);
                return counts.isEmpty() ? 0L : counts.poll();
            }));
    private final AutoWaiter waiter = new AutoWaiter(driver, null, new FieldObserver(driver));
    private final WebElement target = mock(WebElement.class);

    @Test
    void eachCheckIsComparedWithTheOneBeforeAndLeavesTheTargetOut() {
        waiter.runOn("sendKeys By.id: prefix", () -> target);
        waiter.runKeys("pressKey TAB", () -> { });

        assertEquals(4, checks.size());
        assertNull(checks.get(0)[1], "nothing to compare the first check with");
        for (int i = 1; i < 4; i++) {
            assertEquals(checks.get(i - 1)[0], checks.get(i)[1]);
        }
        assertSame(target, checks.get(1)[2]);
        assertEquals(false, checks.get(1)[3]);
        assertEquals(true, checks.get(3)[3]);
        assertEquals(4, scripts, "nothing is described when nothing changed");
    }

    @Test
    void changesAreRecordedWithTheStepThatCausedThem() {
        waiter.run("click By.id: a", () -> { });
        counts.addAll(List.of(1L, 0L));
        waiter.run("click By.id: b", () -> { });

        assertEquals(1, waiter.lastFieldChanges().afterPrevious().listed().size());
        assertEquals(1, waiter.records().getFirst().step());
        assertTrue(waiter.records().getFirst().needsWait());

        counts.addAll(List.of(0L, 7L));
        waiter.run("click By.id: c", () -> { });
        assertEquals(6, waiter.lastFieldChanges().during().more());
        assertEquals(3, waiter.lastRecord() == null ? waiter.records().getLast().step() : waiter.lastRecord().step());
    }

    @Test
    void aTargetThatLeftThePageIsSaidToBeGone() {
        targetStale = true;

        waiter.runOn("click By.id: close", () -> target);

        assertNull(checks.getLast()[2]);
        assertEquals(true, checks.getLast()[4]);
        assertNotNull(checks.getLast()[1]);
    }

    @Test
    void aFailedStepAndAScriptStartAfresh() {
        assertThrows(IllegalStateException.class, () -> waiter.run("click By.id: broken", () -> {
            throw new IllegalStateException("no such element");
        }));
        assertNull(checks.getLast()[1], "what the failed step acted on isn't known");

        waiter.forgetFields();
        waiter.run("click By.id: next", () -> { });
        assertNull(checks.get(checks.size() - 2)[1]);
    }

    @Test
    void noPageScriptRunsWhileAnAlertIsOpen() {
        waiter.run("click By.id: delete", () -> alertOpen = true);
        assertEquals(1, scripts, "only the check before the click");

        waiter.run("acceptAlert", () -> alertOpen = false);
        assertEquals(2, scripts, "only the check after the alert was answered");
        assertNull(checks.getLast()[1]);
    }
}
