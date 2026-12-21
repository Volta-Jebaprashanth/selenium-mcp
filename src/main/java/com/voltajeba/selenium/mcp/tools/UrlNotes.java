package com.voltajeba.selenium.mcp.tools;

import com.voltajeba.selenium.mcp.webdriver.AutoWaiter.UrlChange;
import com.voltajeba.selenium.mcp.webdriver.Locators;
import com.voltajeba.selenium.mcp.webdriver.Tools;

/**
 * The {@code [url]} note an action adds to its result when the page's URL changed across it, with the
 * {@code ExpectedConditions} that waits for (and checks) the new route. In Run 2 of the Playwright comparison,
 * Playwright's results showed each route change and its test turned them into {@code urlContains} waits, while
 * selenium-mcp needed a separate {@code getCurrentUrl} and its test had no URL checks.
 * <p>
 * The query string is never printed: it can carry typed search text, tokens or one-time codes, and a route
 * check rarely needs it. The condition is the shortest part of the new URL that the old one didn't contain:
 * the fragment for a hash route ({@code #/app/home}), else the path (with host, for another origin), else
 * the whole URL with {@code urlToBe}. A {@code navigate} that ends on the URL it asked for says nothing; one that
 * was redirected is compared with the URL it asked for rather than the page before.
 * <p>
 * A URL that changed only after a step had returned is reported with the next action, and put down to the earlier
 * step, as {@link FeedbackNotes} does with toasts: under {@code AutoWaitSettings.NONE} a route that follows a
 * response usually changes then.
 */
final class UrlNotes {

    static final String PREFIX = "\n[url] ";
    static final int MAX_LENGTH = 200;
    private static final String NAVIGATE = "navigate ";
    static final int TIMEOUT_SECONDS = 10;

    private UrlNotes() {
    }

    /**
     * @return the note for a change that came after an earlier step returned and before the last action, or an
     * empty string; each is reported once
     */
    static String beforeLastStep(Tools tools) {
        try {
            UrlChange change = tools.consumeLateUrlChange();
            return change == null ? "" : ofLate(change);
        } catch (RuntimeException e) {
            return "";
        }
    }

    static String ofLate(UrlChange change) {
        Url before = Url.parse(change.from());
        Url after = Url.parse(change.to());
        boolean onlyQuery = before.withoutQuery().equals(after.withoutQuery());
        return PREFIX + "After step " + change.step() + " (" + withoutQuery(change.action()) + ") returned, "
                + (onlyQuery ? "only the query string of the URL changed" : "the URL changed to " + shown(after))
                + " - that step's effect, not this one's."
                + (onlyQuery ? "" : advice(before, after));
    }

    /**
     * @return the note for the last action, or an empty string
     */
    static String forLastStep(Tools tools) {
        UrlChange change;
        int current;
        try {
            change = tools.getLastUrlChange();
            current = tools.getCurrentStep().number();
        } catch (RuntimeException e) {
            return "";
        }
        if (change == null || change.step() != current) {
            return "";
        }
        return of(change);
    }

    static String of(UrlChange change) {
        Url before = Url.parse(change.from());
        Url after = Url.parse(change.to());
        if (change.action() != null && change.action().startsWith(NAVIGATE)) {
            Url requested = Url.parse(change.action().substring(NAVIGATE.length()));
            if (sameLocation(requested, after)) {
                return "";
            }
            // the test's driver.get asks for the same URL, so the condition sets the redirect apart from that one
            return PREFIX + "The page ended up on " + shown(after) + ", not the URL navigated to (a redirect)."
                    + advice(requested, after);
        }
        if (before.withoutQuery().equals(after.withoutQuery())) {
            return PREFIX + "Only the query string changed (not shown: it can hold typed text or tokens).";
        }
        return PREFIX + "URL changed to " + shown(after) + "." + advice(before, after);
    }

