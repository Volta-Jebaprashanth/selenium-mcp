package com.voltajeba.selenium.mcp.webdriver;

import org.openqa.selenium.ElementNotInteractableException;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.NoAlertPresentException;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.NoSuchWindowException;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.UnhandledAlertException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chromium.HasCdp;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Applies a session's {@link AutoWaitSettings}: sets Selenium's implicit wait, and wraps every action
 * {@link Tools} performs so that, when enabled, it waits afterwards for the network and then for
 * animations to settle. Each action is logged as a {@link WaitRecord} of what it set off.
 * <p>
 * Settling is judged by {@code wait-tracker.js}, a page script that counts fetch/XHR requests and
 * animations - deliberately not by CDP network events, because a generated Selenium test can run the
 * same script ({@link WaitCodeGenerator} embeds it) and so wait for exactly the same thing. On Chrome/Edge
 * the script is registered with {@code Page.addScriptToEvaluateOnNewDocument} so it sees requests from
 * the start of each page load; elsewhere it is installed once a page has loaded, and a
 * {@link WaitRecord#trackerLate()} record says so. Timing out is not an error: the action already
 * happened, and the record says what was still busy.
 * <p>
 * A request can also start after a step has returned, once the idle time has passed (search-as-you-type). The
 * session doesn't wait longer for those: the tracker is asked about them when the next action starts or the
 * wait report is built ({@link #collectLateRequests()}), and they are added to the step's record.
 * <p>
 * With the default {@link AutoWaitSettings#NONE} nothing is tracked or waited for, as in plain Selenium.
 * Clicks that had to wait for a covering element are still recorded, since that wait is one the
 * generated test has to make too.
 * <p>
 * Around every action it also hands the page to a {@link FeedbackObserver}, if it has one, which reports the
 * toasts and alerts the action showed. One still on top of a control is added to the record of the step that
 * showed it, under every strategy, because a test that clicks there sooner has to wait it out. A
 * {@link FieldObserver} does the same for form fields the page itself filled in or changed. None of them runs a
 * page script while a JavaScript alert is open, before or after the action: the browser would dismiss the
 * alert, which a plain Selenium test wouldn't do. Settling asks the driver for an alert before every poll, since one
 * can open meanwhile, and stops when there is one ({@link WaitRecord#lateAlert()}).
 * <p>
 * It also reads the URL before and after each action that succeeds (after the settle, when there is one), and
 * records a {@link UrlChange} when they differ, so the agent can turn a route change into a {@code urlContains}
 * wait. Like the page scripts, the URL isn't read while an alert is open, since that too would dismiss it.
 * Under {@link AutoWaitSettings#NONE} a route that changes only after a response isn't seen yet when the action
 * returns. The URL each action left behind is therefore compared with the one the next action starts from, in the
 * same window, and a difference is put down to the earlier action ({@link #consumeLateUrlChange()}).
 */
public class AutoWaiter {

    static final String TRACKER_JS = loadTracker();

    private static final String MARK_JS =
            "var t = window.__seleniumMcpWait; if (!t) return false; t.mark(); return true;";
    private static final String STATUS_JS =
            "var t = window.__seleniumMcpWait; return t ? t.status(arguments[0], arguments[1]) : null;";
    private static final String RESTART_IDLE_JS =
            "var t = window.__seleniumMcpWait; if (t) t.restartIdle(arguments[0]);";
    private static final String LATE_JS =
            "var t = window.__seleniumMcpWait; "
                    + "return t && t.startedSince && t.id === arguments[0] ? t.startedSince(arguments[1]) : null;";
    /**
     * How long after a step a request may start and still be put down to it. An agent can take much longer than
     * this to choose its next step, and any polling or monitoring call made meanwhile would count otherwise.
     */
    static final long LATE_WINDOW_MILLIS = 5000;
    private static final long POLL_MILLIS = 50;
    private static final int MAX_RECORDS = 500;

    private final WebDriver driver;
    private final FeedbackObserver feedback;
    private final FieldObserver fields;
    private final List<WaitRecord> records = new ArrayList<>();
    private AutoWaitSettings settings = AutoWaitSettings.NONE;
    private String initScriptId;
    private int steps;
    private WaitRecord last;
    private StepEnd lastEnd;
    private UrlChange urlChange;
    private UrlChange lateUrlChange;
    private UrlEnd lastUrl;
    private volatile Step current = Step.NONE;

    /**
     * The last action started, and when it finished: {@link NetworkMonitor} tags each request with it, so a
     * request can be traced to the step that came before it.
     *
     * @param number        the step's number, as in {@link WaitRecord#step()}; 0 before the first action
     * @param action        what the step did, e.g. {@code click By.id: submit}; {@code null} before the first action
     * @param endedAtMillis when the action (and any wait after it) finished, or -1 while it is still running
     */
    public record Step(int number, String action, long endedAtMillis) {
        public static final Step NONE = new Step(0, null, -1);

        public boolean running() {
            return number > 0 && endedAtMillis < 0;
        }
    }

    /**
     * The page's URL changed across an action.
     *
     * @param step   the action's number, as in {@link Step#number()}
     * @param action what the action did, as in {@link Step#action()}
     * @param from   the URL before the action
     * @param to     the URL after it, read after the settle
     */
    public record UrlChange(int step, String action, String from, String to) {
    }

    /**
     * Where the tracker stood when a recorded step returned, to tell the requests that came later.
     *
     * @param step    the step's number, as in {@link WaitRecord#step()}
     * @param tracker the page's tracker; a page load replaces it, and the two can't be compared
     * @param lastId  the last request it had seen
     * @param at      the page's clock at that moment, in milliseconds
     */
    private record StepEnd(int step, String tracker, long lastId, long at) {
    }

    /**
     * The URL the last successful step left behind, to tell a change that came later.
     *
     * @param window the window it was read in: another one's URL can't be compared
     */
    private record UrlEnd(int step, String action, String url, String window) {
    }

    public AutoWaiter(WebDriver driver) {
        this(driver, null);
    }

    /**
     * @param feedback told about every action, or {@code null} to observe nothing
     */
    public AutoWaiter(WebDriver driver, FeedbackObserver feedback) {
        this(driver, feedback, null);
    }

    /**
     * @param feedback told about every action, or {@code null} to observe nothing
     * @param fields   likewise, for the form fields the page changes
     */
    public AutoWaiter(WebDriver driver, FeedbackObserver feedback, FieldObserver fields) {
        this.driver = driver;
        this.feedback = feedback;
        this.fields = fields;
    }

    public AutoWaitSettings getSettings() {
        return settings;
    }

    public void apply(AutoWaitSettings next) {
        if (!next.implicitWait().equals(settings.implicitWait())) {
            driver.manage().timeouts().implicitlyWait(next.implicitWait());
        }
        removeInitScript();
        settings = next;
        if (next.waitsAfterActions()) {
            String source = trackerSource();
            if (driver instanceof HasCdp cdp) {
                try {
                    Map<String, Object> result = cdp.executeCdpCommand(
                            "Page.addScriptToEvaluateOnNewDocument", Map.of("source", source));
                    initScriptId = String.valueOf(result.get("identifier"));
                } catch (WebDriverException e) {
                    rethrowIfBrowserGone(e);
                    // falls back to installing the tracker on each page once it has loaded
                }
            }
            install();
        }
    }

    /**
     * @return whether the tracker runs from the start of every page load (Chrome/Edge), rather than
     * being installed once a page has loaded
     */
    public boolean tracksFromPageStart() {
        return initScriptId != null;
    }

    /**
     * Runs {@code body}, then waits as the settings say and records what happened.
     */
    public void run(String action, Runnable body) {
        runCoverable(action, () -> {
            body.run();
            return ElementInteractor.Covered.NONE;
        });
    }

    /**
     * Like {@link #run}, for an action on one element.
     *
     * @param body performs the action and returns that element, whose own value isn't reported as changed by the page
     */
    public void runOn(String action, Supplier<WebElement> body) {
        runCoverable(action, () -> new ElementInteractor.Covered(null, Duration.ZERO, body.get()));
    }

    /**
     * Like {@link #runOn}, for keys sent to whichever element has the focus.
     */
    public void runKeys(String action, Runnable body) {
        runStep(action, true, () -> {
            body.run();
            return ElementInteractor.Covered.NONE;
        });
    }

    /**
     * Like {@link #runOn}, for an action that may first wait for a covering element to go.
     *
     * @param body performs the action and returns what covered its target, if anything, and the target
     */
    public void runCoverable(String action, Supplier<ElementInteractor.Covered> body) {
        runStep(action, false, body);
    }

    private void runStep(String action, boolean keys, Supplier<ElementInteractor.Covered> body) {
        last = null;
        urlChange = null;
        lateUrlChange = null;
        Step previous = current;
        int number = steps + 1;
        current = new Step(number, action, -1);
        Boolean alertAfter = null;
        ElementInteractor.Covered covered = null;
        try {
            boolean tracking = settings.waitsAfterActions();
            boolean alertBefore = alertOpen();
            String urlBefore = alertBefore ? null : currentUrl();
            compareWithLastUrl(urlBefore);
            if (feedback != null) {
                if (alertBefore) {
                    feedback.skipStep(current, previous);
                } else {
                    feedback.beforeStep(current, previous);
                    // a failed step isn't counted in steps, and has no record of its own
                    if (previous.number() == steps) {
                        recordCovering(previous, feedback.peek().afterPrevious());
                    }
                }
            }
            if (!alertBefore) {
                readLateRequests();
            }
            observeFieldsBefore(previous, alertBefore);
            // whatever starts from here on may be this action's, even if it fails
            lastEnd = null;
            if (tracking && !alertBefore) {
                mark();
            }
            covered = body.get();
            steps++;
            alertAfter = alertOpen();
            if (tracking) {
                record(settle(action, covered, alertAfter));
                // checked again, since an alert can open while the page settles
                alertAfter = alertAfter || alertOpen();
            } else if (covered.by() != null) {
                record(new WaitRecord(steps, action, covered.by(), covered.duration(), -1, -1,
                        Duration.ZERO, false, 0, List.of(), Duration.ZERO, false, false));
            }
            String urlAfter = alertAfter ? null : currentUrl();
            if (urlBefore != null && urlAfter != null && !urlAfter.equals(urlBefore)) {
                urlChange = new UrlChange(steps, action, urlBefore, urlAfter);
            }
            lastUrl = urlAfter == null ? null : new UrlEnd(steps, action, urlAfter, currentWindow());
        } catch (RuntimeException e) {
            if (!didNothing(e)) {
                // a later change may be this action's, which has no step to put it down to
                lastUrl = null;
            }
            throw e;
        } finally {
            current = new Step(number, action, System.currentTimeMillis());
            observeAfter(alertAfter, covered, keys);
        }
    }

    /**
     * Notes a URL that changed since the last successful step returned.
     *
     * @param url the URL this step starts from, or {@code null} if it couldn't be read
     */
    private void compareWithLastUrl(String url) {
        UrlEnd end = lastUrl;
        if (end == null || url == null) {
            lastUrl = null;
            return;
        }
        if (url.equals(end.url())) {
            return;
        }
        if (end.window() == null || !end.window().equals(currentWindow())) {
            lastUrl = null;
            return;
        }
        lateUrlChange = new UrlChange(end.step(), end.action(), end.url(), url);
        // if this step fails, the next one must not report the same change again
        lastUrl = new UrlEnd(end.step(), end.action(), url, end.window());
    }

    /**
     * @return whether {@code e} says the action never reached its element, so it can't have changed the page
     */
    private static boolean didNothing(RuntimeException e) {
        return e instanceof NoSuchElementException || e instanceof StaleElementReferenceException
                || e instanceof ElementNotInteractableException;
    }

    private void observeFieldsBefore(Step previous, boolean alertOpen) {
        if (fields == null) {
            return;
        }
        if (alertOpen) {
            fields.skipStep(current, previous);
            return;
        }
        fields.beforeStep(current, previous);
        if (previous.number() == steps) {
            recordFields(previous, fields.last().afterPrevious());
        }
    }

    /**
     * @param alertAfter whether an alert was open after the action, or {@code null} if the action failed
     *                   before that was checked
     * @param covered    what the action returned, or {@code null} if it failed
     * @param keys       whether the action sent keys to the focused element
     */
    private void observeAfter(Boolean alertAfter, ElementInteractor.Covered covered, boolean keys) {
        if (feedback == null && fields == null) {
            return;
        }
        try {
            boolean alertOpen = alertAfter != null ? alertAfter : alertOpen();
            if (fields != null) {
                observeFieldsAfter(alertOpen, covered, keys);
            }
            if (feedback != null && !alertOpen) {
                feedback.afterStep();
                FeedbackObserver.StepFeedback seen = feedback.peek();
                if (current.number() == steps && seen != null) {
                    recordCovering(current, seen.during());
                }
            }
        } catch (RuntimeException ignored) {
            // reporting must never replace the action's own outcome
        }
    }

    private void observeFieldsAfter(boolean alertOpen, ElementInteractor.Covered covered, boolean keys) {
        if (alertOpen || covered == null) {
            // after a failure, what the step acted on isn't known
            fields.startAfresh();
        }
        if (alertOpen) {
            return;
        }
        fields.afterStep(covered == null ? null : covered.element(), keys);
        if (current.number() == steps) {
            recordFields(current, fields.last().during());
        }
    }

    /**
     * Adds the messages that cover a control to the record of {@code step}, the last one that succeeded.
     */
    private void recordCovering(Step step, List<FeedbackObserver.Message> messages) {
        List<FeedbackObserver.Message> covering =
                messages.stream().filter(FeedbackObserver.Message::coversControls).toList();
        if (!covering.isEmpty()) {
            amend(step, record -> record.withCoveringMessages(covering));
        }
    }

    private void recordFields(Step step, FieldObserver.Changes changes) {
        if (!changes.isEmpty()) {
            amend(step, record -> record.withFieldChanges(changes.listed()));
        }
    }

    /**
     * Changes the record of {@code step}, the last one that succeeded, giving it one if it has none.
     */
    private void amend(Step step, UnaryOperator<WaitRecord> change) {
        if (step.number() == 0) {
            return;
        }
        if (records.isEmpty() || records.getLast().step() != step.number()) {
            add(WaitRecord.untracked(step.number(), step.action()));
        }
        WaitRecord before = records.getLast();
        WaitRecord updated = change.apply(before);
        records.set(records.size() - 1, updated);
        if (last == before) {
            last = updated;
        }
    }

    /**
     * @return what the observer saw around the last action, once (see {@link FeedbackObserver#consume()}),
     * or {@code null}
     */
    public FeedbackObserver.StepFeedback consumeFeedback() {
        return feedback == null ? null : feedback.consume();
    }

    /**
     * @return how the URL changed across the last action, or {@code null} if it didn't, the action failed, or
     * the URL couldn't be read without dismissing an alert
     */
    public UrlChange lastUrlChange() {
        return urlChange;
    }

    /**
     * @return how the URL changed between an earlier action's return and the start of the last one, once, or
     * {@code null}. The change names the earlier action: the last one that succeeded.
     */
    public UrlChange consumeLateUrlChange() {
        UrlChange change = lateUrlChange;
        lateUrlChange = null;
        return change;
    }

    /**
     * @return the fields the page itself changed around the last action, or {@code null} if none are observed
     */
    public FieldObserver.StepFields lastFieldChanges() {
        return fields == null ? null : fields.last();
    }

    /**
     * Says that something other than a step or the page may change form fields or the URL now, such as a script
     * the agent runs, so that the next step doesn't put that down to the page.
     */
    public void startAfresh() {
        lastUrl = null;
        if (fields != null) {
            fields.startAfresh();
        }
    }

    /**
     * @return the last action started (still running, or finished and when), or {@link Step#NONE} before the first
     */
    public Step currentStep() {
        return current;
    }

    /**
     * @return what the last action set off and waited for, or {@code null} if it was neither tracked nor
     * had to wait for a covering element
     */
    public WaitRecord lastRecord() {
        return last;
    }

    /**
     * Adds the requests that started since the last step returned to its record, for a report built before
     * another action does so. Does nothing while an alert is open, since the page can't be asked without
     * dismissing it, or if the browser is gone.
     */
    public void collectLateRequests() {
        if (lastEnd == null) {
            return;
        }
        try {
            if (!alertOpen()) {
                readLateRequests();
            }
        } catch (WebDriverException ignored) {
            // the records are still worth reporting without them
        }
    }

    private void readLateRequests() {
        StepEnd end = lastEnd;
        if (end == null || records.isEmpty() || records.getLast().step() != end.step()) {
            return;
        }
        Object result;
        try {
            result = ((JavascriptExecutor) driver).executeScript(LATE_JS, end.tracker(), end.lastId());
        } catch (WebDriverException e) {
            rethrowIfBrowserGone(e);
            return;
        }
        if (!(result instanceof List<?> started)) {
            return;
        }
        List<WaitRecord.LateRequest> late = new ArrayList<>();
        for (Object item : started) {
            if (item instanceof Map<?, ?> request) {
                long after = Math.max(0, longOf(request.get("at")) - end.at());
                if (after <= LATE_WINDOW_MILLIS) {
                    late.add(new WaitRecord.LateRequest(String.valueOf(request.get("url")), after));
                }
            }
        }
        if (!late.isEmpty()) {
            WaitRecord updated = records.getLast().withLateRequests(late);
            records.set(records.size() - 1, updated);
            if (last != null) {
                last = updated;
            }
        }
    }

    /**
     * @return the recorded actions in order, up to the most recent {@value #MAX_RECORDS}
     */
    public List<WaitRecord> records() {
        return List.copyOf(records);
    }

    public void clearRecords() {
        records.clear();
        steps = 0;
        last = null;
        lastEnd = null;
        urlChange = null;
        lateUrlChange = null;
        lastUrl = null;
    }

    /**
     * Unregisters the tracker from the browser, for an attached browser that outlives the session.
     */
    public void close() {
        try {
            removeInitScript();
        } catch (WebDriverException ignored) {
            // the browser or its debugging connection may already be gone
        }
        if (feedback != null) {
            feedback.close();
        }
    }

    /**
     * Asks the driver, not the page: any page script run while an alert is open dismisses it.
     */
    private boolean alertOpen() {
        try {
            driver.switchTo().alert();
            return true;
        } catch (NoAlertPresentException e) {
            return false;
        } catch (WebDriverException e) {
            rethrowIfBrowserGone(e);
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * @return the page's URL, or {@code null} if it couldn't be read: reporting must never replace the action's
     * own outcome
     */
    private String currentUrl() {
        try {
            return driver.getCurrentUrl();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String currentWindow() {
        try {
            return driver.getWindowHandle();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * @param alertOpen an alert is open, so the page can't be checked without dismissing it: nothing is waited for
     */
    private WaitRecord settle(String action, ElementInteractor.Covered covered, boolean alertOpen) {
        long networkIdle = settings.networkIdle().toMillis();
        long animationIdle = settings.animationIdle().toMillis();
        Settling settling = new Settling();
        settling.blocked = alertOpen;

        Duration networkWaited = Duration.ZERO;
        boolean networkTimedOut = false;
        if (settings.waitsForNetwork() && !settling.blocked) {
            long start = System.nanoTime();
            networkTimedOut = !settling.await("network", start + settings.networkTimeout().toNanos(),
                    networkIdle, animationIdle, Status::networkIdle);
            networkWaited = Duration.ofNanos(System.nanoTime() - start);
        }
        Duration animationWaited = Duration.ZERO;
        boolean animationTimedOut = false;
        if (settings.waitsForAnimations() && !settling.blocked) {
            long start = System.nanoTime();
            animationTimedOut = !settling.await("animations", start + settings.animationTimeout().toNanos(),
                    networkIdle, animationIdle, Status::animationsIdle);
            animationWaited = Duration.ofNanos(System.nanoTime() - start);
        }
        Status status = settling.latest;
        if (status != null && status.tracker() != null && !settling.blocked) {
            lastEnd = new StepEnd(steps, status.tracker(), status.lastId(), status.now());
        }
        return new WaitRecord(steps, action, covered.by(), covered.duration(),
                status == null ? 0 : status.requests(), status == null ? 0 : status.animations(),
                networkWaited, networkTimedOut, networkTimedOut && status != null ? status.pending() : 0,
                networkTimedOut && status != null ? status.pendingUrls() : List.of(),
                animationWaited, animationTimedOut, settling.trackerLate).withLateAlert(settling.alert);
    }

    /**
     * Polls the tracker for one settle phase, carrying what it learned into the next.
     */
    private final class Settling {
        Status latest;
        boolean trackerLate;
        boolean blocked;
        WaitRecord.LateAlert alert = WaitRecord.LateAlert.NONE;

        /**
         * Waits for {@code done}, with the idle time for {@code phase} counted from now - as the generated
         * {@code Waits} helper counts it from when it is called.
         *
         * @return {@code true} once {@code done} holds, {@code false} on timeout - or right away if an alert
         * or a closed window means the page can't be checked, in which case there is nothing to wait on
         */
        boolean await(String phase, long deadline, long networkIdle, long animationIdle, Predicate<Status> done) {
            if (stoppedByAlert()) {
                return true;
            }
            try {
                ((JavascriptExecutor) driver).executeScript(RESTART_IDLE_JS, phase);
            } catch (UnhandledAlertException | NoSuchWindowException e) {
                block(e);
                return true;
            } catch (WebDriverException e) {
                rethrowIfBrowserGone(e);
            }
            while (true) {
                if (stoppedByAlert()) {
                    return true;
                }
                Status status;
                try {
                    status = poll(networkIdle, animationIdle);
                } catch (UnhandledAlertException | NoSuchWindowException e) {
                    block(e);
                    return true;
                }
                if (status == Status.MISSING) {
                    if (stoppedByAlert()) {
                        // one that opens while the script runs makes it return nothing, and is still there
                        return true;
                    }
                    trackerLate = true;
                    install();
                } else if (status != null) {
                    latest = status;
                    if (done.test(status)) {
                        return true;
                    }
                }
                if (System.nanoTime() >= deadline) {
                    return false;
                }
                try {
                    Thread.sleep(POLL_MILLIS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }

        /**
         * Asks the driver before each script, because the script itself would dismiss the alert.
         */
        private boolean stoppedByAlert() {
            if (!alertOpen()) {
                return false;
            }
            blocked = true;
            alert = WaitRecord.LateAlert.OPEN;
            return true;
        }

        private void block(WebDriverException e) {
            blocked = true;
            if (e instanceof UnhandledAlertException) {
                // it opened after the check just before the script, too late to keep it
                alert = alertOpen() ? WaitRecord.LateAlert.OPEN : WaitRecord.LateAlert.DISMISSED;
            }
        }
    }

    /**
     * @return the tracker's status, {@link Status#MISSING} on a page without it, or {@code null} if the
     * page couldn't answer (e.g. mid-navigation)
     */
    private Status poll(long networkIdle, long animationIdle) {
        Object result;
        try {
            result = ((JavascriptExecutor) driver).executeScript(STATUS_JS, networkIdle, animationIdle);
        } catch (UnhandledAlertException | NoSuchWindowException e) {
            throw e;
        } catch (WebDriverException e) {
            rethrowIfBrowserGone(e);
            return null;
        }
        if (!(result instanceof Map<?, ?> map)) {
            return Status.MISSING;
        }
        return new Status(
                Boolean.TRUE.equals(map.get("networkIdle")),
                Boolean.TRUE.equals(map.get("animationsIdle")),
                intOf(map.get("pending")), stringsOf(map.get("pendingUrls")),
                intOf(map.get("requests")), intOf(map.get("animations")),
                map.get("tracker") instanceof String tracker ? tracker : null,
                longOf(map.get("lastId")), longOf(map.get("now")));
    }

    /**
     * @return the strings in a script's array result; empty for anything else, such as a tracker from an
     * older build that reports no URLs
     */
    private static List<String> stringsOf(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> strings = new ArrayList<>();
        for (Object item : list) {
            if (item != null) {
                strings.add(String.valueOf(item));
            }
        }
        return strings;
    }

    private void mark() {
        try {
            Object marked = ((JavascriptExecutor) driver).executeScript(MARK_JS);
            if (!Boolean.TRUE.equals(marked)) {
                install();
                ((JavascriptExecutor) driver).executeScript(MARK_JS);
            }
        } catch (WebDriverException e) {
            // e.g. an alert is open; the action itself will report anything that matters
            rethrowIfBrowserGone(e);
        }
    }

    private void install() {
        try {
            ((JavascriptExecutor) driver).executeScript(trackerSource());
        } catch (WebDriverException e) {
            rethrowIfBrowserGone(e);
        }
    }

    private void removeInitScript() {
        if (initScriptId != null && driver instanceof HasCdp cdp) {
            String id = initScriptId;
            initScriptId = null;
            cdp.executeCdpCommand("Page.removeScriptToEvaluateOnNewDocument", Map.of("identifier", id));
        }
    }

    private void record(WaitRecord record) {
        last = record;
        add(record);
    }

    private void add(WaitRecord record) {
        records.add(record);
        if (records.size() > MAX_RECORDS) {
            records.removeFirst();
        }
    }

    private String trackerSource() {
        return trackerSource(settings.ignoredUrls());
    }

    /**
     * @return the tracker script preceded by the ignore list it reads
     */
    static String trackerSource(List<String> ignoredUrls) {
        StringBuilder sb = new StringBuilder("window.__seleniumMcpWaitIgnore = [");
        for (int i = 0; i < ignoredUrls.size(); i++) {
            sb.append(i == 0 ? "" : ", ").append(jsString(ignoredUrls.get(i)));
        }
        return sb.append("];\n").append(TRACKER_JS).toString();
    }

    static String jsString(String value) {
        StringBuilder sb = new StringBuilder("'");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\'' -> sb.append("\\'");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '<' -> sb.append("\\x3c");
                default -> sb.append(c < 0x20 ? String.format("\\u%04x", (int) c) : String.valueOf(c));
            }
        }
        return sb.append('\'').toString();
    }

    private static int intOf(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }

    private static long longOf(Object value) {
        return value instanceof Number n ? n.longValue() : 0;
    }

    private static void rethrowIfBrowserGone(WebDriverException e) {
        if (BrowserSession.isBrowserGone(e)) {
            throw e;
        }
    }

    private static String loadTracker() {
        try (InputStream in = AutoWaiter.class.getResourceAsStream("wait-tracker.js")) {
            if (in == null) {
                throw new IllegalStateException("wait-tracker.js is missing from the classpath");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * @param tracker the tracker's id, or {@code null} from an older build's tracker, which has none
     */
    private record Status(boolean networkIdle, boolean animationsIdle, int pending, List<String> pendingUrls,
                          int requests, int animations, String tracker, long lastId, long now) {
        static final Status MISSING = new Status(false, false, 0, List.of(), 0, 0, null, 0, 0);
    }
}
