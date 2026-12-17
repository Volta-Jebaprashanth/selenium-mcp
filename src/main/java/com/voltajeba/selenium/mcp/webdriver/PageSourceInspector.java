package com.voltajeba.selenium.mcp.webdriver;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.List;

/**
 * Extracts focused, token-efficient views of the current page (scripts, styles, and
 * element trees) by running JavaScript against the live DOM, rather than parsing the raw
 * HTML string returned by {@link Navigator#getPageSource()}. Each method returns a JSON
 * string built in-browser via {@code JSON.stringify}.
 */
public class PageSourceInspector {

    private static final String SCRIPTS_JS = """
            var scripts = document.getElementsByTagName('script');
            var maxLen = 10000;
            var result = [];
            for (var i = 0; i < scripts.length; i++) {
                var s = scripts[i];
                var entry = {};
                if (s.src) {
                    entry.type = 'external';
                    entry.src = s.src;
                } else {
                    var content = s.textContent || '';
                    entry.type = 'inline';
                    if (content.length > maxLen) {
                        entry.content = content.slice(0, maxLen);
                        entry.truncated = true;
                    } else {
                        entry.content = content;
                    }
                }
                if (s.type) entry.scriptType = s.type;
                if (s.id) entry.id = s.id;
                if (s.async) entry.async = true;
                if (s.defer) entry.defer = true;
                result.push(entry);
            }
            return JSON.stringify(result);
            """;

    private static final String STYLES_JS = """
            var maxLen = 10000;
            var result = [];
            var links = document.querySelectorAll('link[rel="stylesheet"]');
            for (var i = 0; i < links.length; i++) {
                var l = links[i];
                var entry = {type: 'external', href: l.href};
                if (l.media) entry.media = l.media;
                result.push(entry);
            }
            var styleTags = document.getElementsByTagName('style');
            for (var i = 0; i < styleTags.length; i++) {
                var st = styleTags[i];
                var content = st.textContent || '';
                var entry = {type: 'inline'};
                if (st.id) entry.id = st.id;
                if (st.media) entry.media = st.media;
                if (content.length > maxLen) {
                    entry.content = content.slice(0, maxLen);
                    entry.truncated = true;
                } else {
                    entry.content = content;
                }
                result.push(entry);
            }
            return JSON.stringify(result);
            """;

    private static final String ADD_STATE_FN = ClickabilityChecker.STATE_FN + ModalScope.MODAL_FN + """
            var openModal = findOpenModal();

            // state: interactState(el, false), when the caller has it already.
            function addState(node, el, state) {
                if (!state) state = interactState(el, false);
                for (var k in state) node[k] = state[k];
                var position = modalPosition(el, openModal);
                if (position === 'in') node.inModal = true;
                else if (position === 'behind') node.behindModal = true;
            }
            """;

