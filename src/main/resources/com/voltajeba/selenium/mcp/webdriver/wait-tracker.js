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
    var t = {
        ignore: window.__seleniumMcpWaitIgnore || [],
        pending: 0,
        inFlight: {},
        nextId: 1,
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

    // Repeating animations (spinners, pulsing badges) never finish, so they are left out; a loading
    // spinner is covered by the network wait instead.
    function repeatsForever(event) {
        if (event.type !== 'animationstart' || !event.target || !window.getComputedStyle) return false;
        return String(window.getComputedStyle(event.target).animationIterationCount).indexOf('infinite') >= 0;
    }

    function animationStarted(event) {
        if (repeatsForever(event)) return;
        t.animations++;
        t.lastAnimation = Date.now();
    }

    function animationEnded() {
        t.lastAnimation = Date.now();
    }

    document.addEventListener('animationstart', animationStarted, true);
    document.addEventListener('transitionrun', animationStarted, true);
    ['animationend', 'animationcancel', 'transitionend', 'transitioncancel'].forEach(function (type) {
        document.addEventListener(type, animationEnded, true);
    });

    function runningAnimations() {
        if (!document.getAnimations) return 0;
        return document.getAnimations().filter(function (a) {
            if (a.playState !== 'running') return false;
            var timing = a.effect && a.effect.getComputedTiming ? a.effect.getComputedTiming() : null;
            return !timing || timing.iterations !== Infinity;
        }).length;
    }

    // Starts a new step: counts restart, and the page must stay quiet for the full idle time from now.
    t.mark = function () {
        t.requests = 0;
        t.animations = 0;
        t.lastNetwork = Date.now();
        t.lastAnimation = Date.now();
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
            animations: t.animations
        };
    };

    window.__seleniumMcpWait = t;
})();
