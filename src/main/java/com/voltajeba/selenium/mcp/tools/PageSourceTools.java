package com.voltajeba.selenium.mcp.tools;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;
import com.voltajeba.selenium.mcp.webdriver.Tools;

/**
 * MCP-facing wrapper around {@link Tools} for focused, token-efficient views of the current
 * page, as alternatives to the full HTML returned by {@code BrowserTools#getPageSource()}.
 * Scripts and styles go to a file through {@link PageSnapshotFiles}; {@code getPageElements}, with or
 * without a locator, comes back in the tool result unless it is over the inline limit.
 */
@Component
@ToolGroup("page-source")
public class PageSourceTools {

    private static final String LOCATOR_TYPE_DESC =
            ElementMatch.LOCATOR_TYPE_DESC + ".";
    private static final String NOTABLE_ATTRS_DESC =
            "id, class, name, type, href, src, value, placeholder, role, alt, title, for, target, "
                    + "data-testid, aria-label, aria-hidden, disabled, checked, selected, readonly";
    private static final String STATE_DESC = "visible, enabled and clickable (true/false; clickable means displayed, "
            + "enabled and not covered by another element, which is then named in coveredBy, e.g. a loading overlay). "
            + "An element outside the viewport gets offscreen:true and no clickable flag, since what covers it isn't "
            + "known until it is scrolled to - use isClickable for that. While a modal or dialog is open (.modal.show, "
            + "[role=dialog], [aria-modal=true], <dialog open>), the response names it in openModal and these "
            + "elements also get inModal:true or behindModal:true (outside it) - a locator whose first match is "
            + "behindModal hits the page behind the popup in a test too, so scope it to the dialog.";
    private static final String VISIBLE_ONLY_DESC = "Only return matches that are visible, applied before limit; "
            + "totalMatches still counts every match and visibleMatches the visible ones. Defaults to false. "
            + "Visible is each match's visible flag (non-zero size, not visibility:hidden, not opacity:0), which can "
            + "differ from Selenium's isDisplayed used by the action tools' visibleOnly: e.g. an <option> of a "
            + "closed <select> is not visible here but displayed to Selenium. Filters the matches only, not their "
            + "ancestors, siblings or descendants.";
    private static final int DEFAULT_MAX_DEPTH = 20;
    private static final int DEFAULT_LIMIT = 50;

    static final String SAVED_TO_FILE = " Saved to a file under .selenium-mcp; the result gives its path, for you to "
            + "search with your file tools (returned directly instead when the server runs with "
            + "--selenium.mcp.page-output=inline).";

    private final BrowserSessions sessions;
    private final PageSnapshotFiles snapshots;

    public PageSourceTools(BrowserSessions sessions, PageSnapshotFiles snapshots) {
        this.sessions = sessions;
        this.snapshots = snapshots;
    }

