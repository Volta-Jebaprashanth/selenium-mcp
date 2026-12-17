// Records the feedback messages a page shows - toasts, alerts, status and live regions - so a step's result
// can say what appeared while it ran, or after it returned. A reporting script, not a wait: it never delays
// anything and is not part of the generated Waits helper. FeedbackObserver runs it inside a function, after
// var FEEDBACK_SELECTOR and ClickabilityChecker.STATE_FN (for shortDescription), so nothing leaks into the page.
if (window.__seleniumMcpFeedback) return;

var MAX_ENTRIES = 20, TEXT_MAX = 120, LINE_MAX = 80;
var STABLE_CLASSES = ['Toastify__toast', 'snackbar', 'toast'];
var LATER_CLASSES = ['alert', 'notification'];
var pending = [];
var lastText = new WeakMap();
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

// The selector part that made it a feedback message, so the test can find the next one like it.
function locatorCss(el) {
    if (el.id && !/\d{4,}|^[\d:]|:/.test(el.id)) return '#' + CSS.escape(el.id);
    for (var i = 0; i < STABLE_CLASSES.length; i++) {
        if (el.classList.contains(STABLE_CLASSES[i])) return '.' + STABLE_CLASSES[i];
    }
    var role = el.getAttribute('role');
    if (role === 'alert' || role === 'status') return "[role='" + role + "']";
    for (var i = 0; i < LATER_CLASSES.length; i++) {
        if (el.classList.contains(LATER_CLASSES[i])) return '.' + LATER_CLASSES[i];
    }
    var live = el.getAttribute('aria-live');
    if (live) return "[aria-live='" + live + "']";
    return el.tagName.toLowerCase();
}

function consider(el) {
    if (!shown(el)) {
        lastText.delete(el);
        return;
    }
    // the innermost message wins: a live region holding a toast reports the toast
    var inner = el.querySelectorAll(FEEDBACK_SELECTOR);
    for (var i = 0; i < inner.length; i++) {
        if (shown(inner[i])) return;
    }
    var raw = (el.innerText || el.textContent || '').trim();
    var text = raw.replace(/\s+/g, ' ');
    if (!text || lastText.get(el) === text) return;
    lastText.set(el, text);
    for (var i = 0; i < pending.length; i++) {
        if (pending[i].el === el && !pending[i].goneAt) {
            pending[i].text = text;
            pending[i].raw = raw;
            return;
        }
    }
    if (pending.length >= MAX_ENTRIES) {
        dropped++;
        return;
    }
    pending.push({el: el, text: text, raw: raw, at: Date.now(), goneAt: 0});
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

function onMutations(records) {
    var now = Date.now();
    var candidates = new Set();
    for (var i = 0; i < records.length; i++) {
        var record = records[i];
        if (record.type === 'childList') {
            for (var j = 0; j < record.addedNodes.length; j++) {
                var n = record.addedNodes[j];
                if (n.nodeType !== 1) continue;
                if (n.matches(FEEDBACK_SELECTOR)) candidates.add(n);
                var found = n.querySelectorAll(FEEDBACK_SELECTOR);
                for (var k = 0; k < found.length; k++) candidates.add(found[k]);
            }
        }
        var target = record.target.nodeType === 1 ? record.target : record.target.parentElement;
        var closest = target && target.closest ? target.closest(FEEDBACK_SELECTOR) : null;
        if (closest) candidates.add(closest);
    }
    candidates.forEach(consider);
    checkGone(now);
}

new MutationObserver(onMutations).observe(document, {
    childList: true, subtree: true, characterData: true,
    attributes: true, attributeFilter: ['class', 'style', 'hidden', 'open', 'aria-hidden']
});

window.__seleniumMcpFeedback = {
    // Hands over what appeared since the last call, with times relative to that call, and starts afresh.
    take: function () {
        var now = Date.now();
        checkGone(now);
        var messages = [];
        for (var i = 0; i < pending.length; i++) {
            var p = pending[i];
            messages.push({
                element: shortDescription(p.el),
                css: locatorCss(p.el),
                text: clip(p.text, TEXT_MAX),
                firstLine: firstLine(p.raw).slice(0, LINE_MAX),
                afterMillis: Math.max(0, p.at - mark),
                shownMillis: p.goneAt ? p.goneAt - p.at : -1
            });
        }
        var result = {messages: messages, dropped: dropped};
        pending = [];
        dropped = 0;
        mark = now;
        return result;
    }
};
