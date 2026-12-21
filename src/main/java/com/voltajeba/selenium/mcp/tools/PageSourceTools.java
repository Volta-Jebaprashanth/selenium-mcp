package com.voltajeba.selenium.mcp.tools;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;
import com.voltajeba.selenium.mcp.webdriver.PageOutliner;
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
    static final int DEFAULT_OUTLINE_LIMIT = 200;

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
            + "anything with onclick/tabindex, and pointerIcon: a named <img>/<svg>, or <i>/<span> with a title, "
            + "showing a pointer cursor outside any of those), also gets " + STATE_DESC + " "
            + "\n\nA match also gets by, a Selenium Java locator for it to paste into the test, e.g. "
            + "By.id(\"save\") or By.cssSelector(\"img[title='Add New']\"): its id (with its tag, input#save, if other "
            + "elements repeat it), name or data-testid, else a short CSS (tag with aria-label/title/alt/placeholder "
            + "or stable classes) or XPath on its text (for a table row, on one button, link or cell in it), scoped "
            + "to an ancestor with a unique id or the open dialog when that is what makes it unique. It finds only "
            + "that element unless byMatches is given: then no unique one was found, byMatches is how many elements "
            + "it finds and byIndex (if not 0) which of them this is, to pass as index. Generated-looking ids and "
            + "classes (css-1x2y3z, :r1:) are not used, nor is a container's whole text, so a container with nothing "
            + "else to go by has no by. "
            + "\n\nExample: locatorType=xpath, locatorValue=//input returns one entry per <input> on the page. Prefer a "
            + "locator whenever you know roughly what you're after (e.g. every <input>, a form, elements with class "
            + "'card'): the whole page is large, so for a first look at one use getPageOutline. "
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
            return "visibleOnly filters the matches of a locator: give locatorType and locatorValue too. To see what is "
                    + "visible on the page, call getPageOutline instead: one line per visible element a test can act "
                    + "on, with its By. If it isn't in your tool list, run it with callTool.";
        }
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                int depth = maxDepth == null ? DEFAULT_MAX_DEPTH : maxDepth;
                if (noType) {
                    return snapshots.deliverIfLarge(PageSnapshotFiles.Kind.PAGE_ELEMENTS, tools.getPageElements(depth),
                            tools, "To get less, call getPageOutline for just the visible elements a test can act on, or "
                                    + "give a locator, e.g. css form or xpath //input, or a lower maxDepth.");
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

    @McpTool(description = "First look at a page or popup: one line per visible element a test can act on, each "
            + "with its By locator. It lists interactive elements (links, buttons, fields, selects, checkboxes, "
            + "ARIA widgets, onclick/tabindex elements, and icons: <img>/<svg> with an id, title, alt or aria-label, "
            + "pointer-cursor <i>/<span> with a title), each indented under the "
            + "landmarks, forms, fieldsets, tables, menus and dialogs that hold them, with the headings above them. "
            + "Each line is: kind \"name\" [= \"current value\"] By [(N matches, index=i)] [flags], e.g. "
            + "select \"Batch status\" = \"F - FUTURE\" By.id(\"status\") or "
            + "img \"Add New\" By.cssSelector(\"img[title='Add New']\") [covered by div.toast]. The name is the "
            + "aria-label, <label>, placeholder, text, alt or title; the By is the Selenium Java locator getPageElements "
            + "suggests, unique unless the matches count says otherwise (then pass index). Flags: disabled, readonly, "
            + "checked, selected, expanded/collapsed, filled (a password, never shown), offscreen, covered by <element>, "
            + "behind dialog. Hidden elements are left out and counted. "
            + "\n\nWhile a modal or dialog is open, only the dialog is outlined and what is behind it is counted; give "
            + "locatorType=tagName, locatorValue=body to see the whole page. With a locator, the first element it "
            + "matches is outlined (e.g. css form#search). Follow it with getPageElements for the details of a few "
            + "elements. Iframe contents need switchToFrame first; shadow DOM is not entered. It only reads the page.")
    public String getPageOutline(
            @McpToolParam(description = LOCATOR_TYPE_DESC + " Omit, with locatorValue, for the page (or the open "
                    + "dialog).", required = false)
            String locatorType,
            @McpToolParam(description = "The locator value of the container to outline, e.g. form#search for css. "
                    + "Omit, with locatorType, for the page.", required = false)
            String locatorValue,
            @McpToolParam(description = "Max number of elements to list; the rest are counted. Defaults to "
                    + DEFAULT_OUTLINE_LIMIT + ".", required = false)
            Integer limit) {
        boolean noType = locatorType == null || locatorType.isBlank();
        boolean noValue = locatorValue == null || locatorValue.isBlank();
        if (noType != noValue) {
            return "Give both locatorType and locatorValue, or neither for the page.";
        }
        if (limit != null && limit < 1) {
            return "limit must be 1 or more.";
        }
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                int max = limit == null ? DEFAULT_OUTLINE_LIMIT : limit;
                PageOutliner.Outline outline = noType ? tools.getPageOutline(max)
                        : tools.getPageOutline(locatorType, locatorValue, max);
                String root = noType ? null : locatorType + "=" + locatorValue;
                String summary = outlineSummary(outline, root);
                String text = summary + "\n\n" + outline.render() + outlineFooter(outline, max);
                return snapshots.deliverIfLarge(PageSnapshotFiles.Kind.PAGE_OUTLINE, text.strip(), tools,
                        summary + " To get it directly instead, give a lower limit or a locator for the part of the "
                                + "page you need, e.g. css=form or css=nav.");
            } catch (Exception e) {
                return sessions.label() + "Failed to outline the page: " + ErrorMessages.of(e);
            }
        }
    }

    /** The first line: what was outlined and what was left out. */
    static String outlineSummary(PageOutliner.Outline outline, String root) {
        StringBuilder s = new StringBuilder("Outline of ");
        if (root != null) {
            s.append(outline.rootMatches() > 1 ? "the first of " + outline.rootMatches() + " matches of " : "")
                    .append(root);
        } else if (outline.dialogOnly()) {
            s.append("the open dialog ").append(outline.openModal());
        } else {
            s.append("the page");
        }
        s.append(": ").append(outline.listed()).append(outline.listed() == 1 ? " element" : " elements");
        if (outline.listed() > 0) s.append(", each with a By for the test");
        s.append('.');
        if (outline.hidden() > 0) {
            s.append(' ').append(outline.hidden()).append(" hidden ").append(outline.hidden() == 1 ? "one" : "ones")
                    .append(" left out.");
        }
        if (outline.dialogOnly()) {
            s.append(' ').append(outline.behindDialog()).append(" visible ")
                    .append(outline.behindDialog() == 1 ? "element is" : "elements are")
                    .append(" behind the dialog, not listed: give locatorType=tagName, locatorValue=body to list them, "
                            + "marked [behind dialog].");
        } else if (outline.openModal() != null) {
            s.append(" Open dialog: ").append(outline.openModal())
                    .append("; a locator whose first match is [behind dialog] hits the page behind it in a test too.");
        }
        return s.toString();
    }

    private static String outlineFooter(PageOutliner.Outline outline, int limit) {
        StringBuilder s = new StringBuilder();
        if (outline.notListed() > 0) {
            s.append('\n').append(outline.notListed()).append(" more visible ")
                    .append(outline.notListed() == 1 ? "element is" : "elements are").append(" not listed (limit ")
                    .append(limit).append("): give a locator for the part of the page you need, or a higher limit.");
        }
        if (outline.frames()) {
            s.append("\nAn iframe's elements aren't listed: switchToFrame into it, then getPageOutline again.");
        }
        return s.toString();
    }
}
