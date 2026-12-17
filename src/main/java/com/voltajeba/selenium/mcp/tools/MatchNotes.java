package com.voltajeba.selenium.mcp.tools;

import org.openqa.selenium.By;
import org.openqa.selenium.NoSuchElementException;
import com.voltajeba.selenium.mcp.webdriver.FilteredBy;
import com.voltajeba.selenium.mcp.webdriver.LocatorCode;
import com.voltajeba.selenium.mcp.webdriver.MatchInspector.Match;
import com.voltajeba.selenium.mcp.webdriver.MatchInspector.Matches;
import com.voltajeba.selenium.mcp.webdriver.Tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Explains a locator that matches more than one element, for tools that act on one. Selenium acts on the
 * first match, and so does the step; only the message changes. A popup whose field shares an id with one in
 * the page behind it is the usual case: the step hits the field behind, and without this note the agent
 * spends calls working out why.
 * <p>
 * On failure the note lists every match's state and how to reach the likely target. On success it is added
 * only when the locator is an {@code id} (ids are meant to be unique) or the match used was hidden or
 * covered, so a {@code text} or {@code css} locator that is rightly ambiguous adds nothing; never when the
 * caller passed {@code index}, which chose a match on purpose.
 * <p>
 * Usage: create one per tool call, pass {@link #by()} to the step, and append {@link #success()} or
 * {@link #failure(Exception)} to the result. For an action, {@link #by()} checks the matches before
 * returning, so the note describes the page the action saw and the check stays outside the action's
 * recorded timing; for a read-only query or a wait the check runs after the step.
 * <p>
 * An action's {@link #by()} also looks up, at the same moment, the pasteable {@code By} that {@link StepCode}
 * puts in the step's {@code [java]} line ({@link #code()}), since after the step the element may be gone.
 */
final class MatchNotes {

    static final int MAX_LISTED = 5;
    private static final Pattern CSS_IDENT = Pattern.compile("-?[A-Za-z_][A-Za-z0-9_-]*");

    private final Tools tools;
    private final String locatorType;
    private final String locatorValue;
    private final Integer index;
    private final boolean visibleOnly;
    private final boolean action;

    private By by;
    private Matches before;
    private LocatorCode.Source code;
    private boolean codeRetried;

    private MatchNotes(Tools tools, String locatorType, String locatorValue, Integer index, Boolean visibleOnly,
                       boolean action) {
        this.tools = tools;
        this.locatorType = locatorType;
        this.locatorValue = locatorValue;
        this.index = index;
        this.visibleOnly = Boolean.TRUE.equals(visibleOnly);
        this.action = action;
    }

    /**
     * For a step that changes the page (a click, typing, a frame switch): matches are checked before it.
     */
    static MatchNotes forAction(Tools tools, String locatorType, String locatorValue, Integer index, Boolean visibleOnly) {
        return new MatchNotes(tools, locatorType, locatorValue, index, visibleOnly, true);
    }

    /**
     * For a read-only query or a wait: matches are checked after it.
     */
    static MatchNotes forQuery(Tools tools, String locatorType, String locatorValue, Integer index, Boolean visibleOnly) {
        return new MatchNotes(tools, locatorType, locatorValue, index, visibleOnly, false);
    }

    /**
     * @return the step's locator; for an action, the matches are checked first
     * @throws IllegalArgumentException for an unknown strategy or a negative index, as {@link Tools#locator} does
     */
    By by() {
        if (by == null) {
            by = tools.locator(locatorType, locatorValue, index, visibleOnly);
            if (action) {
                before = inspect();
                code = lookUpCode();
            }
        }
        return by;
    }

    /**
     * @return a note to append to the step's success message, or an empty string
     */
    String success() {
        if (by == null) {
            return "";
        }
        Matches matches = action ? before : inspect();
        return matches == null ? "" : successNote(matches, locatorType, locatorValue);
    }

    /**
     * @return a note to append to the step's failure message, or an empty string; the matches are checked
     * again, since the failure is explained by the page as it is now
     */
    String failure(Exception e) {
        if (by == null || (e instanceof NoSuchElementException && !(by instanceof FilteredBy))) {
            // nothing was found, so there is nothing to tell apart
            return "";
        }
        Matches matches = inspect();
        return matches == null ? "" : failureNote(matches, locatorType, locatorValue);
    }

    /**
     * @return a {@code By} the test can paste for the step's element (see {@link LocatorCode}), or {@code null}.
     * For an action it was looked up before the step. If the element wasn't there yet - an implicit wait let the
     * step find it later - it is looked up once more now.
     */
    LocatorCode.Source code() {
        if (by == null) {
            return null;
        }
        if (code == null && !codeRetried) {
            codeRetried = true;
            code = lookUpCode();
        }
        return code;
    }

    private LocatorCode.Source lookUpCode() {
        try {
            return tools.locatorCode(by, locatorType, locatorValue);
        } catch (RuntimeException e) {
            // like the match check, the Java line is extra
            return null;
        }
    }

    private Matches inspect() {
        try {
            return tools.inspectMatches(by);
        } catch (RuntimeException e) {
            // the note is extra; a page that changed under it, or a closed browser, just means no note
            return null;
        }
    }

    static String successNote(Matches m, String locatorType, String locatorValue) {
        if (!m.ambiguous() || m.index() != null) {
            return "";
        }
        Match used = m.usedMatch();
        boolean suspicious = used != null && (!used.visible() || used.coveredBy() != null);
        if (!isId(locatorType) && !suspicious) {
            return "";
        }
        return "\n[matches] " + describe(m, locatorType, locatorValue);
    }

    static String failureNote(Matches m, String locatorType, String locatorValue) {
        return m.ambiguous() ? "\n[matches] " + describe(m, locatorType, locatorValue) : "";
    }

    static String describe(Matches m, String locatorType, String locatorValue) {
        StringBuilder sb = new StringBuilder();
        sb.append(locatorType).append('=').append(locatorValue).append(" matches ").append(m.count()).append(" elements");
        if (isId(locatorType)) {
            sb.append(" (an id should be unique)");
        }
        sb.append(m.used() >= 0 ? "; this step used #" + m.used() : "; " + noneUsed(m)).append(". ");
        sb.append(listing(m)).append(' ');
        sb.append(advice(m, locatorType, locatorValue));
        return sb.toString().strip();
    }

    private static String noneUsed(Matches m) {
        if (m.index() != null && m.visibleOnly()) {
            return "there is no displayed match at index=" + m.index();
        }
        return m.index() != null ? "there is no match at index=" + m.index() : "none of them is displayed";
    }

    private static String listing(Matches m) {
        List<String> items = new ArrayList<>();
        boolean modalNamed = false;
        int listed = Math.min(m.matches().size(), MAX_LISTED);
        for (int i = 0; i < listed; i++) {
            Match match = m.matches().get(i);
            String item = "#" + i + ": " + state(match);
            if (match.modal() != null) {
                item += (match.inModal() ? ", inside the open dialog" : ", behind the open dialog");
                if (!modalNamed) {
                    item += " " + m.openModal();
                    modalNamed = true;
                }
            }
            items.add(item);
        }
        String text = String.join("; ", items);
        int rest = m.matches().size() - listed;
        if (rest > 0) {
            long clickable = m.matches().subList(listed, m.matches().size()).stream().filter(Match::clickable).count();
            text += "; and " + rest + " more (" + clickable + " clickable)";
        }
        return text + ".";
    }

    private static String state(Match match) {
        if (!match.visible()) return "hidden";
        if (!match.enabled()) return "disabled";
        if (match.offscreen()) return "visible but offscreen";
        if (match.coveredBy() != null) return "covered by " + match.coveredBy();
        return "clickable";
    }

    private static String advice(Matches m, String locatorType, String locatorValue) {
        int target = likelyTarget(m);
        String test = "In the test, " + m.locator() + " finds #0";
        if (target < 0) {
            return test + ".";
        }
        if (target == 0) {
            return test + (m.used() == 0 ? ", the one this step used, but a locator that matches only it is safer." : ".");
        }
        StringBuilder sb = new StringBuilder(test).append(". To reach #").append(target)
                .append(m.used() == target ? " as this step did, the test needs to " : ", ");
        String inner = innerCss(locatorType, locatorValue);
        if (m.matches().get(target).inModal() && m.modalScope() != null && inner != null) {
            sb.append("scope the locator to the dialog (css ").append(m.modalScope()).append(' ').append(inner).append(')');
        } else {
            sb.append("use a locator that matches only it");
        }
        if (m.used() == target) {
            return sb.append('.').toString();
        }
        List<String> here = new ArrayList<>();
        here.add("index=" + target + (m.visibleOnly() ? " without visibleOnly" : ""));
        if (!m.visibleOnly() && firstVisible(m) == target) {
            here.add("visibleOnly=true");
        }
        sb.append("; in this session, pass ").append(String.join(" or ", here)).append('.');
        return sb.toString();
    }

    /**
     * The match the step most likely meant: inside the open dialog if there is one, clickable rather than
     * merely visible; -1 if none is visible.
     */
    static int likelyTarget(Matches m) {
        List<Match> all = m.matches();
        if (m.openModal() != null) {
            int inModal = first(all, x -> x.inModal() && x.clickable());
            if (inModal < 0) inModal = first(all, x -> x.inModal() && x.visible());
            if (inModal >= 0) return inModal;
        }
        int clickable = first(all, Match::clickable);
        if (clickable >= 0) return clickable;
        int onscreen = first(all, x -> x.visible() && x.enabled() && x.coveredBy() == null);
        return onscreen >= 0 ? onscreen : first(all, Match::visible);
    }

    private static int firstVisible(Matches m) {
        return first(m.matches(), Match::visible);
    }

    private static int first(List<Match> all, java.util.function.Predicate<Match> test) {
        for (int i = 0; i < all.size(); i++) {
            if (test.test(all.get(i))) return i;
        }
        return -1;
    }

    /**
     * @return a CSS selector equivalent to the locator, to put after a scope, or {@code null} if it has none
     */
    static String innerCss(String locatorType, String locatorValue) {
        String value = locatorValue.strip();
        return switch (locatorType.toLowerCase(Locale.ROOT)) {
            case "id" -> CSS_IDENT.matcher(value).matches() ? "#" + value : "[id=\"" + value.replace("\"", "\\\"") + "\"]";
            case "name" -> "[name=\"" + value.replace("\"", "\\\"") + "\"]";
            case "css", "cssselector" -> value.contains(",") ? null : value;
            case "classname", "class" -> CSS_IDENT.matcher(value).matches() ? "." + value : null;
            case "tagname", "tag" -> value;
            default -> null;
        };
    }

    private static boolean isId(String locatorType) {
        return "id".equalsIgnoreCase(locatorType);
    }
}
