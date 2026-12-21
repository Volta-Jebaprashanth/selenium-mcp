package com.voltajeba.selenium.mcp.webdriver;

import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.openqa.selenium.Alert;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.NoAlertPresentException;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.UnhandledAlertException;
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

class AutoWaiterTest {

    /** Queued in place of a status: the page has no tracker, so the status script returns null. */
    private static final Object NO_TRACKER = new Object();

    private final List<String> scripts = new ArrayList<>();
    private final Deque<Object> statuses = new ArrayDeque<>();
    /** Answers to getCurrentUrl, in order; then {@link #pageUrl}. */
    private final Deque<String> urls = new ArrayDeque<>();
    private String pageUrl;
    /** If set, the page moves to this URL when the tracker's status is polled, as a route that follows a response. */
    private String urlOnStatus;
    private int urlReads;
    private boolean alertOpen;
    /** If set, an alert opens once the tracker's status has been polled. */
    private boolean alertOnStatus;
    /** If set, an alert opens just before a status poll, which dismisses it. */
    private boolean alertInPoll;
    private String window = "tab-1";
    /** The page's tracker, and the requests it has seen since the last step. A page load changes the id. */
    private String trackerId = "page-1";
    private List<Map<String, Object>> startedSince = List.of();
    private final WebDriver driver = mock(WebDriver.class, withSettings()
            .extraInterfaces(JavascriptExecutor.class)
            .defaultAnswer(invocation -> {
                String method = invocation.getMethod().getName();
                if (method.equals("manage")) {
                    return mock(WebDriver.Options.class, Answers.RETURNS_DEEP_STUBS);
                }
                if (method.equals("getCurrentUrl")) {
                    urlReads++;
                    return urls.isEmpty() ? pageUrl : urls.poll();
                }
                if (method.equals("getWindowHandle")) {
                    return window;
                }
                if (method.equals("switchTo")) {
                    return mock(WebDriver.TargetLocator.class, alertCall -> {
                        if (!alertCall.getMethod().getName().equals("alert")) {
                            return null;
                        }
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
                if (script.contains("t.status(")) {
                    if (alertInPoll) {
                        throw new UnhandledAlertException("dismissed");
                    }
                    alertOpen |= alertOnStatus;
                    if (urlOnStatus != null) {
                        pageUrl = urlOnStatus;
                    }
                    Object next = statuses.isEmpty() ? status(true, true, 0, 0, 0) : statuses.poll();
                    return next == NO_TRACKER ? null : next;
                }
                if (script.contains("t.startedSince(")) {
                    return trackerId.equals(invocation.getArgument(1)) ? startedSince : null;
                }
                return script.contains("t.mark()") ? Boolean.TRUE : null;
            }));
    private final AutoWaiter waiter = new AutoWaiter(driver);

    @Test
    void withNoStrategyAnActionRunsWithoutTouchingThePage() {
        waiter.run("click", () -> { });

        assertTrue(scripts.isEmpty());
        assertNull(waiter.lastRecord());
        assertTrue(waiter.records().isEmpty());
    }

    @Test
    void theCurrentStepIsRunningDuringAnActionAndRecordsWhenItEnded() {
        assertEquals(AutoWaiter.Step.NONE, waiter.currentStep());
        List<AutoWaiter.Step> during = new ArrayList<>();

        waiter.run("click By.id: save", () -> during.add(waiter.currentStep()));
        long ended = System.currentTimeMillis();

        assertEquals(1, during.getFirst().number());
        assertEquals("click By.id: save", during.getFirst().action());
        assertTrue(during.getFirst().running());
        AutoWaiter.Step after = waiter.currentStep();
        assertEquals(1, after.number());
        assertFalse(after.running());
        assertTrue(after.endedAtMillis() <= ended);

        assertThrows(IllegalStateException.class, () -> waiter.run("click By.id: broken", () -> {
            throw new IllegalStateException("no such element");
        }));
        assertEquals("click By.id: broken", waiter.currentStep().action());
        assertFalse(waiter.currentStep().running(), "a failed action still ends");
    }

    @Test
    void aCoveredClickIsRecordedEvenWithNoStrategy() {
        waiter.runCoverable("click By.id: save", () -> new ElementInteractor.Covered("div.loader", Duration.ofMillis(1200)));

        WaitRecord record = waiter.lastRecord();
        assertEquals("div.loader", record.coveredBy());
        assertEquals(Duration.ofMillis(1200), record.coveredFor());
        assertFalse(record.tracked());
        assertTrue(record.needsClickableWait());
        assertTrue(scripts.isEmpty());
    }

    @Test
    void anActionIsMarkedThenWaitedOnUntilTheNetworkIsIdle() {
        waiter.apply(settings(200, 0));
        scripts.clear();
        statuses.add(status(false, true, 1, 1, 0));
        statuses.add(status(true, true, 0, 1, 0));

        waiter.run("click By.id: load", () -> { });

        assertTrue(scripts.getFirst().contains("t.mark()"), scripts.toString());
        assertTrue(scripts.get(1).contains("restartIdle"), scripts.toString());
        WaitRecord record = waiter.lastRecord();
        assertEquals(1, record.requests());
        assertTrue(record.needsNetworkWait());
        assertFalse(record.networkTimedOut());
        assertEquals(1, record.step());
    }

    @Test
    void aPageWithoutTheTrackerGetsItInstalledAndIsReportedLate() {
        waiter.apply(settings(200, 0));
        statuses.add(NO_TRACKER);
        statuses.add(status(true, true, 0, 0, 0));

        waiter.run("navigate", () -> { });

        assertTrue(waiter.lastRecord().trackerLate());
        assertTrue(scripts.stream().filter(s -> s.contains("__seleniumMcpWait = t")).count() >= 2,
                "tracker should be installed on apply and again on the new page");
    }

    @Test
    void aTimeoutIsRecordedRatherThanThrown() {
        waiter.apply(new AutoWaitSettings(Duration.ZERO, Duration.ofMillis(200), Duration.ofMillis(150),
                Duration.ZERO, AutoWaitSettings.DEFAULT_TIMEOUT, List.of()));
        for (int i = 0; i < 100; i++) {
            Map<String, Object> status = new java.util.HashMap<>(status(false, true, 2, 2, 0));
            status.put("pendingUrls", List.of("/api/slow", "cdn.example.com/poll"));
            statuses.add(status);
        }

        waiter.run("click", () -> { });

        WaitRecord record = waiter.lastRecord();
        assertTrue(record.networkTimedOut());
        assertEquals(2, record.pending());
        assertEquals(List.of("/api/slow", "cdn.example.com/poll"), record.pendingUrls());
    }

    @Test
    void aTrackerThatNamesNoUrlsLeavesTheListEmpty() {
        waiter.apply(new AutoWaitSettings(Duration.ZERO, Duration.ofMillis(200), Duration.ofMillis(150),
                Duration.ZERO, AutoWaitSettings.DEFAULT_TIMEOUT, List.of()));
        for (int i = 0; i < 100; i++) {
            statuses.add(status(false, true, 1, 1, 0));
        }

        waiter.run("click", () -> { });

        assertEquals(1, waiter.lastRecord().pending());
        assertEquals(List.of(), waiter.lastRecord().pendingUrls());
    }

    @Test
    void requestsThatStartAfterAStepReturnedAreAddedToItsRecordAtTheNextAction() {
        waiter.apply(settings(200, 0));
        statuses.add(trackedStatus(10_000));
        waiter.run("sendKeys By.id: batch", () -> { });
        assertFalse(waiter.lastRecord().needsWait());

        startedSince = List.of(started("/api/suggest", 11_100), started("/rum", 40_000));
        waiter.run("click By.id: other", () -> { });

        WaitRecord typed = waiter.records().getFirst();
        assertEquals(List.of(new WaitRecord.LateRequest("/api/suggest", 1100)), typed.lateRequests(),
                "a request long after the step is not put down to it");
        assertTrue(typed.needsWait());
        assertEquals(0, typed.requests());
        assertEquals(List.of(), waiter.records().getLast().lateRequests());
        int late = indexOfScript("t.startedSince(");
        assertTrue(scripts.subList(late, scripts.size()).stream().anyMatch(s -> s.contains("t.mark()")),
                "read before the next step resets the tracker");
    }

    @Test
    void theLastStepsLateRequestsAreReadForTheReportAndNotAddedTwice() {
        waiter.apply(settings(200, 0));
        statuses.add(trackedStatus(10_000));
        waiter.run("sendKeys By.id: batch", () -> { });
        startedSince = List.of(started("/api/suggest", 11_100));

        waiter.collectLateRequests();
        waiter.collectLateRequests();

        assertEquals(1, waiter.records().getLast().lateRequests().size());
        assertEquals(waiter.records().getLast(), waiter.lastRecord());
    }

    @Test
    void aPageLoadInBetweenLeavesNothingToCompare() {
        waiter.apply(settings(200, 0));
        statuses.add(trackedStatus(10_000));
        waiter.run("click By.id: go", () -> { });
        trackerId = "page-2";
        startedSince = List.of(started("/api/home", 10_500));

        waiter.collectLateRequests();

        assertEquals(List.of(), waiter.records().getLast().lateRequests());
    }

    @Test
    void lateRequestsAreNotReadWhileAnAlertIsOpen() {
        waiter.apply(settings(200, 0));
        statuses.add(trackedStatus(10_000));
        waiter.run("click By.id: go", () -> { });
        startedSince = List.of(started("/api/late", 10_500));
        scripts.clear();
        alertOpen = true;

        waiter.collectLateRequests();
        waiter.run("acceptAlert", () -> { });

        assertTrue(scripts.isEmpty(), "a page script would dismiss the alert: " + scripts);
    }

    @Test
    void requestsAfterAFailedActionAreNotPutDownToTheStepBeforeIt() {
        waiter.apply(settings(200, 0));
        statuses.add(trackedStatus(10_000));
        waiter.run("click By.id: go", () -> { });
        assertThrows(IllegalStateException.class, () -> waiter.run("click By.id: broken", () -> {
            throw new IllegalStateException("no such element");
        }));
        startedSince = List.of(started("/api/late", 10_500));

        waiter.collectLateRequests();

        assertEquals(List.of(), waiter.records().getLast().lateRequests());
    }

    @Test
    void clearingRestartsTheStepCount() {
        waiter.apply(settings(0, 100));
        waiter.run("a", () -> { });
        waiter.run("b", () -> { });
        assertEquals(2, waiter.records().getLast().step());

        waiter.clearRecords();
        waiter.run("c", () -> { });

        assertEquals(1, waiter.records().size());
        assertEquals(1, waiter.lastRecord().step());
    }

    @Test
    void aUrlThatChangesAcrossAnActionIsRecordedUnderEveryStrategy() {
        urls.add("https://app.test/index.html#/login");
        urls.add("https://app.test/index.html#/app/home");

        waiter.run("click By.id: login", () -> { });

        AutoWaiter.UrlChange change = waiter.lastUrlChange();
        assertEquals(1, change.step());
        assertEquals("click By.id: login", change.action());
        assertEquals("https://app.test/index.html#/login", change.from());
        assertEquals("https://app.test/index.html#/app/home", change.to());
        assertTrue(scripts.isEmpty(), "reading the URL runs no page script");

        urls.add("https://app.test/a");
        urls.add("https://app.test/a");
        waiter.run("click By.id: stay", () -> { });
        assertNull(waiter.lastUrlChange(), "an unchanged URL records nothing, and the last change is cleared");
    }

    @Test
    void theUrlIsReadAfterTheSettle() {
        pageUrl = "https://app.test/#/a";
        urlOnStatus = "https://app.test/#/b";

        waiter.run("click By.id: go", () -> { });
        assertNull(waiter.lastUrlChange(), "with no settle, a route that changes after a response isn't seen yet");

        waiter.apply(settings(200, 0));
        pageUrl = "https://app.test/#/a";
        statuses.add(status(false, true, 1, 1, 0));
        statuses.add(status(true, true, 0, 1, 0));
        waiter.run("click By.id: go", () -> { });

        assertEquals("https://app.test/#/b", waiter.lastUrlChange().to());
    }

    @Test
    void theUrlIsNotReadWhileAnAlertIsOpen() {
        alertOpen = true;
        urls.add("https://app.test/a");
        urls.add("https://app.test/b");

        waiter.run("click By.id: confirm", () -> { });

        assertEquals(0, urlReads, "reading the URL would dismiss the alert");
        assertNull(waiter.lastUrlChange());

        alertOpen = false;
        waiter.run("acceptAlert", () -> alertOpen = true);
        assertEquals(1, urlReads, "the URL before the action is read, but not after it opened an alert");
        assertNull(waiter.lastUrlChange());
    }

    @Test
    void aFailedActionRecordsNoUrlChange() {
        urls.add("https://app.test/a");
        urls.add("https://app.test/b");

        assertThrows(IllegalStateException.class, () -> waiter.run("click By.id: broken", () -> {
            throw new IllegalStateException("no such element");
        }));

        assertNull(waiter.lastUrlChange());
    }

    @Test
    void aUrlThatChangesAfterAStepReturnedIsPutDownToThatStepOnce() {
        pageUrl = "https://app.test/#/login";
        waiter.run("click By.id: login", () -> { });
        assertNull(waiter.consumeLateUrlChange());

        pageUrl = "https://app.test/#/home";
        waiter.run("click By.id: menu", () -> { });

        assertNull(waiter.lastUrlChange(), "this step changed nothing");
        assertEquals(new AutoWaiter.UrlChange(1, "click By.id: login", "https://app.test/#/login",
                "https://app.test/#/home"), waiter.consumeLateUrlChange());
        assertNull(waiter.consumeLateUrlChange(), "reported once");
        waiter.run("click By.id: item", () -> { });
        assertNull(waiter.consumeLateUrlChange());
    }

    @Test
    void aWindowSwitchBetweenStepsIsNotAUrlChange() {
        pageUrl = "https://app.test/a";
        waiter.run("click By.id: open", () -> { });

        window = "tab-2";
        pageUrl = "https://app.test/b";
        waiter.run("click By.id: other", () -> { });
        assertNull(waiter.consumeLateUrlChange());

        pageUrl = "https://app.test/c";
        waiter.run("click By.id: next", () -> { });
        assertEquals(2, waiter.consumeLateUrlChange().step(), "the new window is followed from its first step");
    }

    @Test
    void aStepThatFindsNoElementLeavesTheLateChangeToTheStepBefore() {
        pageUrl = "https://app.test/a";
        waiter.run("click By.id: go", () -> { });
        assertThrows(NoSuchElementException.class, () -> waiter.run("click By.id: early", () -> {
            throw new NoSuchElementException("not yet");
        }));

        pageUrl = "https://app.test/b";
        assertThrows(NoSuchElementException.class, () -> waiter.run("click By.id: early", () -> {
            throw new NoSuchElementException("still not");
        }));
        assertEquals("click By.id: go", waiter.consumeLateUrlChange().action(), "a failed step reports it too");

        waiter.run("click By.id: there", () -> { });
        assertNull(waiter.consumeLateUrlChange(), "and it is not reported again");
    }

    @Test
    void aFailureThatMayHaveChangedThePageOrAScriptStartsTheUrlAfresh() {
        pageUrl = "https://app.test/a";
        waiter.run("click By.id: go", () -> { });
        assertThrows(IllegalStateException.class, () -> waiter.run("navigate https://app.test/b", () -> {
            throw new IllegalStateException("timed out");
        }));
        pageUrl = "https://app.test/b";
        waiter.run("click By.id: x", () -> { });
        assertNull(waiter.consumeLateUrlChange());

        waiter.startAfresh();
        pageUrl = "https://app.test/c";
        waiter.run("click By.id: y", () -> { });
        assertNull(waiter.consumeLateUrlChange());
    }

    @Test
    void anAlertThatOpensWhileSettlingStopsTheWaitAndGetsNoMoreScripts() {
        waiter.apply(settings(200, 200));
        scripts.clear();
        alertOnStatus = true;
        statuses.add(status(false, true, 1, 1, 0));

        waiter.run("click By.id: delete", () -> { });

        assertTrue(scripts.getLast().contains("t.status("), "nothing runs once the alert is open: " + scripts);
        assertEquals(1, scripts.stream().filter(s -> s.contains("t.status(")).count());
        WaitRecord record = waiter.lastRecord();
        assertEquals(WaitRecord.LateAlert.OPEN, record.lateAlert());
        assertFalse(record.networkTimedOut());
        assertTrue(record.needsWait());
        assertEquals(1, urlReads, "the URL is not read after it either");
    }

    @Test
    void theObserversLeaveAnAlertThatOpenedWhileSettlingAlone() {
        AutoWaiter observed = new AutoWaiter(driver, new FeedbackObserver(driver), new FieldObserver(driver));
        observed.apply(settings(200, 0));
        alertOnStatus = true;
        statuses.add(status(false, true, 1, 1, 0));

        observed.run("click By.id: delete", () -> { });

        assertTrue(scripts.getLast().contains("t.status("), scripts.getLast());
    }

    @Test
    void anAlertThatOpensJustBeforeAPollIsRecordedAsDismissed() {
        waiter.apply(settings(200, 0));
        alertInPoll = true;

        waiter.run("click By.id: delete", () -> { });

        assertEquals(WaitRecord.LateAlert.DISMISSED, waiter.lastRecord().lateAlert());
    }

    @Test
    void anAlertThatOpensDuringAPollIsNotTakenForAPageWithoutTheTracker() {
        waiter.apply(settings(200, 0));
        scripts.clear();
        alertOnStatus = true;
        statuses.add(NO_TRACKER);

        waiter.run("click By.id: delete", () -> { });

        assertTrue(scripts.getLast().contains("t.status("), "the tracker is not installed again: " + scripts.getLast());
        assertEquals(WaitRecord.LateAlert.OPEN, waiter.lastRecord().lateAlert());
        assertFalse(waiter.lastRecord().trackerLate());
    }

    @Test
    void anAlertTheActionItselfOpenedIsNotALateOne() {
        waiter.apply(settings(200, 0));

        waiter.run("click By.id: confirm", () -> alertOpen = true);

        assertEquals(WaitRecord.LateAlert.NONE, waiter.lastRecord().lateAlert());
        assertFalse(waiter.lastRecord().needsWait());
    }

    @Test
    void theIgnoreListIsPassedToThePageAsJavaScriptStrings() {
        String source = AutoWaiter.trackerSource(List.of("/poll", "it's", "</script>"));

        assertTrue(source.startsWith("window.__seleniumMcpWaitIgnore = ['/poll', 'it\\'s', '\\x3c/script>'];\n"), source);
    }

    @Test
    void settingsRejectNegativeDurations() {
        assertThrows(IllegalArgumentException.class, () -> new AutoWaitSettings(Duration.ofSeconds(-1),
                Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO, List.of()));
        AutoWaitSettings blanks = new AutoWaitSettings(Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO,
                Duration.ZERO, List.of(" ", " /poll "));
        assertEquals(List.of("/poll"), blanks.ignoredUrls());
        assertTrue(AutoWaitSettings.NONE.isNone());
    }

    private int indexOfScript(String part) {
        for (int i = 0; i < scripts.size(); i++) {
            if (scripts.get(i).contains(part)) {
                return i;
            }
        }
        throw new AssertionError("no script contains " + part + ": " + scripts);
    }

    private static Map<String, Object> trackedStatus(long now) {
        Map<String, Object> status = new java.util.HashMap<>(status(true, true, 0, 0, 0));
        status.putAll(Map.of("tracker", "page-1", "lastId", 7L, "now", now));
        return status;
    }

    private static Map<String, Object> started(String url, long at) {
        return Map.of("id", 8L, "url", url, "at", at);
    }

    private static AutoWaitSettings settings(long networkIdleMillis, long animationIdleMillis) {
        return new AutoWaitSettings(Duration.ZERO, Duration.ofMillis(networkIdleMillis), AutoWaitSettings.DEFAULT_TIMEOUT,
                Duration.ofMillis(animationIdleMillis), AutoWaitSettings.DEFAULT_TIMEOUT, List.of());
    }

    private static Map<String, Object> status(boolean networkIdle, boolean animationsIdle, long pending, long requests,
                                              long animations) {
        return Map.of("networkIdle", networkIdle, "animationsIdle", animationsIdle,
                "pending", pending, "requests", requests, "animations", animations);
    }
}
