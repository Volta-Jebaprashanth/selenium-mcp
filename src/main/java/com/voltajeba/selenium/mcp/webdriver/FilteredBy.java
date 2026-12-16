package com.voltajeba.selenium.mcp.webdriver;

import org.openqa.selenium.By;
import org.openqa.selenium.SearchContext;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebElement;

import java.util.List;

/**
 * A {@link By} that narrows another locator's matches to the visible ones and/or the one at a
 * zero-based index, so callers can say "the 3rd visible match" instead of crafting a more specific
 * selector. Because it is an ordinary {@link By}, every {@code By}-based method (clicks, waits,
 * screenshots, ...) accepts it unchanged. Built by {@link Locators#toBy(String, String, Integer, boolean)}.
 */
public class FilteredBy extends By {

    private final By base;
    private final Integer index;
    private final boolean visibleOnly;

    public FilteredBy(By base, Integer index, boolean visibleOnly) {
        if (index != null && index < 0) {
            throw new IllegalArgumentException("index must be 0 or greater, got " + index);
        }
        this.base = base;
        this.index = index;
        this.visibleOnly = visibleOnly;
    }

    @Override
    public List<WebElement> findElements(SearchContext context) {
        List<WebElement> matches = base.findElements(context);
        if (visibleOnly) {
            matches = matches.stream().filter(FilteredBy::isDisplayed).toList();
        }
        if (index == null) {
            return matches;
        }
        return index < matches.size() ? List.of(matches.get(index)) : List.of();
    }

    public By base() {
        return base;
    }

    public Integer index() {
        return index;
    }

    public boolean visibleOnly() {
        return visibleOnly;
    }

    /**
     * @param baseMatches the base locator's matches, in document order
     * @return the position in {@code baseMatches} of the element {@link #findElement} would return, or -1 if
     * none; with {@code visibleOnly}, only as many matches are checked as it takes to get there
     */
    public int position(List<WebElement> baseMatches) {
        int wanted = index == null ? 0 : index;
        if (!visibleOnly) {
            return wanted < baseMatches.size() ? wanted : -1;
        }
        int seen = 0;
        for (int i = 0; i < baseMatches.size(); i++) {
            if (isDisplayed(baseMatches.get(i)) && seen++ == wanted) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isDisplayed(WebElement element) {
        try {
            return element.isDisplayed();
        } catch (StaleElementReferenceException e) {
            return false;
        }
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder(base.toString());
        if (visibleOnly) {
            sb.append(" [visible]");
        }
        if (index != null) {
            sb.append(" [index ").append(index).append(']');
        }
        return sb.toString();
    }
}