    private static final String ELEMENTS_JS = ADD_STATE_FN + LocatorSuggester.SUGGEST_FN + """
            // No matches given: the whole page, as one entry for <body> with its descendants.
            var wholePage = arguments[0] === null;
            var matches = wholePage ? [document.body] : arguments[0];
            var includeAncestors = arguments[1];
            var includeDescendants = arguments[2];
            var includeSiblings = arguments[3];
            var maxDepth = arguments[4] || 20;
            var totalMatches = arguments[5];
            var truncated = arguments[6];
            // A number: keep only visible matches, then up to this many of them. null: no filter.
            var visibleLimit = arguments[7];

            var SKIP_TAGS = {SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, TEMPLATE: 1};
            var NOTABLE_ATTRS = ['id', 'class', 'name', 'type', 'href', 'src', 'value', 'placeholder',
                'role', 'alt', 'title', 'for', 'target', 'data-testid', 'aria-label', 'aria-hidden',
                'disabled', 'checked', 'selected', 'readonly'];
            // Values a locator is built from verbatim: never shortened.
            var FULL_ATTRS = {id: 1, name: 1, type: 1, role: 1, 'for': 1, 'data-testid': 1};
            var MAX_ATTR = 200;

            function truncate(s, n) {
                if (!s) return '';
                s = s.replace(/\\s+/g, ' ').trim();
                return s.length > n ? s.slice(0, n) + '...' : s;
            }

            // An inline icon's base64 src is kilobytes of noise: keep the data: header and the size.
            function attrValue(attr, v) {
                if (FULL_ATTRS[attr]) return v;
                if (/^data:/i.test(v)) {
                    var comma = v.indexOf(',');
                    var head = comma >= 0 && comma < MAX_ATTR ? v.slice(0, comma + 1) : 'data:';
                    return head + '...(' + v.length + ' chars)';
                }
                return v.length > MAX_ATTR ? v.slice(0, MAX_ATTR) + '...(+' + (v.length - MAX_ATTR) + ' chars)' : v;
            }

            function directText(el) {
                var text = '';
                for (var i = 0; i < el.childNodes.length; i++) {
                    var child = el.childNodes[i];
                    if (child.nodeType === 3) text += child.textContent;
                }
                return truncate(text, 120);
            }

            function describe(el) {
                var node = {tag: el.tagName.toLowerCase()};
                for (var i = 0; i < NOTABLE_ATTRS.length; i++) {
                    var attr = NOTABLE_ATTRS[i];
                    var v = el.getAttribute(attr);
                    if (v !== null && v !== '') node[attr] = attrValue(attr, v);
                }
                var text = directText(el);
                if (text) node.text = text;
                var parent = el.parentElement;
                if (parent) {
                    var sameTag = [];
                    for (var j = 0; j < parent.children.length; j++) {
                        if (parent.children[j].tagName === el.tagName) sameTag.push(parent.children[j]);
                    }
                    var idx = sameTag.indexOf(el);
                    if (idx >= 0) {
                        node.siblingIndex = idx + 1;
                        node.siblingCount = sameTag.length;
                    }
                }
                return node;
            }

            // An icon a test clicks that isInteractive can't see, as a React handler leaves no onclick: a named
            // <img>/<svg>, or an <i>/<span> with a title or aria-label, showing a pointer cursor and not inside
            // a control of its own. cursor is inherited (every span in a link has it), so the attribute check
            // comes first and keeps getComputedStyle rare. Reporting only: isInteractive ships in the Waits
            // helper and stays as it is.
            function isPointerIcon(el) {
                var tag = el.tagName.toUpperCase();
                var named = null;
                if (tag === 'IMG' || tag === 'SVG') {
                    named = el.id || el.getAttribute('title') || el.getAttribute('alt') || el.getAttribute('aria-label');
                } else if (tag === 'I' || tag === 'SPAN') {
                    named = el.getAttribute('title') || el.getAttribute('aria-label');
                }
                if (!named || window.getComputedStyle(el).cursor !== 'pointer') return false;
                for (var p = el.parentElement; p; p = p.parentElement) {
                    if (isInteractive(p)) return false;
                }
                return true;
            }

            function serializeDescendants(el, depth) {
                if (!el || !el.tagName || SKIP_TAGS[el.tagName]) return null;
                var node = describe(el);
                delete node.siblingIndex;
                delete node.siblingCount;
                if (isInteractive(el)) {
                    addState(node, el);
                } else if (isPointerIcon(el)) {
                    node.pointerIcon = true;
                    addState(node, el);
                }
                var childEls = el.children;
                if (depth >= maxDepth) {
                    if (childEls.length) node.childrenTruncated = childEls.length;
                    return node;
                }
                var children = [];
                for (var i = 0; i < childEls.length; i++) {
                    var s = serializeDescendants(childEls[i], depth + 1);
                    if (s) children.push(s);
                }
                if (children.length) node.children = children;
                return node;
            }

            function buildAncestors(el) {
                var chain = [];
                var current = el.parentElement;
                while (current && current.tagName && !SKIP_TAGS[current.tagName]) {
                    chain.push(describe(current));
                    current = current.parentElement;
                }
                return chain;
            }

            function buildSiblings(el) {
                var parent = el.parentElement;
                if (!parent) return [];
                var result = [];
                for (var i = 0; i < parent.children.length; i++) {
                    var sib = parent.children[i];
                    if (!sib.tagName || SKIP_TAGS[sib.tagName]) continue;
                    var d = describe(sib);
                    d.self = (sib === el);
                    result.push(d);
                }
                return result;
            }

            var filtering = visibleLimit !== null && visibleLimit !== undefined;
            var visibleMatches = 0;
            var results = [];
            for (var i = 0; i < matches.length; i++) {
                var el = matches[i];
                var state = null;
                if (filtering) {
                    state = interactState(el, false);
                    if (!state.visible) continue;
                    visibleMatches++;
                    if (results.length >= visibleLimit) continue;
                }
                var entry = describe(el);
                if (wholePage) {
                    delete entry.siblingIndex;
                    delete entry.siblingCount;
                } else {
                    addState(entry, el, state);
                    // A locator for the test: unique unless byMatches says how many it finds, and byIndex
                    // which of them this is.
                    var suggestion = suggestLocator(el, openModal);
                    if (suggestion) {
                        entry.by = suggestion.by;
                        if (suggestion.matches > 1) entry.byMatches = suggestion.matches;
                        if (suggestion.index > 0) entry.byIndex = suggestion.index;
                    }
                }
                if (includeAncestors) entry.ancestors = buildAncestors(el);
                if (includeSiblings) entry.siblings = buildSiblings(el);
                if (includeDescendants) {
                    var children = [];
                    for (var c = 0; c < el.children.length; c++) {
                        var s = serializeDescendants(el.children[c], 1);
                        if (s) children.push(s);
                    }
                    if (children.length) entry.descendants = children;
                }
                results.push(entry);
            }

            var response = {totalMatches: totalMatches};
            if (filtering) {
                response.visibleMatches = visibleMatches;
                truncated = visibleMatches > visibleLimit;
            }
            response.returnedMatches = results.length;
            response.truncated = truncated;
            if (openModal) response.openModal = shortDescription(openModal);
            response.matches = results;
            return JSON.stringify(response);
            """;

