package com.voltajeba.selenium.mcp.webdriver;

/**
 * Tells whether an element sits inside the open modal or dialog, or behind it. A locator such as
 * {@code By.id("jobCode")} that matches a field in a popup <em>and</em> one in the page behind it acts on
 * whichever comes first in the DOM, usually the one behind; reporting each match's position is how the
 * agent learns to scope the locator to the dialog.
 * <p>
 * This is a reporting script only. It is kept out of {@link ClickabilityChecker#STATE_FN} and
 * {@code wait-tracker.js}, which ship in the generated {@code Waits} helper, so it costs generated tests
 * nothing.
 */
final class ModalScope {

    private ModalScope() {
    }

    /**
     * Defines {@code findOpenModal()}, which returns the topmost visible {@code .modal.show},
     * {@code [role=dialog]}, {@code [role=alertdialog]}, {@code [aria-modal=true]} or {@code <dialog open>}
     * (or null), and {@code modalPosition(el, modal)}, which returns {@code 'in'}, {@code 'behind'} or null
     * (no modal, or {@code el} contains it), and {@code modalScope(modal)}, a CSS selector for the modal to
     * scope a locator with (its id, else the class or attribute that made it a modal). Nested candidates
     * count as one, the outermost. Of the rest, the topmost is the last in document order whose centre is
     * not covered by anything outside it; if all are covered, the last visible one.
     */
    static final String MODAL_FN = """
            var MODAL_SELECTOR = '.modal.show, [role=dialog], [role=alertdialog], [aria-modal=true], dialog[open]';

            function composedContains(outer, el) {
                for (var n = el; n; n = n.parentNode || n.host) {
                    if (n === outer) return true;
                }
                return false;
            }

            function modalShown(m) {
                var r = m.getBoundingClientRect();
                if (r.width <= 0 || r.height <= 0) return false;
                var cs = window.getComputedStyle(m);
                return cs.visibility !== 'hidden' && cs.visibility !== 'collapse' && parseFloat(cs.opacity) > 0;
            }

            function findOpenModal() {
                var all = document.querySelectorAll(MODAL_SELECTOR);
                var shown = [];
                for (var i = 0; i < all.length; i++) {
                    if (modalShown(all[i])) shown.push(all[i]);
                }
                var outer = [];
                for (var i = 0; i < shown.length; i++) {
                    var nested = false;
                    for (var j = 0; j < shown.length; j++) {
                        if (i !== j && shown[j].contains(shown[i])) { nested = true; break; }
                    }
                    if (!nested) outer.push(shown[i]);
                }
                if (!outer.length) return null;
                for (var i = outer.length - 1; i >= 0; i--) {
                    var r = outer[i].getBoundingClientRect();
                    var hit = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
                    if (hit && composedContains(outer[i], hit)) return outer[i];
                }
                return outer[outer.length - 1];
            }

            function modalPosition(el, modal) {
                if (!modal) return null;
                if (composedContains(modal, el)) return 'in';
                if (composedContains(el, modal)) return null;
                return 'behind';
            }

            function modalScope(m) {
                if (m.id) return '#' + CSS.escape(m.id);
                if (m.matches('.modal.show')) return '.modal.show';
                if (m.matches('dialog[open]')) return 'dialog[open]';
                if (m.getAttribute('aria-modal') === 'true') return '[aria-modal="true"]';
                return '[role="' + m.getAttribute('role') + '"]';
            }
            """;
}
