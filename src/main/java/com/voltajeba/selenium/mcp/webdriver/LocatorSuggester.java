package com.voltajeba.selenium.mcp.webdriver;

import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Proposes a {@code By} a test can use for an element: the first candidate, in order, that matches only that
 * element. Candidates are its {@code id}, the id with its tag ({@code input#jobCode}, for an id that elements
 * of other kinds repeat), {@code name}, {@code data-testid}, a short CSS selector (tag plus {@code aria-label},
 * {@code title}, {@code alt}, {@code placeholder}, or up to two stable classes), then a short XPath on its text. If none is unique, each is scoped to the nearest ancestor with a unique id and to
 * the open dialog ({@code .modal.show #jobCode}). If still none is unique, the one with the fewest matches is
 * given, with how many it matches and the element's position among them.
 * <p>
 * The text of a container (a row, a menu) is its children's run together and changes when any of them does, so
 * it is never a candidate. A table row is found by one button, link or cell in it instead
 * ({@code //tr[.//button[normalize-space()='C104312']]}); another container may get no suggestion at all.
 * <p>
 * Matches are counted in the page, by the same rules the {@code By} uses ({@code querySelectorAll},
 * {@code document.evaluate}), and every element's candidates are checked in one script call. Ids and classes
 * that look generated ({@code css-1x2y3z}, {@code :r1:}, {@code field_1700123456}) are skipped, since they
 * change between builds. It only reads the page.
 * <p>
 * {@link #SUGGEST_FN} is a reporting script, like {@link ModalScope#MODAL_FN}, and needs it: it is not part of
 * the generated {@code Waits} helper. {@link PageSourceInspector} embeds it to give each match a {@code by}.
 */
public class LocatorSuggester {

    /**
     * Defines {@code suggestLocator(el, modal)}, which returns {@code {by, type, value, matches, index}} or null:
     * {@code by} is the Java source ({@code By.id("save")}), {@code type}/{@code value} the same locator as this
     * server's strategy names ({@code id}, {@code name}, {@code css}, {@code xpath}), {@code matches} how many
     * elements it finds and {@code index} the element's zero-based position among them. {@code modal} is
     * {@code findOpenModal()}'s result. Needs {@link ModalScope#MODAL_FN}.
     */
    static final String SUGGEST_FN = """
            var SUGGEST_MAX = 60;
            var SUGGEST_ATTRS = ['aria-label', 'title', 'alt', 'placeholder'];
            // Classes that come and go with the element's state, so a locator built on them stops matching.
            var SUGGEST_STATE_CLASSES = {active: 1, show: 1, showing: 1, open: 1, focus: 1, focused: 1, hover: 1,
                selected: 1, disabled: 1, checked: 1, collapse: 1, collapsed: 1, collapsing: 1, fade: 1, 'in': 1,
                hidden: 1, visible: 1, valid: 1, invalid: 1};
            var SUGGEST_JAVA = {id: 'By.id', name: 'By.name', css: 'By.cssSelector', xpath: 'By.xpath'};
            var SUGGEST_BS = String.fromCharCode(92);
            // Elements whose text is one label, even when it is split over several children.
            var SUGGEST_LABELLED = 'button, a, option, summary, label, legend, h1, h2, h3, h4, h5, h6, [role=button], '
                + '[role=link], [role=option], [role=tab], [role=menuitem], [role=menuitemcheckbox], '
                + '[role=menuitemradio], [role=heading]';
            var SUGGEST_ROW_TEXTS = 6;

            function suggestUsable(v) {
                return !!v && v.length <= SUGGEST_MAX && !/[\\n\\r\\t]/.test(v);
            }

            // An id or class a framework generated changes between builds.
            function suggestStable(s) {
                if (!suggestUsable(s) || /[\\s:]/.test(s) || /^[0-9]/.test(s) || /[0-9]{4,}/.test(s)) return false;
                if (/^(css|sc|jsx|svelte|emotion)-/i.test(s)) return false;
                var tail = /[-_]([a-zA-Z0-9]{5,})$/.exec(s);
                return !(tail && /[0-9]/.test(tail[1]) && /[a-zA-Z]/.test(tail[1]));
            }

            function suggestCssQuote(v) {
                if (v.indexOf("'") < 0 && v.indexOf(SUGGEST_BS) < 0) return "'" + v + "'";
                return '"' + v.split(SUGGEST_BS).join(SUGGEST_BS + SUGGEST_BS).split('"').join(SUGGEST_BS + '"') + '"';
            }

            function suggestXpathQuote(v) {
                if (v.indexOf("'") < 0) return "'" + v + "'";
                if (v.indexOf('"') < 0) return '"' + v + '"';
                return "concat('" + v.split("'").join("', \\"'\\", '") + "')";
            }

            function suggestJava(c) {
                return SUGGEST_JAVA[c.type] + '("'
                    + c.value.split(SUGGEST_BS).join(SUGGEST_BS + SUGGEST_BS).split('"').join(SUGGEST_BS + '"') + '")';
            }

            function suggestQuery(c) {
                try {
                    if (c.type === 'xpath') {
                        var r = document.evaluate(c.value, document, null, XPathResult.ORDERED_NODE_SNAPSHOT_TYPE, null);
                        var nodes = [];
                        for (var i = 0; i < r.snapshotLength; i++) nodes.push(r.snapshotItem(i));
                        return nodes;
                    }
                    return Array.prototype.slice.call(document.querySelectorAll(c.css || c.value));
                } catch (e) {
                    return null;
                }
            }

            // Whether el's text is one label, not the text of several children run together.
            function suggestOneLabel(el) {
                if (el.tagName === 'SELECT') return false;
                var walker = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
                var pieces = 0;
                while (pieces < 2 && walker.nextNode()) {
                    if (walker.currentNode.nodeValue.trim()) pieces++;
                }
                return pieces < 2 || (el.matches(SUGGEST_LABELLED)
                    && !el.querySelector(SUGGEST_LABELLED + ', select, textarea, ul, ol, table'));
            }

            // The XPath condition that finds el by its text, or null if its text makes no good locator.
            function suggestTextTest(el) {
                // XPath's normalize-space() doesn't treat &nbsp; as a space, so text holding one is left out.
                var raw = el.textContent || '';
                var text = raw.replace(/[ \\t\\r\\n]+/g, ' ').trim();
                if (!text || text.length > SUGGEST_MAX || raw.indexOf('\\u00a0') >= 0 || !suggestOneLabel(el)) return null;
                return '[normalize-space()=' + suggestXpathQuote(text) + ']';
            }

            // A table row by the text of one thing in it: its buttons and links first, then its cells.
            function suggestRowCandidates(row) {
                var out = [];
                function add(els, axis) {
                    for (var i = 0; i < els.length && out.length < SUGGEST_ROW_TEXTS; i++) {
                        if (els[i].closest('tr') !== row) continue;
                        var test = suggestTextTest(els[i]);
                        if (test) out.push({type: 'xpath', value: '//tr[' + axis + els[i].tagName.toLowerCase() + test + ']'});
                    }
                }
                add(row.querySelectorAll('button, a'), './/');
                add(row.cells, '');
                return out;
            }

            function suggestCandidates(el) {
                var tag = el.tagName.toLowerCase();
                var out = [];
                var id = el.getAttribute('id');
                if (suggestStable(id)) {
                    out.push({type: 'id', value: id, css: '[id=' + suggestCssQuote(id) + ']'});
                    out.push({type: 'css', value: tag + '#' + CSS.escape(id)});
                }
                var name = el.getAttribute('name');
                if (suggestUsable(name)) out.push({type: 'name', value: name, css: '[name=' + suggestCssQuote(name) + ']'});
                var testId = el.getAttribute('data-testid');
                if (suggestUsable(testId)) out.push({type: 'css', value: '[data-testid=' + suggestCssQuote(testId) + ']'});
                for (var i = 0; i < SUGGEST_ATTRS.length; i++) {
                    var v = el.getAttribute(SUGGEST_ATTRS[i]);
                    if (suggestUsable(v)) out.push({type: 'css', value: tag + '[' + SUGGEST_ATTRS[i] + '=' + suggestCssQuote(v) + ']'});
                }
                if (tag === 'input' && /^(submit|button|reset)$/i.test(el.type) && suggestUsable(el.getAttribute('value'))) {
                    out.push({type: 'css', value: "input[value=" + suggestCssQuote(el.getAttribute('value')) + "]"});
                }
                var classes = [];
                for (var i = 0; i < el.classList.length && classes.length < 2; i++) {
                    var cls = el.classList[i];
                    if (suggestStable(cls) && !SUGGEST_STATE_CLASSES[cls]) classes.push('.' + CSS.escape(cls));
                }
                if (classes.length) out.push({type: 'css', value: tag + classes.join('')});
                var test = suggestTextTest(el);
                if (test) out.push({type: 'xpath', value: '//' + tag + test});
                else if (tag === 'tr') out = out.concat(suggestRowCandidates(el));
                return out;
            }

            // The nearest ancestor with a unique id, then the open dialog the element is in.
            function suggestScopes(el, modal) {
                var scopes = [];
                for (var a = el.parentElement; a && a !== document.documentElement; a = a.parentElement) {
                    var aid = a.getAttribute('id');
                    if (suggestStable(aid) && document.querySelectorAll('[id=' + suggestCssQuote(aid) + ']').length === 1) {
                        scopes.push({css: '#' + CSS.escape(aid), xpath: '//*[@id=' + suggestXpathQuote(aid) + ']', el: a});
                        break;
                    }
                }
                if (modal && modalPosition(el, modal) === 'in' && !(scopes.length && scopes[0].el === modal)) {
                    scopes.push({css: modalScope(modal),
                        xpath: modal.id ? '//*[@id=' + suggestXpathQuote(modal.id) + ']' : null});
                }
                return scopes;
            }

            function suggestScoped(scope, c) {
                if (c.type === 'xpath') return scope.xpath ? {type: 'xpath', value: scope.xpath + c.value} : null;
                var inner = c.value;
                if (c.type === 'id') inner = CSS.escape(c.value) === c.value ? '#' + c.value : c.css;
                else if (c.type === 'name') inner = c.css;
                return {type: 'css', value: scope.css + ' ' + inner};
            }

            function suggestLocator(el, modal) {
                var best = null;
                function unique(c) {
                    if (!c) return false;
                    var found = suggestQuery(c);
                    var pos = found ? found.indexOf(el) : -1;
                    if (pos < 0) return false;
                    c.matches = found.length;
                    c.index = pos;
                    if (!best || c.matches < best.matches) best = c;
                    return c.matches === 1;
                }
                var base = suggestCandidates(el);
                for (var i = 0; i < base.length; i++) {
                    if (unique(base[i])) return suggestResult(base[i]);
                }
                var scopes = suggestScopes(el, modal);
                for (var s = 0; s < scopes.length; s++) {
                    for (var i = 0; i < base.length; i++) {
                        var scoped = suggestScoped(scopes[s], base[i]);
                        if (unique(scoped)) return suggestResult(scoped);
                    }
                }
                return best ? suggestResult(best) : null;
            }

            function suggestResult(c) {
                return {by: suggestJava(c), type: c.type, value: c.value, matches: c.matches, index: c.index};
            }
            """;

    private static final String SCRIPT = ModalScope.MODAL_FN + SUGGEST_FN + """
            var els = arguments[0], modal = findOpenModal(), out = [];
            for (var i = 0; i < els.length; i++) out.push(suggestLocator(els[i], modal));
            return out;
            """;

    /**
     * A locator for one element.
     *
     * @param by      the Java source, e.g. {@code By.cssSelector("img[title='Add New']")}
     * @param type    the same locator as this server's strategy name: {@code id}, {@code name}, {@code css} or
     *                {@code xpath}
     * @param value   its value for that strategy
     * @param matches how many elements it finds on the page; 1 unless no candidate was unique
     * @param index   the element's zero-based position among those matches
     */
    public record Suggestion(String by, String type, String value, int matches, int index) {

        public boolean unique() {
            return matches == 1;
        }
    }

    private final WebDriver driver;

    public LocatorSuggester(WebDriver driver) {
        this.driver = driver;
    }

    /**
     * @return one suggestion per element, in order; {@code null} for an element no candidate finds (e.g. one in
     * a shadow root, or with no id, name, attributes, stable classes or short text of its own)
     */
    public List<Suggestion> suggest(List<WebElement> elements) {
        if (elements.isEmpty()) {
            return List.of();
        }
        List<?> raw = (List<?>) ((JavascriptExecutor) driver).executeScript(SCRIPT, elements);
        List<Suggestion> out = new ArrayList<>();
        for (Object item : raw) {
            out.add(item instanceof Map<?, ?> m ? new Suggestion(
                    (String) m.get("by"), (String) m.get("type"), (String) m.get("value"),
                    ((Number) m.get("matches")).intValue(), ((Number) m.get("index")).intValue()) : null);
        }
        return out;
    }

    /**
     * @return a suggestion for {@code element}, or {@code null} if no candidate finds it
     */
    public Suggestion suggest(WebElement element) {
        return suggest(List.of(element)).getFirst();
    }
}