    private final WebDriver driver;
    private final Locators locators;

    public PageSourceInspector(WebDriver driver, Locators locators) {
        this.driver = driver;
        this.locators = locators;
    }

    public String getScripts() {
        return (String) js().executeScript(SCRIPTS_JS);
    }

    public String getStyles() {
        return (String) js().executeScript(STYLES_JS);
    }

    /** The whole page: one entry for {@code <body>} with its descendants, down to {@code maxDepth}. */
    public String getElements(int maxDepth) {
        return (String) js().executeScript(ELEMENTS_JS, null, false, true, false, maxDepth, 1, false, null);
    }

    /**
     * Every element matching {@code locator}, up to {@code limit}, with the context asked for. A null
     * locator means the whole page, as {@link #getElements(int)}.
     */
    public String getElements(By locator, boolean includeAncestors, boolean includeDescendants,
                              boolean includeSiblings, int maxDepth, int limit) {
        return getElements(locator, includeAncestors, includeDescendants, includeSiblings, maxDepth, limit, false);
    }

    /**
     * As {@link #getElements(By, boolean, boolean, boolean, int, int)}; with {@code visibleOnly}, only matches
     * whose {@code visible} flag ({@link ClickabilityChecker}'s definition) is true, with {@code limit} applied
     * after that filter. The filter runs in the page, in the same script call: one {@code isDisplayed()}
     * round trip per match, as {@link FilteredBy} makes, is hundreds of calls for a broad locator.
     */
    public String getElements(By locator, boolean includeAncestors, boolean includeDescendants,
                              boolean includeSiblings, int maxDepth, int limit, boolean visibleOnly) {
        if (locator == null) {
            return getElements(maxDepth);
        }
        List<WebElement> matches = driver.findElements(locator);
        int total = matches.size();
        if (visibleOnly) {
            return (String) js().executeScript(ELEMENTS_JS,
                    matches, includeAncestors, includeDescendants, includeSiblings, maxDepth, total, false, limit);
        }
        boolean truncated = total > limit;
        List<WebElement> limited = truncated ? matches.subList(0, limit) : matches;
        return (String) js().executeScript(ELEMENTS_JS,
                limited, includeAncestors, includeDescendants, includeSiblings, maxDepth, total, truncated, null);
    }

    /** As {@link #getElements(By, boolean, boolean, boolean, int, int)}; a null locator type means the whole page. */
    public String getElements(String locatorType, String locatorValue, boolean includeAncestors,
                              boolean includeDescendants, boolean includeSiblings, int maxDepth, int limit) {
        return getElements(locatorType, locatorValue, includeAncestors, includeDescendants, includeSiblings,
                maxDepth, limit, false);
    }

    /** As {@link #getElements(By, boolean, boolean, boolean, int, int, boolean)}; a null locator type means the whole page. */
    public String getElements(String locatorType, String locatorValue, boolean includeAncestors,
                              boolean includeDescendants, boolean includeSiblings, int maxDepth, int limit,
                              boolean visibleOnly) {
        return getElements(locatorType == null ? null : locators.toBy(locatorType, locatorValue),
                includeAncestors, includeDescendants, includeSiblings, maxDepth, limit, visibleOnly);
    }

    private JavascriptExecutor js() {
        return (JavascriptExecutor) driver;
    }
}