    @McpTool(description = "Save every <script> on the current page to a JSON file, without the rest of the HTML. "
            + "Each entry has type (external or inline), plus src for external scripts or content for inline "
            + "scripts. Inline content over 10,000 characters is truncated with truncated: true." + SAVED_TO_FILE)
    public String getPageScripts() {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                return snapshots.deliver(PageSnapshotFiles.Kind.PAGE_SCRIPTS, tools.getPageScripts(), tools,
                        sessions.label());
            } catch (Exception e) {
                return sessions.label() + "Failed to get page scripts: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Save every stylesheet on the current page to a JSON file, without the rest of the HTML. "
            + "Each entry has type (external or inline), plus href for external stylesheets or content for inline "
            + "<style> tags. Inline content over 10,000 characters is truncated with truncated: true." + SAVED_TO_FILE)
    public String getPageStyles() {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                return snapshots.deliver(PageSnapshotFiles.Kind.PAGE_STYLES, tools.getPageStyles(), tools,
                        sessions.label());
            } catch (Exception e) {
                return sessions.label() + "Failed to get page styles: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Describe page elements as JSON for building locators: every element matching a locator "
            + "(not just the first), or with no locator the whole page as a tree from <body>. "
            + "Each element has tag, any notable attributes present (" + NOTABLE_ATTRS_DESC + "), and text (its own "
            + "direct text, trimmed and truncated to 120 characters); scripts, styles and comments are left out. "
            + "Every match, and every interactive element in a tree (buttons, links, inputs, selects, ARIA buttons, "
            + "anything with onclick/tabindex), also gets " + STATE_DESC + " "
            + "\n\nEvery match also gets by, a Selenium Java locator for it to paste into the test, e.g. "
            + "By.id(\"save\") or By.cssSelector(\"img[title='Add New']\"): its id, name or data-testid, else a "
            + "short CSS (tag with aria-label/title/alt/placeholder or stable classes) or XPath on its text, scoped "
            + "to an ancestor with a unique id or the open dialog when that is what makes it unique. It finds only "
            + "that element unless byMatches is given: then no unique one was found, byMatches is how many elements "
            + "it finds and byIndex (if not 0) which of them this is, to pass as index. Generated-looking ids and "
            + "classes (css-1x2y3z, :r1:) are not used. "
            + "\n\nExample: locatorType=xpath, locatorValue=//input returns one entry per <input> on the page. Prefer a "
            + "locator whenever you know roughly what you're after (e.g. every <input>, a form, elements with class "
            + "'card'): the whole page is large. "
            + "\n\nBy default only the matched elements themselves are returned. Turn on the extra context you need: "
            + "\n- includeAncestors=true adds each match's parent chain, immediate parent first up through <html> "
            + "last. Every node in the chain (and the match itself) gets siblingIndex/siblingCount, e.g. "
            + "siblingIndex:2, siblingCount:5 means it's the 2nd <div> among 5 sibling <div>s under that same "
            + "parent. Use this to build a locator that's actually unique, e.g. "
            + "\"(//form[@id='login']//input)[2]\" or \"div.container > form#login > input:nth-of-type(2)\", instead "
            + "of guessing and hitting 'multiple elements found'. "
            + "\n- includeSiblings=true adds the other children of the match's immediate parent, so you can see what "
            + "else is nearby (e.g. a <label> right before an <input>) without walking the whole ancestor chain. "
            + "\n- includeDescendants=true expands each match's own children (respecting maxDepth) - for a locator "
            + "that targets a container (e.g. a <form> or <div>) rather than a leaf element like <input>. "
            + "\n\nThe response is {totalMatches[, visibleMatches], returnedMatches, truncated[, openModal], "
            + "matches}; matches are capped by limit (default 50), after the visibleOnly filter when it is on. "
            + "Attribute values over 200 characters are cut, with the number of characters left out, and a data: "
            + "URL (an inline icon's src) keeps only its header and length; id, name, type, role, for and "
            + "data-testid are never cut. With no locator, matches is the single <body> entry with its "
            + "descendants. A result over 20,000 characters (by default) is saved to a file under .selenium-mcp "
            + "instead: you get its path and those counts, and search it with your file tools.")
    public String getPageElements(
            @McpToolParam(description = LOCATOR_TYPE_DESC + " Omit, with locatorValue, for the whole page.",
                    required = false)
            String locatorType,
            @McpToolParam(description = "The locator value to match elements against, e.g. //input for xpath or "
                    + "input for css. Omit, with locatorType, for the whole page.", required = false)
            String locatorValue,
            @McpToolParam(description = "Include each match's ancestor chain (immediate parent first, up to <html> "
                    + "last), with siblingIndex/siblingCount on every node to help build a unique locator. Defaults "
                    + "to false.", required = false)
            Boolean includeAncestors,
            @McpToolParam(description = "Include each match's own descendant elements (respecting maxDepth). Useful "
                    + "when the locator targets a container rather than a leaf element. Defaults to false; always on "
                    + "for the whole page.", required = false)
            Boolean includeDescendants,
            @McpToolParam(description = "Include the other children of each match's immediate parent, for nearby "
                    + "context (e.g. a neighboring <label>). Defaults to false.", required = false)
            Boolean includeSiblings,
            @McpToolParam(description = "Max depth to descend for descendants and the whole page; deeper subtrees "
                    + "are reported as childrenTruncated: <count>. Defaults to 20.", required = false)
            Integer maxDepth,
            @McpToolParam(description = "Max number of matches to return. Defaults to 50.", required = false)
            Integer limit,
            @McpToolParam(description = VISIBLE_ONLY_DESC, required = false)
            Boolean visibleOnly) {
        boolean noType = locatorType == null || locatorType.isBlank();
        boolean noValue = locatorValue == null || locatorValue.isBlank();
        if (noType != noValue) {
            return "Give both locatorType and locatorValue, or neither for the whole page.";
        }
        if (noType && Boolean.TRUE.equals(visibleOnly)) {
            return "visibleOnly filters the matches of a locator: give locatorType and locatorValue too.";
        }
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                int depth = maxDepth == null ? DEFAULT_MAX_DEPTH : maxDepth;
                if (noType) {
                    return snapshots.deliverIfLarge(PageSnapshotFiles.Kind.PAGE_ELEMENTS, tools.getPageElements(depth),
                            tools, "To get less, give a locator, e.g. css form or xpath //input, or a lower maxDepth.");
                }
                String result = tools.getPageElements(locatorType, locatorValue,
                        Boolean.TRUE.equals(includeAncestors), Boolean.TRUE.equals(includeDescendants),
                        Boolean.TRUE.equals(includeSiblings), depth, limit == null ? DEFAULT_LIMIT : limit,
                        Boolean.TRUE.equals(visibleOnly));
                return snapshots.deliverIfLarge(PageSnapshotFiles.Kind.MATCHING_ELEMENTS, result, tools,
                        "To get it directly instead, narrow the query: a more specific locator, a lower limit, or "
                                + "fewer of includeAncestors/includeSiblings/includeDescendants.");
            } catch (Exception e) {
                return sessions.label() + "Failed to get page elements: " + ErrorMessages.of(e);
            }
        }
    }
}