    /**
     * @return the action, with the query string of a {@code navigate}'s URL left out
     */
    private static String withoutQuery(String action) {
        return action != null && action.startsWith(NAVIGATE)
                ? NAVIGATE + shown(Url.parse(action.substring(NAVIGATE.length()))) : action;
    }

    private static String advice(Url before, Url after) {
        String condition = condition(before, after);
        return condition == null ? "" : " To wait for it, or check it, in the test: new WebDriverWait(driver, "
                + "Duration.ofSeconds(" + TIMEOUT_SECONDS + ")).until(" + condition + ");";
    }

    /**
     * @return the {@code ExpectedConditions} call that holds once the page is on {@code after}, and didn't hold
     * on {@code before}; {@code null} when there is no short one
     */
    static String condition(Url before, Url after) {
        if (after.origin() == null || after.withoutQuery().length() > MAX_LENGTH) {
            return null;
        }
        String part;
        if (!after.origin().equals(before.origin())) {
            part = after.host() + after.path() + after.fragment();
        } else if (after.path().equals(before.path())) {
            part = after.fragment();
        } else {
            part = after.path() + after.fragment();
        }
        if (part.length() > 1 && !part.equals("#/") && !before.withoutQuery().contains(part)) {
            return "ExpectedConditions.urlContains(" + Locators.javaString(part) + ")";
        }
        return after.hadQuery() ? null : "ExpectedConditions.urlToBe(" + Locators.javaString(after.withoutQuery()) + ")";
    }

    private static boolean sameLocation(Url a, Url b) {
        return trimSlash(a.withoutQuery()).equals(trimSlash(b.withoutQuery()));
    }

    private static String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String shown(Url url) {
        String text = url.withoutQuery();
        if (text.length() > MAX_LENGTH) {
            text = text.substring(0, MAX_LENGTH) + "...(+" + (text.length() - MAX_LENGTH) + " chars)";
        }
        return text + (url.hadQuery() ? " (query string not shown)" : "");
    }

    /**
     * A URL split by hand rather than with {@link java.net.URI}, which rejects some URLs browsers report.
     *
     * @param origin   scheme and host without credentials, e.g. {@code https://app.example.com:8443}; {@code null}
     *                 for a URL with no host, such as {@code about:blank} or {@code data:}
     * @param path     the path, e.g. {@code /app/index.html}; for a URL with no host, everything before the query
     * @param fragment the fragment without its own query string, e.g. {@code #/app/home}, or empty
     * @param hadQuery whether a query string was left out, after the path or inside the fragment
     */
    record Url(String origin, String path, String fragment, boolean hadQuery) {

        static Url parse(String url) {
            String rest = url == null ? "" : url;
            String fragment = "";
            int hash = rest.indexOf('#');
            if (hash >= 0) {
                fragment = rest.substring(hash);
                rest = rest.substring(0, hash);
            }
            boolean hadQuery = false;
            int query = rest.indexOf('?');
            if (query >= 0) {
                hadQuery = true;
                rest = rest.substring(0, query);
            }
            int fragmentQuery = fragment.indexOf('?');
            if (fragmentQuery >= 0) {
                hadQuery = true;
                fragment = fragment.substring(0, fragmentQuery);
            }
            int scheme = rest.indexOf("://");
            if (scheme < 0) {
                return new Url(null, rest, fragment, hadQuery);
            }
            int slash = rest.indexOf('/', scheme + 3);
            String authority = slash < 0 ? rest.substring(scheme + 3) : rest.substring(scheme + 3, slash);
            String host = authority.substring(authority.lastIndexOf('@') + 1);
            return new Url(rest.substring(0, scheme + 3) + host, slash < 0 ? "" : rest.substring(slash),
                    fragment, hadQuery);
        }

        String host() {
            return origin == null ? "" : origin.substring(origin.indexOf("://") + 3);
        }

        String withoutQuery() {
            return (origin == null ? "" : origin) + path + fragment;
        }
    }
}
