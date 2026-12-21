// Records the feedback messages a page shows - toasts, alerts, status and live regions - so a step's result
// can say what appeared while it ran, or after it returned. A reporting script, not a wait: it never delays
// anything and is not part of the generated Waits helper. FeedbackObserver runs it inside a function, after
// var FEEDBACK_SELECTOR, var LOADING_SELECTOR, ClickabilityChecker.STATE_FN (for shortDescription),
// FeedbackObserver.CSS_FN (for locatorCss) and ClickabilityChecker.LOADING_CSS_FN (for loadingCss), so nothing
// leaks into the page.
if (window.__seleniumMcpFeedback) return;

var MAX_ENTRIES = 20, TEXT_MAX = 120, LINE_MAX = 80;
// A plain role=status spinner is only recognisable by its text.
var LOADING_TEXT = /^(loading|please wait)([\s,.\u2026]+(loading|please wait))*[\s.\u2026]*$/i;
var pending = [];
var lastText = new WeakMap();
// Messages that were hidden when last looked at. One revealed by a CSS transition is still hidden when its
// class changes, and no mutation follows, so these are looked at again when a transition ends and in take().
var hidden = new Set();
var dropped = 0;
var mark = Date.now();

// No opacity check: a fading-in toast is still at opacity 0 when its class changes, and no later mutation
// would bring it back for a second look.
function shown(el) {
    if (!el.isConnected) return false;
    var r = el.getBoundingClientRect();
    if (r.width <= 0 || r.height <= 0) return false;
    var cs = window.getComputedStyle(el);
    return cs.visibility !== 'hidden' && cs.visibility !== 'collapse';
}

function transparent(el) {
    for (var e = el; e; e = e.parentElement) {
        if (window.getComputedStyle(e).opacity === '0') return true;
    }
    return false;
}

function rawText(el) {
    return (el.innerText || el.textContent || '').trim();
}

function collapse(s) {
    return s.replace(/\s+/g, ' ');
}

function clip(s, n) {
    return s.length > n ? s.slice(0, n) + '...' : s;
}

function firstLine(raw) {
    var lines = raw.split(/\n/);
    for (var i = 0; i < lines.length; i++) {
        var line = lines[i].replace(/\s+/g, ' ').trim();
        if (line) return line;
    }
    return '';
}

// The selector for a loading indicator, or null for any other message. Only the element itself is matched: a
// toast can hold a progress bar (its countdown), and a busy page can show a toast.
function indicatorCss(el, text) {
    if (el.matches(LOADING_SELECTOR)) return loadingCss(el);
    return LOADING_TEXT.test(text) ? locatorCss(el) : null;
}

function consider(el) {
    if (!shown(el)) {
        lastText.delete(el);
        if (el.isConnected) hidden.add(el);
        else hidden.delete(el);
        return;
    }
    hidden.delete(el);
    // the innermost message wins: a live region holding a toast reports the toast
    var inner = el.querySelectorAll(FEEDBACK_SELECTOR);
    for (var i = 0; i < inner.length; i++) {
        if (shown(inner[i])) return;
    }
    var raw = rawText(el);
    var text = collapse(raw);
    if (!text || lastText.get(el) === text) return;
    lastText.set(el, text);
    var now = Date.now();
    var indicator = indicatorCss(el, text);
    for (var i = 0; i < pending.length; i++) {
        if (pending[i].el === el && !pending[i].goneAt) {
            if (!pending[i].indicator !== !indicator) {
                // "Loading..." became "Saved" in the same element, or the reverse: two messages, not one
                pending[i].goneAt = now;
                break;
            }
            pending[i].indicator = indicator;
            pending[i].text = text;
            pending[i].raw = raw;
            return;
        }
    }
    if (pending.length >= MAX_ENTRIES) {
        dropped++;
        return;
    }
    pending.push({el: el, text: text, raw: raw, indicator: indicator, at: now, goneAt: 0});
}

function checkGone(now) {
    for (var i = 0; i < pending.length; i++) {
        var p = pending[i];
        if (!p.goneAt && !shown(p.el)) {
            p.goneAt = now;
            lastText.delete(p.el);
        }
    }
}

function addWithin(root, candidates) {
    if (root.matches(FEEDBACK_SELECTOR)) candidates.add(root);
    var found = root.querySelectorAll(FEEDBACK_SELECTOR);
    for (var i = 0; i < found.length; i++) candidates.add(found[i]);
}

// A change to an element can show or hide the message it is part of, and any message inside it.
function addAround(el, candidates) {
    var closest = el.closest(FEEDBACK_SELECTOR);
    if (closest) candidates.add(closest);
    addWithin(el, candidates);
}

function onMutations(records) {
    var now = Date.now();
    var candidates = new Set();
    for (var i = 0; i < records.length; i++) {
        var record = records[i];
        if (record.type === 'childList') {
            for (var j = 0; j < record.addedNodes.length; j++) {
                var n = record.addedNodes[j];
                if (n.nodeType === 1) addWithin(n, candidates);
            }
        } else if (record.type === 'attributes') {
            addAround(record.target, candidates);
            continue;
        }
        var target = record.target.nodeType === 1 ? record.target : record.target.parentElement;
        var closest = target && target.closest ? target.closest(FEEDBACK_SELECTOR) : null;
        if (closest) candidates.add(closest);
    }
    candidates.forEach(consider);
    checkGone(now);
}

function recheckHidden() {
    Array.from(hidden).forEach(consider);
}

function onTransitionEnd(event) {
    var candidates = new Set();
    if (event.target.nodeType === 1) addAround(event.target, candidates);
    candidates.forEach(consider);
    recheckHidden();
    checkGone(Date.now());
}

// Installed after the page loaded, the observer didn't see what is already there appear: it isn't news. One
// that is still transparent hasn't been shown to anyone yet, so its reveal is.
var existing = document.querySelectorAll(FEEDBACK_SELECTOR);
for (var i = 0; i < existing.length; i++) {
    if (shown(existing[i]) && !transparent(existing[i])) {
        lastText.set(existing[i], collapse(rawText(existing[i])));
    }
}

new MutationObserver(onMutations).observe(document, {
    childList: true, subtree: true, characterData: true,
    attributes: true, attributeFilter: ['class', 'style', 'hidden', 'open', 'aria-hidden']
});

document.addEventListener('transitionend', onTransitionEnd, true);
document.addEventListener('animationend', onTransitionEnd, true);

window.__seleniumMcpFeedback = {
    // The element of each message the last take() handed over, or null for one that had gone, so
    // FeedbackObserver can ask what those still shown cover.
    taken: [],
    // Hands over what appeared since the last call, with times relative to that call, and starts afresh.
    take: function () {
        var now = Date.now();
        recheckHidden();
        checkGone(now);
        var messages = [], elements = [];
        for (var i = 0; i < pending.length; i++) {
            var p = pending[i];
            // a live region can be marked busy only while it is filled in
            var indicator = p.goneAt ? p.indicator : indicatorCss(p.el, p.text);
            messages.push({
                loading: !!indicator,
                element: shortDescription(p.el),
                css: indicator || locatorCss(p.el),
                text: clip(p.text, TEXT_MAX),
                firstLine: firstLine(p.raw).slice(0, LINE_MAX),
                afterMillis: Math.max(0, p.at - mark),
                shownMillis: p.goneAt ? p.goneAt - p.at : -1
            });
            elements.push(p.goneAt ? null : p.el);
        }
        var result = {messages: messages, dropped: dropped};
        this.taken = elements;
        pending = [];
        dropped = 0;
        mark = now;
        return result;
    }
};
