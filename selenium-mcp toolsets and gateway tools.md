# selenium-mcp: toolsets and gateway tools

Dec 15, 2026 · Design note · @Volta

## Problem

selenium-mcp 1.0.28 lists all 123 tools in every `tools/list`. Clients that load every tool schema up front, such as GitHub Copilot in IntelliJ, then pay for those tools on every message, even when no browser is used.

- In the SWMS QE repo, a new Copilot chat that only says "hi" starts at about 91K tokens. selenium-mcp is estimated at 40–50K of that (not measured yet; see Acceptance criteria).
- Copilot Business bills these chats in credits that track tokens: 18.8 credits for "hi", 0.9 for a cached follow-up, and 32 for the turn after selenium-mcp was switched back on.
- Switching the server on or off mid-chat changes the tool list and invalidates the prompt cache, so the workaround of toggling it costs a full re-read each time.
- Claude Code already avoids this by deferring tool schemas until they are needed. Copilot in IntelliJ does not, so the fix has to be in the server.

## Goals and non-goals

The server should cost about 5K tokens per chat by default while every one of its 123 tools stays reachable.

**Goals**

- A small default set of about 25 tools that covers opening a browser, attaching a test, finding locators, waiting and the wait report.
- Every other tool still callable in the same chat, without restarting the server or changing client settings.
- A tool list that stays the same for the whole chat, so the client's prompt cache keeps working.
- No change for existing users unless they opt in.

**Non-goals**

- Renaming, merging or removing tools. Every current name keeps working.
- Shortening tool descriptions. That is worth doing separately, but it is a different change.

## Part 1: the --toolsets startup option

A startup option chooses which tools `tools/list` returns. It is read once at startup, so the list never changes during a chat.

- **Argument:** `--toolsets core,frames,alerts` (comma-separated), or `--toolsets all`. The environment variable `SELENIUM_MCP_TOOLSETS` sets the same thing when there is no argument.
- **Default:** `all` in 1.x, so existing users see no change. Consider `core` as the default in 2.0.
- **Registry:** each tool is registered with exactly one toolset tag. `tools/list` returns the tools whose tag is enabled, plus the gateway tools whenever the list is not `all`.
- **`tools/call`** still dispatches from the full registry. A client that calls a hidden tool by name directly gets it.
- **Unknown name:** an unknown toolset name fails at startup with the list of valid names, instead of silently exposing fewer tools.
- **Server instructions:** when the list is not `all`, append one sentence naming the enabled toolsets and pointing to `listTools`.

## Part 2: gateway tools

Three small tools let the model reach any hidden tool without the tool list changing, so the prompt cache survives.

| Tool | Arguments | Returns |
| --- | --- | --- |
| `listTools` | `toolset` (optional) | Each hidden tool's name, toolset and one-line description. With no argument, the toolset names and their counts. |
| `describeTool` | `name` | That tool's full description and input JSON schema, exactly as `tools/list` would show it. |
| `callTool` | `name`, `arguments` (object) | The tool's normal result, through the same code path as `tools/call`. |

The model's usual sequence is `listTools("frames")` → `describeTool("switchToFrameByNameOrId")` → `callTool(...)`. After that, the schema is in the chat history, so later calls need only `callTool`.

- **Argument checking:** the client cannot check `callTool` arguments against the real schema, so the server must. On a mismatch, return an error that includes the expected schema, so the model can retry in one step.
- **Auto-waits and the wait report:** `callTool` must go through the same pipeline as a direct call. Auto-waits, the covered-click retry and `getWaitReport` entries must record the real tool name, not `callTool`.
- **Unknown name:** return the closest names (edit distance) and the toolset to list.

## Toolset map

The 123 tools in 1.0.28 split into 13 toolsets. `core` holds the 22 tools a locator-and-wait session uses on almost every step; the other 101 tools sit in the remaining 12 toolsets.

