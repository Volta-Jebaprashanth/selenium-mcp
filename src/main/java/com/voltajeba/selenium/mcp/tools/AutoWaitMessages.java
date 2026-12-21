package com.voltajeba.selenium.mcp.tools;

import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.ElementNotInteractableException;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.StaleElementReferenceException;
import com.voltajeba.selenium.mcp.webdriver.AutoWaitSettings;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver;
import com.voltajeba.selenium.mcp.webdriver.FieldObserver;
import com.voltajeba.selenium.mcp.webdriver.Tools;
import com.voltajeba.selenium.mcp.webdriver.WaitRecord;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The text that keeps an agent's generated tests in step with the session's wait strategy: what the
 * strategy is, a note after each action that set something off (and which {@code Waits} call the
 * generated test needs there), a hint when an action fails the way a missing wait makes it fail, and
 * the session's wait report.
 * <p>
 * This server is for generating Selenium tests, so it never waits behind the agent's back - but every
 * wait it does make, or that the page needed, is spelled out, because the generated test has to make it too.
 */
final class AutoWaitMessages {

    static final String SNIPPETS_POINTER = "Before writing test code, call getWaitReport (which steps need a wait) "
            + "and getWaitCodeSnippets (the Java for those waits).";

    /**
     * The settings recommended for almost every app: they don't change what the generated test does, since
     * every wait they make is reported as one the test needs, but without them requests and animations an
     * action sets off go unseen, and the test misses waits that only matter on a slow CI run.
     */
    static final String RECOMMENDED_SETTINGS = "networkIdleMillis=500 and animationIdleMillis=300";

    static final String RECOMMENDATION = "Recommended: call setAutoWait with " + RECOMMENDED_SETTINGS
            + " (plus implicitWaitSeconds if the target framework sets an implicit wait), or pass them to openBrowser. "
            + "Each action then reports the requests and animations it set off and the wait the generated test needs "
            + "after it, including waits that only matter on a slow CI run. Without them, only clicks that had to wait "
            + "for a covering element are reported.";

    private static final int MAX_LATE_URLS = 5;
    private static final int ALERT_TIMEOUT_SECONDS = 10;

    private static final String DELAYED_REQUESTS = "A delayed request (search-as-you-type) can still follow.";

    private AutoWaitMessages() {
    }

    static String describe(AutoWaitSettings settings) {
        if (settings.isNone()) {
            return "none - plain Selenium: no implicit wait, nothing waited for after actions";
        }
        List<String> parts = new ArrayList<>();
        parts.add(settings.implicitWait().isZero() ? "no implicit wait" : "implicit wait " + format(settings.implicitWait()));
        parts.add(settings.waitsForNetwork()
                ? "network idle " + format(settings.networkIdle()) + " after actions (timeout " + format(settings.networkTimeout()) + ")"
                : "no network wait");
        parts.add(settings.waitsForAnimations()
                ? "animations idle " + format(settings.animationIdle()) + " after actions (timeout " + format(settings.animationTimeout()) + ")"
                : "no animation wait");
        if (!settings.ignoredUrls().isEmpty()) {
            parts.add("ignoring requests to URLs containing " + String.join(", ", settings.ignoredUrls()));
        }
        return String.join("; ", parts);
    }

    /**
     * @return the lines an open/connect tool adds to its result, stating the session's wait strategy
     */
    static String sessionOpened(Tools tools) {
        AutoWaitSettings settings = settingsOf(tools);
        if (settings == null) {
            return "";
        }
        String text = "\nWait strategy: " + describe(settings) + ".";
        if (!settings.waitsAfterActions()) {
            text += " " + RECOMMENDATION;
        }
        return text + " " + SNIPPETS_POINTER;
    }

    /**
     * @return a note on what the last action set off and what the generated test needs for it, then how it
     * changed the URL ({@link UrlNotes}), the fields the page changed ({@link FieldNotes}) and the toasts and
     * alerts it showed around the action
     * ({@link FeedbackNotes}), or an empty string when there is nothing to say
     */
    static String afterAction(BrowserSessions sessions, Tools tools) {
        return waitNote(tools) + UrlNotes.beforeLastStep(tools) + UrlNotes.forLastStep(tools) + FieldNotes.forLastStep(tools)
                + FeedbackNotes.forLastStep(sessions, tools);
    }

