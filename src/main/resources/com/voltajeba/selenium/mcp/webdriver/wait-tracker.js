// Tracks in-flight fetch/XHR requests and CSS/Web animations, so a caller can wait until the page
// has settled. The MCP server's auto-waits run this exact script, and the Waits helper that
// getWaitCodeSnippets hands out embeds it too, so a wait that passes in the server passes in the
// generated test. Idempotent: running it again on a page that has it only refreshes the ignore list.
// Set window.__seleniumMcpWaitIgnore to an array of URL substrings beforehand to leave requests
// (analytics, long polling, ...) out of the in-flight count.
(function () {
    var existing = window.__seleniumMcpWait;
    if (existing) {
        existing.ignore = window.__seleniumMcpWaitIgnore || existing.ignore;
        return;
    }
    var MAX_RECENT = 100;
    var t = {
        // Tells this page's tracker from the one a page load replaces it with.
        id: Date.now() + '-' + Math.random(),
        ignore: window.__seleniumMcpWaitIgnore || [],
        pending: 0,
        inFlight: {},
        nextId: 1,
        recent: [],
        requests: 0,
        animations: 0,
        lastNetwork: Date.now(),
        lastAnimation: Date.now()
    };

    function ignored(url) {
        url = String(url || '');
        for (var i = 0; i < t.ignore.length; i++) {
            if (t.ignore[i] && url.indexOf(t.ignore[i]) >= 0) return true;
        }
        return false;
    }

    // What a timeout reports about a request still in flight: its path, or host and path when it goes
    // to another origin, never the query string or fragment, which can carry tokens.
    function shortUrl(url) {
        url = String(url || '');
        try {
            var parsed = new URL(url, location.href);
            return parsed.origin === location.origin ? parsed.pathname : parsed.host + parsed.pathname;
        } catch (e) {
            return url.split('?')[0].split('#')[0];
        }
    }

    // Returns the request's id, or 0 when it is ignored.
    function started(url) {
        if (ignored(url)) return 0;
        var id = t.nextId++;
        t.inFlight[id] = shortUrl(url);
        t.pending++;
        t.requests++;
        t.lastNetwork = Date.now();
        // The first ones are kept, not the last: polling must not push out what followed a step.
        if (t.recent.length < MAX_RECENT) t.recent.push({ id: id, url: t.inFlight[id], at: t.lastNetwork });
        return id;
    }

    function finished(id) {
        if (!t.inFlight.hasOwnProperty(id)) return;
        delete t.inFlight[id];
        t.pending = Math.max(0, t.pending - 1);
        t.lastNetwork = Date.now();
    }

    if (window.fetch) {
        var originalFetch = window.fetch;
        window.fetch = function (input) {
            var id = started(input && input.url ? input.url : input);
            var done = function () { finished(id); };
            var result;
            try {
                result = originalFetch.apply(this, arguments);
            } catch (e) {
                done();
                throw e;
            }
            if (id) result.then(done, done);
            return result;
        };
    }

    if (window.XMLHttpRequest) {
        var originalOpen = XMLHttpRequest.prototype.open;
        var originalSend = XMLHttpRequest.prototype.send;
        XMLHttpRequest.prototype.open = function (method, url) {
            this.__seleniumMcpUrl = url;
            return originalOpen.apply(this, arguments);
        };
        XMLHttpRequest.prototype.send = function () {
            var id = started(this.__seleniumMcpUrl);
            var done = function () { finished(id); };
            if (id) this.addEventListener('loadend', done);
            try {
                return originalSend.apply(this, arguments);
            } catch (e) {
                if (id) this.removeEventListener('loadend', done);
                done();
                throw e;
            }
        };
    }

    // Which animations a test has to wait for. Left out:
    // - repeating ones (spinners, pulsing badges), which never finish; the network wait covers a
    //   loading spinner instead;
    // - ones over in under SHORT_MILLIS (delay included), shorter than a test's next WebDriver call;
    // - transitions that only restyle an element (focus rings, hover colours): nothing moves, appears
    //   or becomes clickable, so nothing in a test waits on them. Fades and slides (opacity,
    //   transform, sizes, positions) still count.
    var SHORT_MILLIS = 150;
    var RESTYLE_ONLY = /^(color|background-color|border-(top|right|bottom|left)-color|outline-(color|style|width|offset)|box-shadow|text-shadow|text-decoration-color|caret-color|fill|stroke)$/;

    function counts(animation) {
        if (animation.transitionProperty && RESTYLE_ONLY.test(animation.transitionProperty)) return false;
        var timing = animation.effect && animation.effect.getComputedTiming ? animation.effect.getComputedTiming() : null;
        if (!timing) return true;
        if (timing.iterations === Infinity) return false;
        var end = typeof timing.endTime === 'number' ? timing.endTime : timing.activeDuration;
        return !(typeof end === 'number' && end < SHORT_MILLIS);
    }

    // The same decision for an animation or transition event, through the Animation object behind it.
    function eventCounts(event) {
        var target = event.target;
        var property = event.propertyName;
        var name = event.animationName;
        if (target && target.getAnimations && !event.pseudoElement) {
            var animations = target.getAnimations();
            for (var i = 0; i < animations.length; i++) {
                var a = animations[i];
                if (property ? a.transitionProperty === property : (name && a.animationName === name)) {
                    return counts(a);
                }
            }
        }
        // Gone already (an end event) or on a pseudo-element: judge from the event itself.
        if (property && RESTYLE_ONLY.test(property)) return false;
        if (event.type === 'transitionend' || event.type === 'animationend') {
            return event.elapsedTime * 1000 >= SHORT_MILLIS;
        }
        if (event.type === 'animationstart' && target && window.getComputedStyle) {
            var style = window.getComputedStyle(target, event.pseudoElement || null);
            return String(style.animationIterationCount).indexOf('infinite') < 0;
        }
        return true;
    }

    function animationStarted(event) {
        if (!eventCounts(event)) return;
        t.animations++;
        t.lastAnimation = Date.now();
    }

    // An animation left out of the count must not restart the idle window when it ends either.
    function animationEnded(event) {
        if (!eventCounts(event)) return;
        t.lastAnimation = Date.now();
    }

    document.addEventListener('animationstart', animationStarted, true);
    document.addEventListener('transitionrun', animationStarted, true);
    ['animationend', 'animationcancel', 'transitionend', 'transitioncancel'].forEach(function (type) {
        document.addEventListener(type, animationEnded, true);
    });

    // document.getAnimations() includes CSS transitions, so the same filter applies here.
    function runningAnimations() {
        if (!document.getAnimations) return 0;
        return document.getAnimations().filter(function (a) {
            return a.playState === 'running' && counts(a);
        }).length;
    }

    // Starts a new step: counts restart, and the page must stay quiet for the full idle time from now.
    t.mark = function () {
        t.requests = 0;
        t.animations = 0;
        t.recent = [];
        t.lastNetwork = Date.now();
        t.lastAnimation = Date.now();
    };

    // The requests started after the one with this id, oldest first, with when each started.
    t.startedSince = function (id) {
        return t.recent.filter(function (r) { return r.id > id; });
    };

    // Called as a wait begins, so the page must stay quiet for the full idle time from then on: a
    // request an action sets off a moment later still counts.
    t.restartIdle = function (what) {
        var now = Date.now();
        if (what !== 'animations') t.lastNetwork = Math.max(t.lastNetwork, now);
        if (what !== 'network') t.lastAnimation = Math.max(t.lastAnimation, now);
    };

    t.networkIdle = function (idleMillis) {
        return t.pending === 0 && Date.now() - t.lastNetwork >= idleMillis;
    };

    t.animationsIdle = function (idleMillis) {
        var running = runningAnimations();
        if (running > 0) {
            // Web Animations API animations (element.animate) fire no events; count the ones seen here.
            t.animations = Math.max(t.animations, running);
            t.lastAnimation = Date.now();
            return false;
        }
        return Date.now() - t.lastAnimation >= idleMillis;
    };

    // Up to 5 of the requests still in flight, oldest first (integer keys iterate in ascending order).
    t.pendingUrls = function () {
        var urls = [];
        for (var id in t.inFlight) {
            if (t.inFlight.hasOwnProperty(id) && urls.length < 5) urls.push(t.inFlight[id]);
        }
        return urls;
    };

    t.status = function (networkIdleMillis, animationIdleMillis) {
        return {
            networkIdle: t.networkIdle(networkIdleMillis),
            animationsIdle: t.animationsIdle(animationIdleMillis),
            pending: t.pending,
            pendingUrls: t.pendingUrls(),
            requests: t.requests,
            animations: t.animations,
            tracker: t.id,
            lastId: t.nextId - 1,
            now: Date.now()
        };
    };

    window.__seleniumMcpWait = t;
})();
