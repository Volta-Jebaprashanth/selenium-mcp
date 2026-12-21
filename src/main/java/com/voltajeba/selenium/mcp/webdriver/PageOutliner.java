package com.voltajeba.selenium.mcp.webdriver;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A short, indented view of what a test can act on: the visible interactive elements of the page (or of
 * one container), grouped under the landmarks, forms, tables and dialogs they sit in and the headings
 * above them, each with the {@code By} {@link LocatorSuggester} proposes. It answers "what is on this
 * page and how do I reach it" in one call, where {@link PageSourceInspector} answers "tell me everything
 * about these matches".
 * <p>
 * Icons a test clicks often have no role and no text ({@code <img title="Add New" role="presentation">}),
 * so an accessibility snapshot leaves them out; here an {@code <img>}/{@code <svg>} with an id, title, alt
 * or aria-label, and a pointer-cursor {@code <i>}/{@code <span>} with a title, count as interactive.
 * <p>
 * While a modal or dialog is open, the outline of the page is the dialog's contents only, with a count of
 * what is behind it: that is what the next step acts on, and listing the page behind it again costs the
 * most and helps the least. Elements are listed by {@link ClickabilityChecker}'s {@code visible} flag, and
 * nothing is scrolled. It is a reporting script, like {@link ModalScope#MODAL_FN}: not part of the
 * generated {@code Waits} helper. Shadow DOM is not entered.
 */
public class PageOutliner {

    /**
     * Defines {@code itemKind(el, tag)}: what kind of control {@code el} is ({@code "button"}, {@code "link"},
     * {@code "img"}...), or null if a test wouldn't act on it. {@code tag} is its upper-case tag name. Needs
     * {@link ClickabilityChecker#STATE_FN}; shared with {@link FeedbackObserver}, so the controls it says a
     * message covers are the ones an outline lists.
     */
    static final String KIND_FN = """
            var OUTLINE_ROLES = {button: 1, link: 1, menuitem: 1, menuitemcheckbox: 1, menuitemradio: 1, tab: 1,
                option: 1, checkbox: 1, radio: 1, 'switch': 1, combobox: 1, textbox: 1, searchbox: 1, slider: 1,
                spinbutton: 1, treeitem: 1};

            function itemKind(el, tag) {
                var role = el.getAttribute('role');
                if (tag === 'INPUT') {
                    var t = (el.getAttribute('type') || 'text').toLowerCase();
                    if (t === 'hidden') return null;
                    if (/^(button|submit|reset|image)$/.test(t)) return 'button';
                    if (t === 'checkbox' || t === 'radio') return t;
                    return t === 'text' ? 'input' : 'input[type=' + t + ']';
                }
                if (tag === 'BUTTON') return 'button';
                if (tag === 'SELECT') return 'select';
                if (tag === 'TEXTAREA') return 'textarea';
                if (tag === 'IFRAME' || tag === 'FRAME') return 'iframe';
                if (role && OUTLINE_ROLES[role]) return role;
                if (tag === 'A' && el.hasAttribute('href')) return 'link';
                if (tag === 'SUMMARY') return 'summary';
                if (el.isContentEditable && !(el.parentElement && el.parentElement.isContentEditable)) return 'editable';
                if (tag === 'IMG' || tag === 'SVG') {
                    var named = el.id || el.getAttribute('title') || el.getAttribute('alt')
                        || el.getAttribute('aria-label') || (tag === 'SVG' && el.querySelector('title'));
                    return named ? tag.toLowerCase() : null;
                }
                if (isInteractive(el)) return tag.toLowerCase();
                // cursor is inherited, so the title check comes first and keeps getComputedStyle rare.
                if ((tag === 'I' || tag === 'SPAN') && (el.getAttribute('title') || el.getAttribute('aria-label'))
                    && window.getComputedStyle(el).cursor === 'pointer') return 'icon';
                return null;
            }
            """;

    private static final String OUTLINE_JS = ClickabilityChecker.STATE_FN + ModalScope.MODAL_FN
            + LocatorSuggester.SUGGEST_FN + KIND_FN + """
            // arguments[0]: the element to outline, or null for the page (the open dialog, if there is one).
            var root = arguments[0];
            var limit = arguments[1];
            var openModal = findOpenModal();
            var modalOnly = !root && !!openModal;
            if (!root) root = modalOnly ? openModal : document.body;

            var OUTLINE_SKIP = {SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, TEMPLATE: 1, HEAD: 1, OPTION: 1, DATALIST: 1};
            var GROUP_TAGS = {NAV: 'nav', HEADER: 'header', MAIN: 'main', FOOTER: 'footer', ASIDE: 'aside',
                FORM: 'form', FIELDSET: 'fieldset', TABLE: 'table', DIALOG: 'dialog'};
            var GROUP_ROLES = {navigation: 'nav', banner: 'header', main: 'main', contentinfo: 'footer',
                complementary: 'aside', form: 'form', search: 'search', dialog: 'dialog', alertdialog: 'dialog',
                menu: 'menu', menubar: 'menubar', listbox: 'listbox', tablist: 'tablist', toolbar: 'toolbar',
                grid: 'table', table: 'table', radiogroup: 'radiogroup', tree: 'tree'};
            var HEADINGS = {H1: 1, H2: 1, H3: 1, H4: 1, H5: 1, H6: 1};

            var listed = 0, hidden = 0, notListed = 0, behind = 0, frames = false;

            function clean(s, n) {
                s = (s || '').replace(/\\s+/g, ' ').trim();
                n = n || 60;
                return s.length > n ? s.slice(0, n) + '...' : s;
            }

            function attr(el, name) {
                return clean(el.getAttribute(name));
            }

            function labelledBy(el) {
                var ids = el.getAttribute('aria-labelledby');
                if (!ids) return '';
                var parts = [];
                ids.split(/\\s+/).forEach(function (id) {
                    var ref = id && document.getElementById(id);
                    if (ref) parts.push(ref.textContent);
                });
                return clean(parts.join(' '));
            }

            // A <label>'s own words, without the text of the field it wraps (a <select>'s options).
            function ownLabel(label, field) {
                var s = '';
                (function collect(n) {
                    for (var c = n.firstChild; c; c = c.nextSibling) {
                        if (c.nodeType === 3) s += c.textContent;
                        else if (c.nodeType === 1 && c !== field
                            && !/^(SELECT|TEXTAREA|INPUT|OPTION|SCRIPT|STYLE)$/.test(c.tagName)) collect(c);
                    }
                })(label);
                return clean(s);
            }

            function isField(tag) {
                return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT';
            }

            function nameOf(el, tag, kind) {
                var n = attr(el, 'aria-label') || labelledBy(el);
                if (n) return n;
                if (el.labels && el.labels.length) {
                    n = ownLabel(el.labels[0], el);
                    if (n) return n;
                }
                if (isField(tag)) {
                    if (tag === 'INPUT' && /^(button|submit|reset)$/i.test(el.type)) return clean(el.value);
                    return attr(el, 'placeholder') || attr(el, 'title') || (tag === 'INPUT' ? attr(el, 'alt') : '');
                }
                if (tag === 'IMG') return attr(el, 'alt') || attr(el, 'title');
                // An icon font's text is a glyph or a ligature name: its title says what it does.
                if (kind === 'icon' || tag === 'SVG') return attr(el, 'title') || clean(el.textContent);
                if (tag === 'IFRAME' || tag === 'FRAME') return attr(el, 'title') || attr(el, 'name');
                n = clean(el.textContent);
                if (n) return n;
                var inner = el.querySelector('img[alt], img[title], [aria-label], [title]');
                if (inner) return attr(inner, 'aria-label') || attr(inner, 'alt') || attr(inner, 'title');
                return attr(el, 'title');
            }

            // What a test reads back: a field's text, a <select>'s chosen option. A password is never shown.
            function valueOf(el, tag) {
                if (tag === 'SELECT') {
                    var chosen = [];
                    for (var i = 0; i < el.selectedOptions.length; i++) chosen.push(clean(el.selectedOptions[i].text));
                    return chosen.length ? clean(chosen.join(', '), 80) : null;
                }
                if (tag === 'TEXTAREA' || (tag === 'INPUT'
                    && !/^(button|submit|reset|image|checkbox|radio|file|hidden|password)$/i.test(el.type))) {
                    return el.value ? clean(el.value, 40) : null;
                }
                return null;
            }

            function flagsOf(el, tag, state) {
                var f = [];
                if (!state.enabled) f.push('disabled');
                if (el.readOnly && isField(tag)) f.push('readonly');
                if (tag === 'INPUT' && el.type === 'password' && el.value) f.push('filled');
                if ((tag === 'INPUT' && el.checked) || el.getAttribute('aria-checked') === 'true') f.push('checked');
                if (el.getAttribute('aria-selected') === 'true') f.push('selected');
                var expanded = el.getAttribute('aria-expanded');
                if (expanded === 'true') f.push('expanded');
                else if (expanded === 'false') f.push('collapsed');
                if (state.offscreen) f.push('offscreen');
                if (state.coveredBy) f.push('covered by ' + state.coveredBy);
                if (modalPosition(el, openModal) === 'behind') f.push('behind dialog');
                return f;
            }

            function groupKind(el, tag) {
                if (el === openModal) return 'dialog';
                var role = el.getAttribute('role');
                if (role && GROUP_ROLES[role]) return GROUP_ROLES[role];
                if (role === 'region' && (el.getAttribute('aria-label') || el.getAttribute('aria-labelledby'))) {
                    return 'region';
                }
                return GROUP_TAGS[tag] || null;
            }

            function groupName(el, tag) {
                var n = attr(el, 'aria-label') || labelledBy(el);
                if (n) return n;
                var first = el.firstElementChild;
                if (tag === 'FIELDSET' && first && first.tagName === 'LEGEND') return clean(first.textContent);
                if (tag === 'TABLE' && el.caption) return clean(el.caption.textContent);
                return '';
            }

            function walkChildren(el, depth, out, emit) {
                for (var c = el.firstElementChild; c; c = c.nextElementSibling) walk(c, depth, out, emit);
            }

            // emit false: only count the visible elements, skipping the open dialog (what is behind it).
            function walk(el, depth, out, emit) {
                var tag = el.tagName.toUpperCase();
                if (OUTLINE_SKIP[tag]) return;
                if (!emit && el === openModal) return;
                var group = el === openModal ? 'dialog' : null;
                var kind = group ? null : itemKind(el, tag);
                if (kind) {
                    var state = interactState(el, false);
                    // A <div onclick> or tabindex wrapper can hold real controls; native ones can't.
                    var wrapper = kind === tag.toLowerCase() && !isField(tag) && tag !== 'BUTTON' && tag !== 'A'
                        && tag !== 'IMG' && tag !== 'SVG' && tag !== 'IFRAME' && tag !== 'FRAME';
                    if (!emit) {
                        if (state.visible) behind++;
                        if (wrapper) walkChildren(el, depth, out, emit);
                        return;
                    }
                    if (!state.visible) {
                        hidden++;
                        return;
                    }
                    if (listed >= limit) {
                        notListed++;
                        return;
                    }
                    listed++;
                    if (kind === 'iframe') frames = true;
                    var node = {type: 'item', depth: depth, kind: kind, name: nameOf(el, tag, kind),
                        flags: flagsOf(el, tag, state)};
                    var value = valueOf(el, tag);
                    if (value) node.value = value;
                    var s = suggestLocator(el, openModal);
                    if (s) {
                        node.by = s.by;
                        node.byMatches = s.matches;
                        node.byIndex = s.index;
                    }
                    out.push(node);
                    if (wrapper) {
                        node.children = [];
                        walkChildren(el, depth + 1, node.children, emit);
                    }
                    return;
                }
                if (tag === 'SVG') return;
                if (!emit) {
                    walkChildren(el, depth, out, emit);
                    return;
                }
                group = group || groupKind(el, tag);
                if (group) {
                    var g = {type: 'group', depth: depth, kind: group, element: shortDescription(el),
                        name: groupName(el, tag), children: []};
                    var before = listed;
                    walkChildren(el, depth + 1, g.children, emit);
                    // A landmark with nothing to act on in it is noise.
                    if (listed > before) out.push(g);
                    return;
                }
                if ((HEADINGS[tag] || el.getAttribute('role') === 'heading') && listed < limit) {
                    var text = clean(el.textContent, 80);
                    if (text && interactState(el, false).visible) {
                        out.push({type: 'heading', depth: depth, kind: HEADINGS[tag] ? tag.toLowerCase() : 'heading',
                            name: text});
                    }
                }
                walkChildren(el, depth, out, emit);
            }

            var tree = [];
            if (root === document.body) walkChildren(root, 0, tree, true);
            else walk(root, 0, tree, true);
            if (modalOnly) walkChildren(document.body, 0, [], false);

            var lines = [];
            (function flatten(nodes) {
                for (var i = 0; i < nodes.length; i++) {
                    var children = nodes[i].children;
                    delete nodes[i].children;
                    lines.push(nodes[i]);
                    if (children) flatten(children);
                }
            })(tree);

            return {lines: lines, listed: listed, hidden: hidden, notListed: notListed, behindDialog: behind,
                openModal: openModal ? shortDescription(openModal) : null, dialogOnly: modalOnly, frames: frames};
            """;

    /** One line of the outline: a group (landmark, form, table, dialog), a heading, or an element to act on. */
    public record Line(Type type, int depth, String kind, String element, String name, String value,
                       String by, int byMatches, int byIndex, List<String> flags) {

        public enum Type { GROUP, HEADING, ITEM }

        /**
         * E.g. {@code select "Batch status" = "F - FUTURE" By.id("status") [disabled]}, or for a group
         * {@code dialog div#batch.modal.show "Batch":}; indented two spaces per level.
         */
        public String render() {
            StringBuilder s = new StringBuilder("  ".repeat(depth));
            if (type == Type.GROUP) {
                boolean tagIsKind = element.equals(kind) || element.startsWith(kind + "#")
                        || element.startsWith(kind + ".");
                s.append(tagIsKind ? element : kind + " " + element);
                if (!name.isEmpty()) s.append(" \"").append(name).append('"');
                return s.append(':').toString();
            }
            s.append(kind);
            if (!name.isEmpty()) s.append(" \"").append(name).append('"');
            if (type == Type.HEADING) return s.toString();
            if (value != null) s.append(" = \"").append(value).append('"');
            if (by == null) {
                s.append(" (no locator found; getPageElements describes it)");
            } else {
                s.append(' ').append(by);
                if (byMatches > 1) {
                    s.append(" (").append(byMatches).append(" matches, ")
                            .append(byIndex == 0 ? "first" : "index=" + byIndex).append(')');
                }
            }
            if (!flags.isEmpty()) s.append(" [").append(String.join(", ", flags)).append(']');
            return s.toString();
        }
    }

    /**
     * @param listed       elements in {@link #lines()}
     * @param hidden       interactive elements left out because they aren't visible
     * @param notListed    visible ones left out past the limit
     * @param behindDialog with {@code dialogOnly}, the visible interactive elements behind the open dialog
     * @param openModal    the open modal or dialog ({@code tag#id.class}), or null
     * @param dialogOnly   true when no root was given and a dialog is open, so only the dialog is outlined
     * @param frames       whether an {@code <iframe>} was listed, whose contents need {@code switchToFrame}
     * @param rootMatches  how many elements the root locator matched (the first is outlined); 0 for the page
     */
    public record Outline(List<Line> lines, int listed, int hidden, int notListed, int behindDialog,
                          String openModal, boolean dialogOnly, boolean frames, int rootMatches) {

        /** The lines, one per row. */
        public String render() {
            StringBuilder s = new StringBuilder();
            for (Line line : lines) {
                s.append(line.render()).append('\n');
            }
            return s.toString();
        }
    }

    private final WebDriver driver;

    public PageOutliner(WebDriver driver) {
        this.driver = driver;
    }

    /**
     * Outlines the page, or the open dialog if there is one.
     *
     * @param limit how many elements to list at most
     */
    public Outline outline(int limit) {
        return run(null, limit, 0);
    }

    /**
     * Outlines the first element {@code root} matches; a null {@code root} is {@link #outline(int)}.
     *
     * @throws NoSuchElementException if nothing matches {@code root}
     */
    public Outline outline(By root, int limit) {
        if (root == null) {
            return outline(limit);
        }
        List<WebElement> found = driver.findElements(root);
        if (found.isEmpty()) {
            throw new NoSuchElementException("No element matches " + root);
        }
        return run(found.getFirst(), limit, found.size());
    }

    private Outline run(WebElement root, int limit, int rootMatches) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be 1 or more, got " + limit);
        }
        Map<?, ?> raw = (Map<?, ?>) ((JavascriptExecutor) driver).executeScript(OUTLINE_JS, root, limit);
        List<Line> lines = new ArrayList<>();
        for (Object o : (List<?>) raw.get("lines")) {
            Map<?, ?> m = (Map<?, ?>) o;
            List<String> flags = new ArrayList<>();
            if (m.get("flags") instanceof List<?> list) {
                list.forEach(f -> flags.add(String.valueOf(f)));
            }
            lines.add(new Line(Line.Type.valueOf(((String) m.get("type")).toUpperCase(java.util.Locale.ROOT)),
                    number(m.get("depth")), (String) m.get("kind"), (String) m.get("element"),
                    m.get("name") == null ? "" : (String) m.get("name"), (String) m.get("value"),
                    (String) m.get("by"), number(m.get("byMatches")), number(m.get("byIndex")), List.copyOf(flags)));
        }
        return new Outline(List.copyOf(lines), number(raw.get("listed")), number(raw.get("hidden")),
                number(raw.get("notListed")), number(raw.get("behindDialog")), (String) raw.get("openModal"),
                Boolean.TRUE.equals(raw.get("dialogOnly")), Boolean.TRUE.equals(raw.get("frames")), rootMatches);
    }

    private static int number(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }
}
