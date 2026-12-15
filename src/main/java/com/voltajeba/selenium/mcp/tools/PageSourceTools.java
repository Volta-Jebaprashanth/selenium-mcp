package com.voltajeba.selenium.mcp.tools;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;
import com.voltajeba.selenium.mcp.webdriver.Tools;

/**
 * MCP-facing wrapper around {@link Tools} for focused, token-efficient views of the current
 * page, as alternatives to the full HTML returned by {@code BrowserTools#getPageSource()}.
 * The whole-page views go to a file through {@link PageSnapshotFiles}; the filtered query, which
 * the agent has already narrowed, comes back in the tool result.
 */
@Component
@ToolGroup("page-source")
public class PageSourceTools {

    private static final String LOCATOR_TYPE_DESC =
            "Locator strategy: id, name, css, xpath, className, linkText, partialLinkText, tagName, text (exact visible text, e.g. Create Put), or partialText (visible text contains).";
    private static final String NOTABLE_ATTRS_DESC =
            "id, class, name, type, href, src, value, placeholder, role, alt, title, for, target, "
                    + "data-testid, aria-label, aria-hidden, disabled, checked, selected, readonly";
    private static final String STATE_DESC = "visible, enabled and clickable (true/false; clickable means displayed, "
            + "enabled and not covered by another element, which is then named in coveredBy, e.g. a loading overlay). "
            + "An element outside the viewport gets offscreen:true and no clickable flag, since what covers it isn't "
            + "known until it is scrolled to - use isClickable for that.";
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

    @McpTool(description = "Save the ENTIRE page to a file as a JSON element tree rooted at <body>, without scripts, "
            + "styles, or comments - far easier to search than the full HTML source." + SAVED_TO_FILE
            + " Each node has tag, any notable "
            + "attributes present (" + NOTABLE_ATTRS_DESC + "), text (its own direct text, trimmed and truncated to "
            + "120 characters), and children. Interactive nodes (buttons, links, inputs, selects, ARIA buttons, "
            + "anything with onclick/tabindex) also get " + STATE_DESC + " "
            + "There is no locator filtering here - it always returns the whole page. "
            + "If you already know roughly what you're looking for (e.g. all inputs, or one specific element among "
            + "several), use getPageElementsFiltered instead - it targets matches directly and is much cheaper.")
    public String getPageElements(
            @McpToolParam(description = "Max tree depth to descend from <body>. Deeper subtrees are reported as "
                    + "childrenTruncated: <count> instead of being expanded. Defaults to 20.", required = false)
            Integer maxDepth) {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                return snapshots.deliver(PageSnapshotFiles.Kind.PAGE_ELEMENTS,
                        tools.getPageElements(maxDepth == null ? DEFAULT_MAX_DEPTH : maxDepth), tools, sessions.label());
            } catch (Exception e) {
                return sessions.label() + "Failed to get page elements: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Find every element matching a locator (not just the first) and describe each one as "
            + "JSON, optionally with surrounding context - the tool to reach for when you want a specific kind of "
            + "element (e.g. every <input>, every element with class 'card') rather than the whole page tree. "
            + "\n\nExample: locatorType=xpath, locatorValue=//input returns one entry per <input> on the page, each "
            + "with tag/id/class/name/type/etc. and its own direct text. Every match (and any interactive "
            + "descendant) also gets " + STATE_DESC + " "
            + "\n\nBy default only the matched elements themselves are returned. Turn on the extra context you need: "
            + "\n- includeAncestors=true adds each match's parent chain, immediate parent first up through <html> "
            + "last. Every node in the chain (and the match itself) gets siblingIndex/siblingCount, e.g. "
            + "siblingIndex:2, siblingCount:5 means it's the 2nd <div> among 5 sibling <div>s under that same "
            + "parent. Use this to build a locator that's actually unique, e.g. "
            + "\"(//form[@id='login']//input)[2]\" or \"div.container > form#login > input:nth-of-type(2)\", instead "
            + "of guessing and hitting 'multiple elements found'. "
            + "\n- includeSiblings=true adds the other children of the match's immediate parent, so you can see what "
            + "else is nearby (e.g. a <label> right before an <input>) without walking the whole ancestor chain. "
            + "\n- includeDescendants=true expands each match's own children (respecting maxDepth) - only useful "
            + "when the locator targets a container (e.g. a <form> or <div>) rather than a leaf element like "
            + "<input>. "
            + "\n\nResults are capped by limit (default 50); the response always reports totalMatches, "
            + "returnedMatches, and truncated so you know if more matches exist than were returned. A result over "
            + "20,000 characters (by default) is saved to a file under .selenium-mcp instead, and you get its path and those counts.")
    public String getPageElementsFiltered(
            @McpToolParam(description = LOCATOR_TYPE_DESC, required = true)
            String locatorType,
            @McpToolParam(description = "The locator value to match elements against, e.g. //input for xpath or "
                    + "input for css.", required = true)
            String locatorValue,
            @McpToolParam(description = "Include each match's ancestor chain (immediate parent first, up to <html> "
                    + "last), with siblingIndex/siblingCount on every node to help build a unique locator. Defaults "
                    + "to false.", required = false)
            Boolean includeAncestors,
            @McpToolParam(description = "Include each match's own descendant elements (respecting maxDepth). Useful "
                    + "when the locator targets a container rather than a leaf element. Defaults to false.", required = false)
            Boolean includeDescendants,
            @McpToolParam(description = "Include the other children of each match's immediate parent, for nearby "
                    + "context (e.g. a neighboring <label>). Defaults to false.", required = false)
            Boolean includeSiblings,
            @McpToolParam(description = "Max depth to descend when includeDescendants is true. Ignored otherwise. "
                    + "Defaults to 20.", required = false)
            Integer maxDepth,
            @McpToolParam(description = "Max number of matches to return. Defaults to 50.", required = false)
            Integer limit) {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                String result = tools.getPageElementsFiltered(locatorType, locatorValue,
                        Boolean.TRUE.equals(includeAncestors), Boolean.TRUE.equals(includeDescendants),
                        Boolean.TRUE.equals(includeSiblings), maxDepth == null ? DEFAULT_MAX_DEPTH : maxDepth,
                        limit == null ? DEFAULT_LIMIT : limit);
                return snapshots.deliverIfLarge(PageSnapshotFiles.Kind.MATCHING_ELEMENTS, result, tools,
                        "To get it directly instead, narrow the query: a more specific locator, a lower limit, or "
                                + "fewer of includeAncestors/includeSiblings/includeDescendants.");
            } catch (Exception e) {
                return sessions.label() + "Failed to get filtered page elements: " + ErrorMessages.of(e);
            }
        }
    }
}
