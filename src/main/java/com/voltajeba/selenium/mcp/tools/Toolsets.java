package com.voltajeba.selenium.mcp.tools;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tags every {@code @McpTool} with exactly one toolset. {@code --toolsets} picks the toolsets whose
 * tools {@code tools/list} returns; the rest stay callable, both directly and through
 * {@link GatewayTools}. Unlike {@link ToolGroup}, which removes whole tool classes from the server,
 * a toolset only hides tools from the list, so a client that loads every schema up front pays for
 * fewer of them while every tool stays reachable.
 * <p>
 * A new tool goes into one toolset here; {@code ToolsetsTest} fails until it does.
 */
public final class Toolsets {

    public static final String ALL = "all";
    public static final String CORE = "core";

    /** Always listed whenever the toolset selection is not {@code all}; never part of a toolset. */
    public static final List<String> GATEWAY_TOOLS = List.of("listTools", "describeTool", "callTool");

    private static final Map<String, Toolset> TOOLSETS = new LinkedHashMap<>();
    private static final Map<String, String> TOOLSET_OF = new LinkedHashMap<>();

    static {
        add(CORE, "open, attach to and close browsers, navigate, find locators, click/type, wait, and the wait report",
                "getStatus", "openBrowser", "launchDebugBrowser", "connectToBrowser", "closeBrowser", "listSessions",
                "switchSession", "navigate", "getCurrentUrl", "click", "sendKeys", "pressKey", "getText",
                "elementExists", "getPageElements", "waitForVisible", "waitForInvisible", "waitForClickable",
                "takeScreenshot", "setAutoWait", "getWaitReport", "getWaitCodeSnippets");
        add("navigation", "history, page title, tabs/windows and window size/position",
                "back", "forward", "refresh", "getTitle", "openNewTab", "closeCurrentWindow", "getWindowHandle",
                "getWindowHandles", "switchToWindow", "getWindowSize", "setWindowSize", "setWindowPosition",
                "maximizeWindow", "minimizeWindow", "fullscreenWindow");
        add("inspect", "an outline of the page with a locator per element; element attributes, CSS, geometry and "
                        + "state; page source, scripts and styles",
                "getPageOutline", "getAttribute", "getCssValue", "getTagName", "getElementLocation", "getElementSize",
                "getElementsText", "countElements", "isClickable", "isDisplayed", "isEnabled", "isSelected",
                "getPageSource", "getPageScripts", "getPageStyles");
        add("actions", "double/right click, hover, click-and-hold, drag and drop, scrolling and file upload",
                "doubleClick", "rightClick", "hover", "clickAndHold", "releaseClick", "dragAndDrop",
                "dragAndDropByOffset", "scrollBy", "scrollIntoView", "scrollToBottom", "scrollToTop", "uploadFile");
        add("network", "capture, block and mock requests, throttle the network, HTTP Basic auth (Chrome/Edge)",
                "startNetworkCapture", "stopNetworkCapture", "getNetworkLog", "getNetworkEntry", "clearNetworkLog", "blockRequests",
                "clearBlockedRequests", "mockResponse", "clearMockResponses", "setNetworkConditions",
                "getNetworkConditions", "clearNetworkConditions", "setBasicAuthCredentials");
        add("waits", "the explicit waits beyond visible/invisible/clickable, network idle, and the session's wait settings",
                "waitForPresent", "waitForAttributeToBe", "waitForElementCount", "waitForJsCondition",
                "waitForNumberOfWindowsToBe", "waitForPageLoad", "waitForTextPresent", "waitForTitleContains",
                "waitForUrlContains", "waitForNetworkIdle", "getPendingRequestCount", "getAutoWait");
        add("select", "<select> dropdowns",
                "selectByIndex", "selectByValue", "selectByVisibleText", "deselectAllOptions", "isMultipleSelect",
                "getSelectedOptionsText");
        add("scripts", "run JavaScript, scripts that run on every page load, and the browser console log",
                "executeScript", "addInitScript", "removeInitScript", "startConsoleCapture", "getConsoleLogs",
                "clearConsoleLogs");
        add("http", "REST API calls independent of the browser, for REST Assured-style checks",
                "httpGet", "httpPost", "httpPut", "httpPatch", "httpDelete", "httpRequest");
        add("frames", "switch into and out of frames/iframes",
                "switchToFrame", "switchToFrameByIndex", "switchToFrameByNameOrId", "switchToParentFrame",
                "switchToDefaultContent");
        add("alerts", "JavaScript alert, confirm and prompt dialogs",
                "acceptAlert", "dismissAlert", "getAlertText", "isAlertPresent", "sendKeysToAlert");
        add("cookies", "read, add and delete cookies",
                "addCookie", "getCookie", "getAllCookies", "deleteCookie", "deleteAllCookies");
        add("output", "PDF of the page and screenshots of a single element",
                "printToPdf", "takeElementScreenshot");
    }

    private Toolsets() {
    }

    record Toolset(String name, String summary, List<String> tools) {
    }

    private static void add(String name, String summary, String... tools) {
        TOOLSETS.put(name, new Toolset(name, summary, List.of(tools)));
        for (String tool : tools) {
            String previous = TOOLSET_OF.put(tool, name);
            if (previous != null) {
                throw new IllegalStateException("Tool " + tool + " is in both toolsets " + previous + " and " + name);
            }
        }
    }

    /** @return the toolset names, {@code core} first, in the order {@code listTools} shows them */
    public static Set<String> names() {
        return Collections.unmodifiableSet(TOOLSETS.keySet());
    }

    static Toolset toolset(String name) {
        return TOOLSETS.get(name);
    }

    /** @return the toolset a tool is tagged with, or {@code null} for a gateway tool or an untagged one */
    public static String toolsetOf(String tool) {
        return TOOLSET_OF.get(tool);
    }

    /** @return every tagged tool name, toolset by toolset */
    static Set<String> taggedTools() {
        return Collections.unmodifiableSet(TOOLSET_OF.keySet());
    }
}
