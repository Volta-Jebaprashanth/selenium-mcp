package com.voltajeba.selenium.mcp.tools;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.TimeoutException;
import com.voltajeba.selenium.mcp.webdriver.AutoWaitSettings;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver;
import com.voltajeba.selenium.mcp.webdriver.Tools;
import com.voltajeba.selenium.mcp.webdriver.WaitRecord;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AutoWaitMessagesTest {

    private static final AutoWaitSettings NETWORK = WaitTools.toSettings(null, 500L, null, 300L, null, "/poll, ,hotjar");

    private final Tools tools = mock(Tools.class);
    private final BrowserSessions sessions = new BrowserSessions(5);

    AutoWaitMessagesTest() {
        when(tools.isBrowserOpen()).thenReturn(true);
        when(tools.getAutoWait()).thenReturn(NETWORK);
    }

    @Test
    void toolParametersBecomeSettings() {
        assertEquals(Duration.ZERO, NETWORK.implicitWait());
        assertEquals(Duration.ofMillis(500), NETWORK.networkIdle());
        assertEquals(AutoWaitSettings.DEFAULT_TIMEOUT, NETWORK.networkTimeout());
        assertEquals(List.of("/poll", "hotjar"), NETWORK.ignoredUrls());
        assertTrue(WaitTools.toSettings(null, null, null, null, null, null).isNone());
        assertThrows(IllegalArgumentException.class, () -> WaitTools.toSettings(-1, null, null, null, null, null));
    }

    @Test
    void theStrategyIsDescribedInFull() {
        assertEquals("no implicit wait; network idle 500ms after actions (timeout 10s); animations idle 300ms after "
                + "actions (timeout 10s); ignoring requests to URLs containing /poll, hotjar", AutoWaitMessages.describe(NETWORK));
        assertTrue(AutoWaitMessages.describe(AutoWaitSettings.NONE).startsWith("none - plain Selenium"));
    }

    @Test
    void anActionThatSetOffRequestsSaysWhichWaitTheTestNeeds() {
        when(tools.getLastWaitRecord()).thenReturn(record(Duration.ZERO, 2, 0, false));

        String note = AutoWaitMessages.afterAction(sessions, tools);

        assertTrue(note.startsWith("\n[auto-wait] This step set off 2 request(s). Waited 820ms for network idle."), note);
        assertTrue(note.endsWith("follow this step with: Waits.networkIdle(driver);"), note);
    }

    @Test
    void requestsAndAnimationsTogetherNeedAfterAction() {
        when(tools.getLastWaitRecord()).thenReturn(record(Duration.ZERO, 1, 1, false));

        assertTrue(AutoWaitMessages.afterAction(sessions, tools).contains("Waits.afterAction(driver)"));
    }

    @Test
    void aQuietActionGetsNoNote() {
        when(tools.getLastWaitRecord()).thenReturn(record(Duration.ZERO, 0, 0, false));

        assertEquals("", AutoWaitMessages.afterAction(sessions, tools));
    }

    @Test
    void aCoveredClickNeedsAClickableWait() {
        when(tools.getLastWaitRecord()).thenReturn(record(Duration.ofMillis(1500), 0, 0, false));

        String note = AutoWaitMessages.afterAction(sessions, tools);

        assertTrue(note.contains("covered by div.spinner when the click was attempted; it got through after 1.5s"), note);
        assertTrue(note.contains("Waits.clickable(driver, <locator>)"), note);
    }

    @Test
    void aTimeoutSuggestsIgnoringBackgroundRequests() {
        when(tools.getLastWaitRecord()).thenReturn(record(Duration.ZERO, 1, 0, true));

        assertTrue(AutoWaitMessages.afterAction(sessions, tools).contains("add their URL to setAutoWait's ignoreUrls"));
    }

    @Test
    void anAlertThatOpensWhileSettlingIsWaitedForInsteadOfTheNetwork() {
        WaitRecord record = lateAlert(WaitRecord.LateAlert.OPEN);
        when(tools.getLastWaitRecord()).thenReturn(record);
        when(tools.getWaitRecords()).thenReturn(List.of(record));

        String note = AutoWaitMessages.afterAction(sessions, tools);

        assertTrue(note.contains("the alert is still open. In the generated test, follow this step with: new "
                + "WebDriverWait(driver, Duration.ofSeconds(16)).until(ExpectedConditions.alertIsPresent());"), note);
        assertFalse(note.contains("Waits.networkIdle(driver)"), note);
        assertTrue(StepCode.page(tools, "step();").endsWith("step(); new WebDriverWait(driver, Duration.ofSeconds(16))"
                + ".until(ExpectedConditions.alertIsPresent());"));
        String report = AutoWaitMessages.report(tools);
        assertTrue(report.contains("a JavaScript alert opened after it returned -> new WebDriverWait("), report);
        assertFalse(report.contains("Waits.networkIdle(driver)"), report);
    }

    @Test
    void anAlertTheSessionDismissedIsSaidToBeGone() {
        WaitRecord record = lateAlert(WaitRecord.LateAlert.DISMISSED);
        when(tools.getLastWaitRecord()).thenReturn(record);

        String note = AutoWaitMessages.afterAction(sessions, tools);

        assertTrue(note.contains("made the browser dismiss it"), note);
        assertFalse(note.contains("still open"), note);
    }

    private static WaitRecord lateAlert(WaitRecord.LateAlert alert) {
        return new WaitRecord(1, "click By.id: delete", null, Duration.ZERO, 1, 0, Duration.ofSeconds(8), false, 0,
                List.of(), Duration.ZERO, false, false, List.of(), List.of(), List.of(), alert);
    }

    @Test
    void aTimedOutNetworkWaitIsNotPrescribedToTheTest() {
        when(tools.getLastWaitRecord()).thenReturn(record(Duration.ZERO, 1, 0, true));

        String note = AutoWaitMessages.afterAction(sessions, tools);

        assertFalse(note.contains("follow this step with:"), note);
        assertTrue(note.contains("timed out after 10s (1 request(s) in flight)"), note);
        assertTrue(note.contains("Don't follow this step with Waits.networkIdle or Waits.afterAction"), note);
        assertTrue(note.contains("a request the next step depends on is slow"), note);
        assertTrue(note.contains("Waits.clickable(driver, <locator>, Duration.ofSeconds(20))"), note);
    }

    @Test
    void aTimeoutNamesTheRequestsInFlightAndAReadyIgnoreList() {
        when(tools.getLastWaitRecord()).thenReturn(new WaitRecord(1, "click By.id: login", null, Duration.ZERO, 3, 0,
                AutoWaitSettings.DEFAULT_TIMEOUT, true, 7, List.of("/api/login", "/poll", "cdn.example.com/beacon"),
                Duration.ZERO, false, false));

        String note = AutoWaitMessages.afterAction(sessions, tools);

        assertTrue(note.contains("(7 request(s) in flight: /api/login, /poll, cdn.example.com/beacon, ...)"), note);
        // the session already ignores /poll and hotjar: the value keeps them, without repeating /poll
        assertTrue(note.contains("ignoreUrls=\"/poll,hotjar,/api/login,cdn.example.com/beacon\""), note);
    }

    @Test
    void theReportNamesTheRequestsInFlightToo() {
        when(tools.getWaitRecords()).thenReturn(List.of(new WaitRecord(1, "click By.id: login", null, Duration.ZERO,
                1, 0, AutoWaitSettings.DEFAULT_TIMEOUT, true, 1, List.of("/api/login"), Duration.ZERO, false, false)));

        String report = AutoWaitMessages.report(tools);

        assertTrue(report.contains("network never went idle (1 request(s) in flight: /api/login after 10s)"), report);
        assertTrue(report.contains("ignoreUrls=\"/poll,hotjar,/api/login\""), report);
    }

    @Test
    void aTimedOutNetworkWaitStillPrescribesItsAnimationWait() {
        when(tools.getLastWaitRecord()).thenReturn(record(Duration.ZERO, 1, 2, true));

        String note = AutoWaitMessages.afterAction(sessions, tools);

        assertTrue(note.contains("follow this step with: Waits.animationsIdle(driver);"), note);
        assertFalse(note.contains("Waits.afterAction(driver)"), note);
        assertFalse(note.contains("Waits.networkIdle(driver)"), note);
    }

    @Test
    void theReportPointsATimedOutStepAtTheNextStepsElement() {
        when(tools.getWaitRecords()).thenReturn(List.of(
                record(1, "click By.id: login", Duration.ZERO, 1, 2, true),
                record(2, "click By.linkText: Labor", Duration.ZERO, 0, 0, false),
                record(3, "click By.id: slow", Duration.ZERO, 1, 0, true)));

        String report = AutoWaitMessages.report(tools);

        assertTrue(report.contains(" 1. click By.id: login - set off 1 request(s) and 2 animation(s) -> "
                + "Waits.animationsIdle(driver) after it; network never went idle (1 request(s) in flight after 10s)"),
                report);
        assertTrue(report.contains("before step 2 (click By.linkText: Labor), wait for its element with a longer timeout: "
                + "Waits.clickable(driver, <locator>, Duration.ofSeconds(20))"), report);
        assertTrue(report.contains(" 3. click By.id: slow - network never went idle"), report);
        assertTrue(report.contains("wait for the element the next step uses"), report);
        assertFalse(report.contains("Waits.afterAction(driver)"), report);
        assertFalse(report.contains("Waits.networkIdle(driver)"), report);
    }

    @Test
    void failuresAMissingWaitCausesGetAHint() {
        when(tools.getAutoWait()).thenReturn(AutoWaitSettings.NONE);

        assertTrue(AutoWaitMessages.failureHint(sessions, tools, new NoSuchElementException("x"))
                .contains("this session has no wait strategy"));
        assertTrue(AutoWaitMessages.failureHint(sessions, tools, new ElementClickInterceptedException("x"))
                .contains("Waits.clickable"));
        assertEquals("", AutoWaitMessages.failureHint(sessions, tools, new TimeoutException("x")));
    }

    @Test
    void theReportListsOnlyTheStepsThatNeedAWait() {
        when(tools.getWaitRecords()).thenReturn(List.of(
                record(1, "click By.id: nothing", Duration.ZERO, 0, 0, false),
                record(2, "click By.id: save", Duration.ZERO, 3, 0, false),
                record(3, "click By.id: under", Duration.ofMillis(400), 0, 0, false)));

        String report = AutoWaitMessages.report(tools);

        assertTrue(report.contains("2 of 3 recorded action(s) need a wait"), report);
        assertTrue(report.contains(" 2. click By.id: save - set off 3 request(s) -> Waits.networkIdle(driver) after it"), report);
        assertTrue(report.contains(" 3. click By.id: under - covered by div.spinner -> Waits.clickable(driver, <locator>) before it"), report);
        assertTrue(!report.contains("By.id: nothing"), report);
        assertTrue(report.contains("Steps not listed set off nothing before they returned. A delayed request "
                + "(search-as-you-type) can still follow."), report);
        assertFalse(report.contains("need no wait"), report);
    }

    @Test
    void theReportNamesRequestsThatStartedAfterAStepReturned() {
        when(tools.getWaitRecords()).thenReturn(List.of(new WaitRecord(1, "sendKeys By.id: batch", null, Duration.ZERO,
                0, 0, Duration.ofMillis(500), false, 0, List.of(), Duration.ZERO, false, false,
                List.of(new WaitRecord.LateRequest("/api/suggest", 1100), new WaitRecord.LateRequest("/api/suggest", 1400),
                        new WaitRecord.LateRequest("/rum", 3000)))));

        String report = AutoWaitMessages.report(tools);

        assertTrue(report.contains("1 of 1 recorded action(s) need a wait"), report);
        assertTrue(report.contains(" 1. sendKeys By.id: batch - 3 request(s) started after it returned: "
                + "/api/suggest x2 (1.1s after), /rum (3s after) -> Waits.networkIdle can miss them, so wait for "
                + "their result"), report);
        assertFalse(report.contains("Waits.networkIdle(driver)"), report);
    }

    @Test
    void theReportNamesTheControlsAMessageWasLeftOnTopOf() {
        FeedbackObserver.Message toast = new FeedbackObserver.Message(FeedbackObserver.Kind.MESSAGE, "div.toast", ".toast",
                "Saved", "Saved", 400, -1, List.of("By.id(\"close\")"), 0);
        when(tools.getWaitRecords()).thenReturn(List.of(new WaitRecord(1, "click By.id: save", null, Duration.ZERO,
                0, 0, Duration.ofMillis(500), false, 0, List.of(), Duration.ZERO, false, false, List.of(), List.of(toast), List.of(),
                WaitRecord.LateAlert.NONE)));

        String report = AutoWaitMessages.report(tools);

        assertTrue(report.contains("1 of 1 recorded action(s) need a wait"), report);
        assertTrue(report.contains(" 1. click By.id: save - left div.toast \"Saved\" on top of By.id(\"close\") -> "
                + "Waits.clickable(driver, By.id(\"close\")) before clicking it"), report);
    }

    @Test
    void withoutTrackingTheReportSaysHowToTurnItOn() {
        when(tools.getAutoWait()).thenReturn(AutoWaitSettings.NONE);
        when(tools.getWaitRecords()).thenReturn(List.of());

        String report = AutoWaitMessages.report(tools);

        assertTrue(report.contains("No actions recorded yet."), report);
        assertTrue(report.contains("tracking is off"), report);
    }

    @Test
    void openingStatesTheStrategyAndWhereTheCodeIs() {
        when(tools.getAutoWait()).thenReturn(AutoWaitSettings.NONE);

        String note = AutoWaitMessages.sessionOpened(tools);

        assertTrue(note.startsWith("\nWait strategy: none - plain Selenium"), note);
        assertTrue(note.contains(AutoWaitMessages.RECOMMENDATION), note);
        assertTrue(note.endsWith(AutoWaitMessages.SNIPPETS_POINTER), note);
    }

    @Test
    void openingWithOnlyAnImplicitWaitStillRecommendsTracking() {
        when(tools.getAutoWait()).thenReturn(new AutoWaitSettings(Duration.ofSeconds(5), Duration.ZERO,
                AutoWaitSettings.DEFAULT_TIMEOUT, Duration.ZERO, AutoWaitSettings.DEFAULT_TIMEOUT, List.of()));

        assertTrue(AutoWaitMessages.sessionOpened(tools).contains(AutoWaitMessages.RECOMMENDATION));
    }

    @Test
    void openingWithTrackingDoesNotRecommendIt() {
        when(tools.getAutoWait()).thenReturn(new AutoWaitSettings(Duration.ZERO, Duration.ofMillis(500),
                AutoWaitSettings.DEFAULT_TIMEOUT, Duration.ofMillis(300), AutoWaitSettings.DEFAULT_TIMEOUT, List.of()));

        assertFalse(AutoWaitMessages.sessionOpened(tools).contains("Recommended"));
    }

    private static WaitRecord record(Duration covered, int requests, int animations, boolean networkTimedOut) {
        return record(1, "click", covered, requests, animations, networkTimedOut);
    }

    private static WaitRecord record(int step, String action, Duration covered, int requests, int animations,
                                     boolean networkTimedOut) {
        return new WaitRecord(step, action, covered.isZero() ? null : "div.spinner", covered, requests, animations,
                networkTimedOut ? AutoWaitSettings.DEFAULT_TIMEOUT : requests > 0 ? Duration.ofMillis(820) : Duration.ZERO,
                networkTimedOut, networkTimedOut ? 1 : 0, List.of(),
                Duration.ZERO, false, false);
    }
}
