package com.voltajeba.selenium.mcp.webdriver;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * What one action set off and what was waited for around it, as recorded by {@link AutoWaiter}.
 * <p>
 * The counts say what the action <em>triggered</em> - requests and animations that started after it -
 * however quickly they finished. That, not how long this session happened to wait, is what tells a
 * generated test it needs a wait at this step: a request that took 40ms against a local app can take
 * seconds in CI.
 *
 * @param coveredBy     what covered a click's target when the click was attempted, or {@code null}
 * @param coveredFor    how long the click then took to get through
 * @param requests      fetch/XHR requests started by the action ({@code -1} when not tracked)
 * @param animations    finite CSS/Web animations started by the action ({@code -1} when not tracked)
 * @param pending       requests still in flight when the network wait timed out
 * @param pendingUrls   up to 5 of those requests, as path only (host and path for another origin), with no
 *                      query string; empty when the wait didn't time out
 * @param trackerLate   the action loaded a new page and the tracker could only be installed after it
 *                      loaded, so requests made during the load were not seen
 * @param lateRequests  requests that started after the step returned, oldest first; known only once the next
 *                      action starts or the wait report is built, and empty until then
 * @param coveringMessages toasts and other messages the action showed that were still on top of a control when
 *                      it returned, or when the next action started
 * @param fieldChanges  form fields the page itself filled in, changed or cleared after the action, seen when it
 *                      returned or when the next action started
 * @param lateAlert     whether a JavaScript alert opened while the page settled after the action
 */
public record WaitRecord(int step, String action, String coveredBy, Duration coveredFor,
                         int requests, int animations,
                         Duration networkWaited, boolean networkTimedOut, int pending, List<String> pendingUrls,
                         Duration animationWaited, boolean animationTimedOut,
                         boolean trackerLate, List<LateRequest> lateRequests,
                         List<FeedbackObserver.Message> coveringMessages,
                         List<FieldObserver.Change> fieldChanges, LateAlert lateAlert) {

    /**
     * A JavaScript alert that opened after the action, while the session waited for the page to settle. The wait
     * stops there. {@code DISMISSED} means the alert opened between the check for one and the page script that
     * followed, so the browser dismissed it.
     */
    public enum LateAlert { NONE, OPEN, DISMISSED }

    /**
     * A request that started after the step had returned, such as search-as-you-type sending its query once
     * typing pauses. {@code Waits.networkIdle} can miss it, since the network may count as idle before it starts.
     *
     * @param url         its path (host and path for another origin), with no query string
     * @param afterMillis how long after the step returned it started
     */
    public record LateRequest(String url, long afterMillis) {
    }

    public WaitRecord {
        pendingUrls = pendingUrls == null ? List.of() : List.copyOf(pendingUrls);
        lateRequests = lateRequests == null ? List.of() : List.copyOf(lateRequests);
        coveringMessages = coveringMessages == null ? List.of() : List.copyOf(coveringMessages);
        fieldChanges = fieldChanges == null ? List.of() : List.copyOf(fieldChanges);
    }

    /**
     * A step that left no message on top of a control, and after which the page changed no field.
     */
    public WaitRecord(int step, String action, String coveredBy, Duration coveredFor, int requests, int animations,
                      Duration networkWaited, boolean networkTimedOut, int pending, List<String> pendingUrls,
                      Duration animationWaited, boolean animationTimedOut, boolean trackerLate,
                      List<LateRequest> lateRequests) {
        this(step, action, coveredBy, coveredFor, requests, animations, networkWaited, networkTimedOut, pending,
                pendingUrls, animationWaited, animationTimedOut, trackerLate, lateRequests, List.of(), List.of(),
                LateAlert.NONE);
    }

    /**
     * A step that has just returned, so nothing can have followed it yet.
     */
    public WaitRecord(int step, String action, String coveredBy, Duration coveredFor, int requests, int animations,
                      Duration networkWaited, boolean networkTimedOut, int pending, List<String> pendingUrls,
                      Duration animationWaited, boolean animationTimedOut, boolean trackerLate) {
        this(step, action, coveredBy, coveredFor, requests, animations, networkWaited, networkTimedOut, pending,
                pendingUrls, animationWaited, animationTimedOut, trackerLate, List.of());
    }

    WaitRecord withLateRequests(List<LateRequest> late) {
        return new WaitRecord(step, action, coveredBy, coveredFor, requests, animations, networkWaited, networkTimedOut,
                pending, pendingUrls, animationWaited, animationTimedOut, trackerLate, late, coveringMessages,
                fieldChanges, lateAlert);
    }

    /**
     * A step nothing was tracked for and that waited for nothing.
     */
    static WaitRecord untracked(int step, String action) {
        return new WaitRecord(step, action, null, Duration.ZERO, -1, -1,
                Duration.ZERO, false, 0, List.of(), Duration.ZERO, false, false);
    }

    WaitRecord withCoveringMessages(List<FeedbackObserver.Message> more) {
        List<FeedbackObserver.Message> all = new ArrayList<>(coveringMessages);
        all.addAll(more);
        return new WaitRecord(step, action, coveredBy, coveredFor, requests, animations, networkWaited, networkTimedOut,
                pending, pendingUrls, animationWaited, animationTimedOut, trackerLate, lateRequests, all,
                fieldChanges, lateAlert);
    }

    WaitRecord withFieldChanges(List<FieldObserver.Change> more) {
        List<FieldObserver.Change> all = new ArrayList<>(fieldChanges);
        all.addAll(more);
        return new WaitRecord(step, action, coveredBy, coveredFor, requests, animations, networkWaited, networkTimedOut,
                pending, pendingUrls, animationWaited, animationTimedOut, trackerLate, lateRequests, coveringMessages, all,
                lateAlert);
    }

    WaitRecord withLateAlert(LateAlert alert) {
        return new WaitRecord(step, action, coveredBy, coveredFor, requests, animations, networkWaited, networkTimedOut,
                pending, pendingUrls, animationWaited, animationTimedOut, trackerLate, lateRequests, coveringMessages,
                fieldChanges, alert);
    }

    public boolean tracked() {
        return requests >= 0;
    }

    public boolean needsClickableWait() {
        return coveredBy != null;
    }

    public boolean needsNetworkWait() {
        return requests > 0 || networkTimedOut;
    }

    public boolean needsAnimationWait() {
        return animations > 0 || animationTimedOut;
    }

    /**
     * @return whether requests followed the step that only a wait for their result covers reliably
     */
    public boolean needsResultWait() {
        return !lateRequests.isEmpty();
    }

    /**
     * @return whether the step left a message on top of a control, which a click there has to wait out
     */
    public boolean leavesControlsCovered() {
        return !coveringMessages.isEmpty();
    }

    /**
     * @return whether the page changed a field after the step, which a test that uses its value has to wait for
     */
    public boolean changesFields() {
        return !fieldChanges.isEmpty();
    }

    /**
     * @return whether an alert followed the step, which a test has to wait for before it answers it. It can't wait
     * for the page to settle there: that takes a page script, which fails while an alert is open.
     */
    public boolean needsAlertWait() {
        return lateAlert != LateAlert.NONE;
    }

    /**
     * @return whether the generated test needs a wait at this step
     */
    public boolean needsWait() {
        return needsClickableWait() || needsNetworkWait() || needsAnimationWait() || needsResultWait()
                || leavesControlsCovered() || changesFields() || needsAlertWait();
    }
}
