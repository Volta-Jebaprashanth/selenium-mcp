package com.voltajeba.selenium.mcp.webdriver;

import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.openqa.selenium.Alert;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.NoAlertPresentException;
import org.openqa.selenium.WebDriver;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

class FeedbackObserverTest {

    /** Queued in place of a report: the page has no observer, so the take script returns null. */
    private static final Object NO_OBSERVER = new Object();

    private final List<String> scripts = new ArrayList<>();
    private final Deque<Object> reports = new ArrayDeque<>();
    /** What the covers script answers. */
    private Object covers;
    private boolean alertOpen;

    private final WebDriver driver = mock(WebDriver.class, withSettings()
            .extraInterfaces(JavascriptExecutor.class)
            .defaultAnswer(invocation -> {
                String method = invocation.getMethod().getName();
                if (method.equals("manage")) {
                    return mock(WebDriver.Options.class, Answers.RETURNS_DEEP_STUBS);
                }
                if (method.equals("switchTo")) {
                    return mock(WebDriver.TargetLocator.class, i -> {
                        if (!alertOpen) {
                            throw new NoAlertPresentException();
                        }
                        return mock(Alert.class);
                    });
                }
                if (!method.equals("executeScript")) {
                    return null;
                }
                String script = invocation.getArgument(0);
                scripts.add(script);
                if (script.contains("f.take()")) {
                    Object next = reports.isEmpty() ? report() : reports.poll();
                    return next == NO_OBSERVER ? null : next;
                }
                if (script.contains("coveringMessage")) {
                    return covers;
                }
                return script.contains("t.mark()") ? Boolean.TRUE : null;
            }));
    private final AutoWaiter waiter = new AutoWaiter(driver, new FeedbackObserver(driver));

    private static Map<String, Object> report(Map<?, ?>... messages) {
        return Map.of("messages", List.of(messages), "dropped", 0L);
    }

    private static Map<String, Object> message(String text, long afterMillis, long shownMillis) {
        return Map.of("element", "div", "css", "[role='alert']", "text", text, "firstLine", text,
                "afterMillis", afterMillis, "shownMillis", shownMillis);
    }

    @Test
    void messagesAreSplitIntoThoseBeforeTheStepAndThoseDuringIt() {
        waiter.run("click By.id: save", () -> { });
        waiter.consumeFeedback();
        reports.add(report(message("Saved", 350, -1L)));
        reports.add(report(message("Batch 42 created", 120, 300L)));

        waiter.run("click By.id: close", () -> { });

        FeedbackObserver.StepFeedback feedback = waiter.consumeFeedback();
        assertEquals(2, feedback.step());
        assertEquals("click By.id: save", feedback.previous().action());
        assertEquals("Saved", feedback.afterPrevious().getFirst().text());
        assertTrue(feedback.afterPrevious().getFirst().stillShown());
        FeedbackObserver.Message during = feedback.during().getFirst();
        assertEquals("Batch 42 created", during.text());
        assertEquals(120, during.afterMillis());
        assertEquals(300, during.shownMillis());
        assertTrue(feedback.checked());
        assertNull(waiter.consumeFeedback(), "handed over once");
    }

    private static Map<String, Object> covered(String... controls) {
        return Map.of("controls", List.of(controls), "more", 0L);
    }

    @Test
    void thePageIsAskedWhatAMessageCoversOnlyWhileOneIsShown() {
        reports.add(report());
        reports.add(report(message("Saved", 10, 300L)));

        waiter.run("click By.id: save", () -> { });

        assertTrue(scripts.stream().noneMatch(s -> s.contains("coveringMessage")));
        assertTrue(waiter.records().isEmpty());
    }

    @Test
    void aMessageLeftOnTopOfAControlIsRecordedWithTheStepThatShowedIt() {
        waiter.run("click By.id: save", () -> { });
        covers = List.of(covered("By.id(\"close\")"));
        reports.add(report(message("Saved", 350, -1L)));

        waiter.run("click By.id: next", () -> { });

        assertEquals(List.of("By.id(\"close\")"), waiter.consumeFeedback().afterPrevious().getFirst().covers());
        assertEquals(1, waiter.records().size(), "the second step showed nothing");
        WaitRecord record = waiter.records().getFirst();
        assertEquals("click By.id: save", record.action());
        assertEquals("Saved", record.coveringMessages().getFirst().text());
        assertTrue(record.needsWait());
        assertFalse(record.needsClickableWait(), "the step's own target wasn't covered");
        assertNull(waiter.lastRecord(), "the last step has no record");
    }

    @Test
    void aFailedStepsMessageIsNotPutDownToAnotherStep() {
        waiter.run("click By.id: open", () -> { });
        covers = List.of(covered("By.id(\"close\")"));
        reports.add(report());
        reports.add(report(message("Failed", 10, -1L)));
        assertThrows(IllegalStateException.class, () -> waiter.run("click By.id: save", () -> {
            throw new IllegalStateException("no such element");
        }));
        assertTrue(waiter.consumeFeedback().during().getFirst().coversControls(), "still reported with the failure");

        reports.add(report(message("Failed again", 10, -1L)));
        waiter.run("click By.id: next", () -> { });

        assertTrue(waiter.records().isEmpty(), waiter.records().toString());
    }

    @Test
    void aPageWithoutTheObserverGetsItInstalled() {
        reports.add(NO_OBSERVER);

        waiter.run("click By.id: save", () -> { });

        assertTrue(scripts.stream().anyMatch(s -> s.equals(FeedbackObserver.SOURCE)));
        assertTrue(waiter.consumeFeedback().isEmpty());
    }

    @Test
    void noPageScriptRunsWhileAnAlertIsOpen() {
        waiter.apply(new AutoWaitSettings(Duration.ZERO, Duration.ofMillis(100), Duration.ofSeconds(1),
                Duration.ZERO, Duration.ofSeconds(1), List.of()));
        int[] atClick = new int[1];

        waiter.run("click By.id: delete", () -> {
            atClick[0] = scripts.size();
            alertOpen = true;
        });

        assertEquals(List.of(), scripts.subList(atClick[0], scripts.size()),
                "a script after the click would dismiss its alert");
        assertEquals(Duration.ZERO, waiter.lastRecord().networkWaited());

        int before = scripts.size();
        waiter.run("acceptAlert", () -> alertOpen = false);

        List<String> during = scripts.subList(before, scripts.size());
        assertFalse(during.isEmpty(), "once the alert is answered the page is checked again");
        assertFalse(during.getFirst().contains("t.mark()"), "nothing ran before the alert was answered: " + during);
    }

    @Test
    void reportingNeverReplacesTheActionsOwnFailure() {
        reports.add(report());
        reports.add(report(message("Failed", 10, -1L)));

        try {
            waiter.run("click By.id: save", () -> {
                throw new IllegalStateException("no such element");
            });
        } catch (IllegalStateException expected) {
            // the action's own exception
        }

        assertEquals("Failed", waiter.consumeFeedback().during().getFirst().text(),
                "a failed step still reports what the page showed");
    }
}