| Toolset | Tools | Members |
| --- | --- | --- |
| `core` | 22 | getStatus, openBrowser, launchDebugBrowser, connectToBrowser, closeBrowser, listSessions, switchSession, navigate, getCurrentUrl, click, sendKeys, pressKey, getText, elementExists, getPageElementsFiltered, waitForVisible, waitForInvisible, waitForClickable, takeScreenshot, setAutoWait, getWaitReport, getWaitCodeSnippets |
| `navigation` | 15 | back, forward, refresh, getTitle, openNewTab, closeCurrentWindow, getWindowHandle, getWindowHandles, switchToWindow, getWindowSize, setWindowSize, setWindowPosition, maximizeWindow, minimizeWindow, fullscreenWindow |
| `inspect` | 15 | getAttribute, getCssValue, getTagName, getElementLocation, getElementSize, getElementsText, countElements, isClickable, isDisplayed, isEnabled, isSelected, getPageElements, getPageSource, getPageScripts, getPageStyles |
| `actions` | 12 | doubleClick, rightClick, hover, clickAndHold, releaseClick, dragAndDrop, dragAndDropByOffset, scrollBy, scrollIntoView, scrollToBottom, scrollToTop, uploadFile |
| `network` | 12 | startNetworkCapture, stopNetworkCapture, getNetworkLog, clearNetworkLog, blockRequests, clearBlockedRequests, mockResponse, clearMockResponses, setNetworkConditions, getNetworkConditions, clearNetworkConditions, setBasicAuthCredentials |
| `waits` | 12 | waitForPresent, waitForAttributeToBe, waitForElementCount, waitForJsCondition, waitForNumberOfWindowsToBe, waitForPageLoad, waitForTextPresent, waitForTitleContains, waitForUrlContains, waitForNetworkIdle, getPendingRequestCount, getAutoWait |
| `select` | 6 | selectByIndex, selectByValue, selectByVisibleText, deselectAllOptions, isMultipleSelect, getSelectedOptionsText |
| `scripts` | 6 | executeScript, addInitScript, removeInitScript, startConsoleCapture, getConsoleLogs, clearConsoleLogs |
| `http` | 6 | httpGet, httpPost, httpPut, httpPatch, httpDelete, httpRequest |
| `frames` | 5 | switchToFrame, switchToFrameByIndex, switchToFrameByNameOrId, switchToParentFrame, switchToDefaultContent |
| `alerts` | 5 | acceptAlert, dismissAlert, getAlertText, isAlertPresent, sendKeysToAlert |
| `cookies` | 5 | addCookie, getCookie, getAllCookies, deleteCookie, deleteAllCookies |
| `output` | 2 | printToPdf, takeElementScreenshot |

With `--toolsets core`, the client sees 25 tools: the 22 in `core` plus the 3 gateway tools. Pick the `core` members from real usage if you have it: `getWaitReport` logs or session transcripts showing which tools are called most.

## Later: enableToolset with tools/list\_changed

This is optional, and only worth building once a client proves it re-reads the tool list. It gives native schemas for a toolset that is used heavily in one chat.

- Add `enableToolset(name)`, and declare `tools: { listChanged: true }` in the server capabilities.
- On the call, add the toolset to the enabled set and send `notifications/tools/list_changed`. The client re-fetches `tools/list`.
- **Cost:** the tool list changes, so the next turn misses the prompt cache once. This makes the gateway the better default.
- **Client support:** VS Code Copilot and Claude Code handle `list_changed`. IntelliJ Copilot is unknown: test it before relying on it.

## Compatibility and rollout

Ship parts 1 and 2 together in 1.1.0, with `all` as the default, so no existing user is affected.

1. Measure the current `tools/list` size per tool (the baseline for the acceptance criteria).
2. Add the toolset tag to the registry, the `--toolsets` option and the environment variable.
3. Add `listTools`, `describeTool` and `callTool`, with server-side argument checking.
4. Update the README and the server instructions.
5. Release 1.1.0, then switch the SWMS repo to `--toolsets core` (next section).
6. After a few weeks of use, adjust the `core` members from what `callTool` is used for most.
7. Later and optional: `enableToolset` and a `core` default in 2.0.

## Consumer change in the SWMS repo

Once 1.1.0 is released, the SWMS QE repo (`swms-qe-phase2-ui`, branch `AGENTIC-AUTOMATION`) needs three small edits.

- `.mcp.json`: pin `@voltajeba/selenium-mcp@1.1.0` and add `--toolsets core` to its arguments. Then run `node .claude/scripts/sync-copilot.mjs` to regenerate `.vscode/mcp.json`.
- `skill-debug-browser`: add one line saying that tools outside `core` (frames, alerts, network and so on) are reached through `listTools`, `describeTool` and `callTool`.
- Team guidance: leave selenium-mcp switched on. It no longer needs toggling, and toggling mid-chat invalidates the prompt cache.

## Acceptance criteria and open questions

**Acceptance criteria**

- [ ] With `--toolsets core`, `tools/list` returns exactly 25 tools, and its JSON is at most 15% of the `all` baseline in characters.
- [ ] With no option, `tools/list` is byte-identical to 1.0.28.
- [ ] Every one of the 123 tools runs through `callTool` with the same result as a direct call. Add a test that walks the whole registry.
- [ ] `callTool` with bad arguments returns an error that contains the expected schema.
- [ ] `getWaitReport` shows the real tool names for steps run through `callTool`.
- [ ] In IntelliJ Copilot, a new SWMS chat saying "hi" costs noticeably fewer tokens and credits than before, measured with the same chat.

**Open questions**

- [ ] Should `core` be chosen from real usage data, and is there any to use?
- [ ] Does IntelliJ Copilot handle `notifications/tools/list_changed`? This decides whether `enableToolset` is worth building.
- [ ] Should `describeTool` accept several names in one call, to save a round trip when a task needs a whole toolset?
