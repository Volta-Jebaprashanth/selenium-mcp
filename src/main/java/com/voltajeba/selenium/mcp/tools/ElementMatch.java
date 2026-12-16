package com.voltajeba.selenium.mcp.tools;

/**
 * Shared parameter descriptions: the locator strategy every element tool takes, and the optional
 * {@code index}/{@code visibleOnly} arguments that let element tools target the nth match of a locator
 * instead of always the first.
 */
final class ElementMatch {

    /**
     * Kept within {@link CompactToolListing#REQUIRED_PARAMETER} characters, so the compact listing shows it whole:
     * a strategy cut off there is one the model doesn't know it can use.
     */
    static final String LOCATOR_TYPE_DESC = "Locator strategy: id, name, css, xpath, className, linkText, "
            + "partialLinkText, tagName, text (visible text, e.g. Save), partialText (contains), or label "
            + "(aria-label, title, alt, placeholder, <label>)";

    static final String INDEX_DESC =
            "Zero-based index of the match to use when the locator matches several elements. Defaults to the first match.";
    static final String VISIBLE_ONLY_DESC =
            "Only consider elements that are currently displayed (applied before index). Defaults to false.";
    static final String VISIBLE_ONLY_ALL_DESC =
            "Only consider matching elements that are currently displayed. Defaults to false.";

    private ElementMatch() {
    }
}