    private static String waitNote(Tools tools) {
        WaitRecord record;
        try {
            record = tools.getLastWaitRecord();
        } catch (RuntimeException e) {
            return "";
        }
        if (record == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        if (record.needsClickableWait()) {
            parts.add("The target was covered by " + record.coveredBy() + " when the click was attempted; it got "
                    + "through after " + format(record.coveredFor()) + ". Depending on the browser and driver version, a "
                    + "plain Selenium click there fails with ElementClickInterceptedException, so in the generated test "
                    + "wait for it first: Waits.clickable(driver, <locator>).");
        }
        if (record.needsAlertWait()) {
            parts.add(alertNote(record));
        } else if (needsFollowUp(record)) {
            parts.add(settled(record) + " In the generated test, follow this step with: " + followUp(record) + ";");
        }
        if (record.networkTimedOut()) {
            parts.add("The network was still busy when the wait timed out after " + format(record.networkWaited()) + " ("
                    + inFlight(record) + "); carried on anyway. Don't follow this step with "
                    + "Waits.networkIdle or Waits.afterAction in the generated test: they would time out the same way "
                    + "and fail it. Either a request the next step depends on is slow - then wait for the element the "
                    + "next step uses, with a timeout longer than the " + format(record.networkWaited()) + " seen here: "
                    + longerClickableWait(record, "<locator>") + " - or these are background requests (analytics, "
                    + "long polling) - then " + ignoreAdvice(record, settingsOf(tools)) + ".");
        }
        if (record.animationTimedOut()) {
            parts.add("Animations were still running when the wait timed out; carried on anyway.");
        }
        if (record.trackerLate() && record.tracked()) {
            parts.add("This browser can't track requests a page makes while it loads, so any made during this load "
                    + "were missed; in the generated test, also wait for the element the next step needs.");
        }
        return parts.isEmpty() ? "" : "\n[auto-wait] " + String.join(" ", parts);
    }

    /**
     * @return a hint for failures a missing wait typically causes, then a URL change ({@link UrlNotes}) and the
     * fields the page changed ({@link FieldNotes}) since the previous step, and the toasts and alerts it showed around this one ({@link FeedbackNotes}) - one may be what covered the target - or an empty string
     */
    static String failureHint(BrowserSessions sessions, Tools tools, Exception e) {
        return waitHint(tools, e) + UrlNotes.beforeLastStep(tools) + FieldNotes.forLastStep(tools) + FeedbackNotes.forLastStep(sessions, tools);
    }

    private static String waitHint(Tools tools, Exception e) {
        if (!(e instanceof NoSuchElementException || e instanceof ElementClickInterceptedException
                || e instanceof ElementNotInteractableException || e instanceof StaleElementReferenceException)) {
            return "";
        }
        AutoWaitSettings settings = settingsOf(tools);
        if (settings == null) {
            return "";
        }
        if (settings.isNone()) {
            return "\nHint: this session has no wait strategy, so this ran the moment the previous step returned - as a "
                    + "plain Selenium test would. If the page was still loading or animating, the generated test needs an "
                    + "explicit wait before this step (waitForClickable / waitForVisible here, Waits.clickable in the test), "
                    + "Recommended: call setAutoWait with " + RECOMMENDED_SETTINGS + " and repeat the flow, so each "
                    + "step reports the wait it needs.";
        }
        return "\nHint: the session's waits (" + describe(settings) + ") weren't enough for this step. The generated "
                + "test needs an explicit wait for this element before it (waitForClickable / waitForVisible here, "
                + "Waits.clickable in the test).";
    }

    /**
     * @return the session's wait report: the steps whose generated code needs a wait, and which one
     */
    static String report(Tools tools) {
        List<WaitRecord> records = tools.getWaitRecords();
        long needing = records.stream().filter(WaitRecord::needsWait).count();
        StringBuilder sb = new StringBuilder("Wait strategy: ").append(describe(tools.getAutoWait())).append(".\n");
        boolean tracking = tools.getAutoWait().waitsAfterActions() || records.stream().anyMatch(WaitRecord::tracked);
        if (needing == 0) {
            sb.append(records.isEmpty() ? "No actions recorded yet." : "None of the " + records.size()
                    + " recorded action(s) set off anything before it returned, so none needs a wait the session could "
                    + "see. " + DELAYED_REQUESTS);
        } else {
            sb.append(needing).append(" of ").append(records.size())
                    .append(" recorded action(s) need a wait in the generated test:\n");
            for (int i = 0; i < records.size(); i++) {
                if (records.get(i).needsWait()) {
                    WaitRecord next = i + 1 < records.size() ? records.get(i + 1) : null;
                    sb.append(reportLine(records.get(i), next, tools.getAutoWait())).append('\n');
                }
            }
            sb.append("Steps not listed set off nothing before they returned. " + DELAYED_REQUESTS);
        }
        if (!tracking) {
            sb.append("\nRequest and animation tracking is off, so only clicks that had to wait for a covering element, "
                    + "messages left on top of a control, and fields the page itself changed, are recorded. Recommended: call setAutoWait with " + RECOMMENDED_SETTINGS + ", then repeat "
                    + "the flow to see which steps set off requests or animations.");
        }
        return sb.toString();
    }

    /**
     * @param next the step recorded after this one, or {@code null}: when this step's network wait timed out,
     *             the explicit wait the test needs instead is on the element that step uses
     */
    private static String reportLine(WaitRecord record, WaitRecord next, AutoWaitSettings settings) {
        List<String> needs = new ArrayList<>();
        if (record.needsClickableWait()) {
            needs.add("covered by " + record.coveredBy() + " -> Waits.clickable(driver, <locator>) before it");
        }
        if (record.needsAlertWait()) {
            needs.add("a JavaScript alert opened after it returned -> " + followUp(record) + " after it, then answer "
                    + "the alert, with no Waits.networkIdle/animationsIdle/afterAction before that");
        } else if (needsFollowUp(record)) {
            needs.add(triggered(record) + " -> " + followUp(record) + " after it");
        }
        if (record.networkTimedOut()) {
            String target = next != null && usesElement(next)
                    ? "before step " + next.step() + " (" + next.action() + "), wait for its element"
                    : "wait for the element the next step uses";
            needs.add("network never went idle (" + inFlight(record) + " after " + format(record.networkWaited())
                    + "), so not Waits.networkIdle/afterAction, which would time out too -> " + target
                    + " with a longer timeout: " + longerClickableWait(record, "<locator>")
                    + "; or, if those are background requests, " + ignoreAdvice(record, settings));
        }
        if (record.needsResultWait()) {
            needs.add(lateRequests(record) + " -> Waits.networkIdle can miss them, so wait for their result (e.g. the "
                    + "suggestion option) before a step that needs it; if they are background requests, add their URL "
                    + "to setAutoWait's ignoreUrls");
        }
        for (FeedbackObserver.Message message : record.coveringMessages()) {
            needs.add("left " + message.element() + " \"" + message.text() + "\" on top of "
                    + FeedbackNotes.coveredControls(message) + " -> " + FeedbackNotes.clickableWait(message)
                    + " before clicking " + (FeedbackNotes.coversOne(message) ? "it" : "one of them"));
        }
        for (FieldObserver.Change change : record.fieldChanges()) {
            needs.add(FieldNotes.reportNeed(change));
        }
        return " " + record.step() + ". " + record.action() + " - " + String.join("; ", needs);
    }

    /**
     * Whether a {@code Waits} call follows the step. {@code Waits.networkIdle} (and {@code afterAction}, which
     * includes it) throws when the network doesn't go idle in time, so a step whose network wait timed out
     * here is never followed by one: the test would fail there. Its animations still get {@code animationsIdle}.
     * A step an alert followed gets the wait for that alert instead of either.
     */
    static boolean needsFollowUp(WaitRecord record) {
        return record.tracked()
                && (record.needsAlertWait() || networkWaitHelps(record) || record.needsAnimationWait());
    }

    private static boolean networkWaitHelps(WaitRecord record) {
        return record.needsNetworkWait() && !record.networkTimedOut();
    }

    /**
     * @return e.g. {@code "2 request(s) in flight: /api/hang, cdn.example.com/poll"}, or just the count when the
     * tracker reported no URLs
     */
    private static String inFlight(WaitRecord record) {
        String count = record.pending() + " request(s) in flight";
        if (record.pendingUrls().isEmpty()) {
            return count;
        }
        String more = record.pending() > record.pendingUrls().size() ? ", ..." : "";
        return count + ": " + String.join(", ", record.pendingUrls()) + more;
    }

    /**
     * @return e.g. {@code "3 request(s) started after it returned: /api/suggest x2 (1.1s after), /rum (3s after)"},
     * each URL once with when it was first requested, since typing often repeats the same call
     */
    private static String lateRequests(WaitRecord record) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, Long> first = new LinkedHashMap<>();
        for (WaitRecord.LateRequest request : record.lateRequests()) {
            counts.merge(request.url(), 1, Integer::sum);
            first.putIfAbsent(request.url(), request.afterMillis());
        }
        List<String> urls = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (urls.size() == MAX_LATE_URLS) {
                urls.add("...");
                break;
            }
            urls.add(entry.getKey() + (entry.getValue() > 1 ? " x" + entry.getValue() : "")
                    + " (" + format(Duration.ofMillis(first.get(entry.getKey()))) + " after)");
        }
        return record.lateRequests().size() + " request(s) started after it returned: " + String.join(", ", urls);
    }

    /**
     * @return how to leave the step's in-flight requests out of the waits: a ready {@code ignoreUrls} value,
     * which keeps the session's current list, when the tracker named them
     */
    private static String ignoreAdvice(WaitRecord record, AutoWaitSettings settings) {
        if (record.pendingUrls().isEmpty()) {
            return "add their URL to setAutoWait's ignoreUrls";
        }
        Set<String> urls = new LinkedHashSet<>();
        if (settings != null) {
            urls.addAll(settings.ignoredUrls());
        }
        urls.addAll(record.pendingUrls());
        return "call setAutoWait with ignoreUrls=\"" + String.join(",", urls) + "\" (or a shorter part of those URLs "
                + "that matches only background requests); getWaitCodeSnippets then carries it into the test";
    }

    /**
     * Element actions are recorded as {@code "<action> <By>"}, and every {@code By} prints as {@code By.<strategy>: ...}.
     */
    private static boolean usesElement(WaitRecord record) {
        return record.action() != null && record.action().contains(" By.");
    }

    /**
     * @return a {@code Waits.clickable} call whose timeout is about twice what the session waited, in whole seconds
     */
    private static String longerClickableWait(WaitRecord record, String locator) {
        long seconds = Math.max(1, Math.round(record.networkWaited().toMillis() / 1000.0)) * 2;
        return "Waits.clickable(driver, " + locator + ", Duration.ofSeconds(" + seconds + "))";
    }

    private static String settled(WaitRecord record) {
        List<String> waited = new ArrayList<>();
        if (!record.networkWaited().isZero()) {
            waited.add(format(record.networkWaited()) + " for network idle");
        }
        if (!record.animationWaited().isZero()) {
            waited.add(format(record.animationWaited()) + " for animations");
        }
        String set = "This step " + triggered(record) + ".";
        return waited.isEmpty() ? set : set + " Waited " + String.join(", ", waited) + ".";
    }

    private static String triggered(WaitRecord record) {
        List<String> what = new ArrayList<>();
        if (record.requests() > 0) {
            what.add(record.requests() + " request(s)");
        }
        if (record.animations() > 0) {
            what.add(record.animations() + " animation(s)");
        }
        return what.isEmpty() ? "kept the page busy" : "set off " + String.join(" and ", what);
    }

    /**
     * @return what the alert that opened while the page settled means for this session and the test
     */
    private static String alertNote(WaitRecord record) {
        String state = record.lateAlert() == WaitRecord.LateAlert.OPEN
                ? "A JavaScript alert opened while the page settled after this step. The wait stopped there and the "
                        + "alert is still open."
                : "A JavaScript alert opened just as the session checked whether the page had settled, and that check "
                        + "made the browser dismiss it. Repeat the flow if you need to read or accept it.";
        return state + " In the generated test, follow this step with: " + followUp(record) + "; then accept or "
                + "dismiss the alert. Don't call Waits.networkIdle, animationsIdle or afterAction before that: they run "
                + "a page script, which fails while an alert is open.";
    }

    static String followUp(WaitRecord record) {
        if (record.needsAlertWait()) {
            long waited = record.networkWaited().plus(record.animationWaited()).toMillis();
            return "new WebDriverWait(driver, Duration.ofSeconds("
                    + Math.max(ALERT_TIMEOUT_SECONDS, (long) Math.ceil(waited * 2 / 1000.0))
                    + ")).until(ExpectedConditions.alertIsPresent())";
        }
        boolean network = networkWaitHelps(record);
        boolean animations = record.needsAnimationWait();
        if (network && animations) {
            return "Waits.afterAction(driver)";
        }
        return network ? "Waits.networkIdle(driver)" : "Waits.animationsIdle(driver)";
    }

    private static AutoWaitSettings settingsOf(Tools tools) {
        try {
            return tools.isBrowserOpen() ? tools.getAutoWait() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String format(Duration duration) {
        long millis = duration.toMillis();
        if (millis < 1000) {
            return millis + "ms";
        }
        return millis % 1000 == 0 ? millis / 1000 + "s" : String.format("%.1fs", millis / 1000.0);
    }
}
