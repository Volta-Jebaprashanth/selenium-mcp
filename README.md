# selenium-mcp

## The Java-based Selenium MCP server built for test automation engineers, with Playwright-MCP-style smart element discovery

[![CI](https://github.com/Volta-Jebaprashanth/selenium-mcp/actions/workflows/ci.yml/badge.svg)](https://github.com/Volta-Jebaprashanth/selenium-mcp/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/Volta-Jebaprashanth/selenium-mcp)](https://github.com/Volta-Jebaprashanth/selenium-mcp/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE.md)
[![Java 21+](https://img.shields.io/badge/Java-21%2B-orange.svg)](https://adoptium.net/)
[![PRs Welcome](https://img.shields.io/badge/PRs-welcome-brightgreen.svg)](CONTRIBUTING.md)
[![Website](https://img.shields.io/badge/docs-selenium--mcp.voltajeba.com-blue.svg)](https://selenium-mcp.voltajeba.com/)

**[📖 Full docs, interactive tool reference & quickstart →](https://selenium-mcp.voltajeba.com/)**

A [Model Context Protocol](https://modelcontextprotocol.io) server, built in Java with Spring Boot and Spring AI's MCP server starter, for **test automation engineers working in Java, Selenium, and REST Assured**. It lets AI coding assistants (Claude Code, Cursor, Claude Desktop, etc.) drive a real Chrome, Firefox, or Edge browser through Selenium WebDriver while you write and maintain your test suite — and, unlike every other Selenium MCP server, gives them a *structured* way to find elements instead of forcing them to parse raw HTML.

## The problem this solves

Every test automation engineer who's tried pairing an AI coding assistant with a Selenium suite hits the same wall: the assistant can't see the page, so it either dumps the entire raw HTML page source into its context just to find one element and guesses at a locator — hitting `element not unique, multiple matches found` — or you end up opening DevTools yourself and pasting the selector back into the chat. It's slow, it burns context, and it's flaky, and it turns "AI-assisted test automation" into you doing the automation part and the AI doing the typing.

[Playwright MCP](https://github.com/microsoft/playwright-mcp) solved this on the Node/Playwright side with structured accessibility-tree snapshots instead of raw DOM dumps. **`selenium-mcp` brings that same capability to the Java/Selenium/REST Assured test automation ecosystem — as far as we're aware, it's the only Selenium-based MCP server that does, and the only one built specifically for test automation engineers rather than general browser-automation agents.**

`PageSourceTools` gives an agent focused, JSON-shaped views of the page instead of raw markup — scripts only, styles only, and, most powerfully, `getPageElements`: given a locator it finds *every* matching element in one call and hands back the exact ancestor chain and sibling position (`div.container > form#login > input:nth-of-type(2)`) needed to write a locator that's unique on the first try, no more trial-and-error against the live page. See [Page inspection](#page-inspection-pagesourcetools--the-flagship-feature) below.

| | selenium-mcp | Other Selenium MCP servers | Playwright MCP |
| --- | --- | --- | --- |
| Language / stack | Java (Spring Boot) | mostly Node.js / Python | Node.js |
| Browser engine | Selenium WebDriver (Chrome, Firefox, Edge) | Selenium WebDriver | Playwright (Chromium, Firefox, WebKit) |
| Structured element discovery (no raw HTML dump) | ✅ filtered queries with ancestor/sibling context | ❌ raw `getPageSource` only | ✅ accessibility-tree snapshot |
| CDP network capture, mocking, blocking, console logs | ✅ | rare | ✅ |
| Standalone REST/API testing tools | ✅ | ❌ | ❌ |

## What it does

Beyond element discovery, it's a full Selenium automation surface for writing and maintaining a real test suite: open a browser, navigate, read the page source, click elements, type into fields — all via standard Selenium locators (`id`, `name`, `css`, `xpath`, `className`, `linkText`, `partialLinkText`, `tagName`), or simply by the text on screen (`text`, `partialText`) or a label (`label`).

It also exposes Selenium 4's Chrome DevTools Protocol (CDP) capabilities — passive network capture, request mocking/blocking, simulated network conditions, and browser console log capture, useful for diagnosing flaky waits — plus a standalone REST client for API automation, so a test automation engineer can get AI help combining REST Assured-style API checks with Selenium UI flows in one test, in one workflow. See [Network capture, mocking & console logs](#network-capture-mocking--console-logs-networktools--chromeedge-only) and [REST API automation](#rest-api-automation-apitools) below.

## Quick start (no Java install needed)

Paste this into your MCP client's config. The npm package bundles its own Java runtime, so all you need is [Node.js](https://nodejs.org) (for `npx`) and a browser.

[![Install in VS Code](https://img.shields.io/badge/VS_Code-Install_selenium--mcp-0098FF?logo=visualstudiocode&logoColor=white)](https://insiders.vscode.dev/redirect/mcp/install?name=selenium-mcp&config=%7B%22command%22%3A%22npx%22%2C%22args%22%3A%5B%22-y%22%2C%22%40voltajeba%2Fselenium-mcp%22%5D%7D)
[![Add to Cursor](https://img.shields.io/badge/Cursor-Add_selenium--mcp-000000?logo=cursor&logoColor=white)](https://cursor.com/en/install-mcp?name=selenium-mcp&config=eyJjb21tYW5kIjoibnB4IiwiYXJncyI6WyIteSIsIkB2b2x0YWplYmEvc2VsZW5pdW0tbWNwIl19)

**Claude Code** (`.mcp.json`), **Cursor**, **Claude Desktop** — macOS / Linux:

```json
{
  "mcpServers": {
    "selenium-mcp": {
      "command": "npx",
      "args": ["-y", "@voltajeba/selenium-mcp"]
    }
  }
}
```

Windows (Claude Code needs `npx` wrapped in `cmd /c` there):

```json
{
  "mcpServers": {
    "selenium-mcp": {
      "command": "cmd",
      "args": ["/c", "npx", "-y", "@voltajeba/selenium-mcp"]
    }
  }
}
```

**VS Code** (`.vscode/mcp.json`) — note VS Code's top-level key is `servers`:

```json
{
  "servers": {
    "selenium-mcp": {
      "command": "npx",
      "args": ["-y", "@voltajeba/selenium-mcp"]
    }
  }
}
```

Or, for Claude Code, from a terminal: `claude mcp add selenium-mcp -- npx -y @voltajeba/selenium-mcp`

The first start downloads about 90 MB (the Java runtime for your OS plus the server). If your client times out on that first start, restart the server once — or pre-download it with `npx -y @voltajeba/selenium-mcp --version`. Supported platforms: Windows x64, Linux x64 (glibc), macOS Intel, macOS Apple Silicon. Logs go to `~/.selenium-mcp/mcp-server.log`. Any extra arguments (e.g. [`--selenium.mcp.exclude-tool-groups=...`](#loading-fewer-tools)) are passed through to the server.

`@voltajeba/selenium-mcp` was previously published as `@xpathy/selenium-mcp`. That name still works and is released alongside it, so existing configs need no change.

Prefer running the jar on your own Java? Read on.

## Prerequisites

For running the jar directly or building from source:

- Java 21+ (`JAVA_HOME` pointing at a JDK 21 install)
- Maven 3.9+ (building from source only)
- Chrome, Firefox, or Edge installed locally (drivers are fetched automatically by [WebDriverManager](https://github.com/bonigarcia/webdrivermanager) on first use). Network capture/mocking/blocking and console log capture require Chrome or Edge — they're backed by the Chrome DevTools Protocol, which Firefox doesn't expose.

## Get the jar

Every push to `main` builds and publishes a new [GitHub Release](https://github.com/Volta-Jebaprashanth/selenium-mcp/releases) with the jar attached — no need to build from source. Grab the latest one directly:

**[⬇ Download selenium-mcp.jar (latest release)](https://github.com/Volta-Jebaprashanth/selenium-mcp/releases/latest/download/selenium-mcp.jar)**

Or build it yourself:

```bash
mvn clean package
```

## Run

The server communicates over stdio, so it's meant to be launched by an MCP client rather than run standalone in a terminal.

```bash
java -jar selenium-mcp.jar
```

### Registering with an MCP client

Download the jar (see [Get the jar](#get-the-jar) above), then point your MCP client at it — adjust the path to wherever you saved it:

```json
{
  "mcpServers": {
    "selenium-mcp": {
      "command": "java",
      "args": ["-jar", "/absolute/path/to/selenium-mcp.jar"]
    }
  }
}
```

### Loading fewer tools

Every tool's schema costs the client tokens, and some clients (GitHub Copilot in IntelliJ, for one) load every schema into every chat, even one that never opens a browser. There are two ways to cut that down.

#### Toolsets: list fewer tools, keep all of them

`--toolsets` chooses which tools `tools/list` returns. The other tools stay available in the same chat through three gateway tools, so the agent can still switch into a frame or answer an alert. The tool list is fixed at startup and never changes during a chat, so the client's prompt cache keeps working.

```json
"args": ["-y", "@voltajeba/selenium-mcp", "--toolsets", "core"]
```

With `core`, the client sees 26 tools instead of 124, at under 15% of the full list's size (about 3.7K tokens instead of 24K): the 23 tools a locator-and-wait session uses on almost every step, plus the gateway:

| Gateway tool | Does |
| --- | --- |
| `listTools(toolset?)` | Without a toolset: the toolsets, what each covers and their tool counts. With one: its tools, one line each (`all` lists every tool not in the tool list). |
| `describeTool(name)` | A tool's full description and input schema, exactly as `tools/list` shows it with `all`. Takes several comma-separated names. |
| `callTool(name, arguments)` | Runs the tool, with the same result as a direct call. Its auto-waits and wait report entries are the real tool's. Arguments are checked against the tool's schema, and a mismatch returns the expected schema. |

A typical sequence is `listTools("frames")` → `describeTool("switchToFrameByNameOrId")` → `callTool("switchToFrameByNameOrId", {"nameOrId": "editor"})`. A client that calls a hidden tool by name directly also gets it.

| Toolset | Tools |
| --- | --- |
| `core` (23) | getStatus, openBrowser, launchDebugBrowser, connectToBrowser, closeBrowser, listSessions, switchSession, navigate, getCurrentUrl, click, sendKeys, pressKey, getText, elementExists, getPageOutline, getPageElements, waitForVisible, waitForInvisible, waitForClickable, takeScreenshot, setAutoWait, getWaitReport, getWaitCodeSnippets |
| `navigation` (15) | back, forward, refresh, getTitle, openNewTab, closeCurrentWindow, getWindowHandle, getWindowHandles, switchToWindow, getWindowSize, setWindowSize, setWindowPosition, maximizeWindow, minimizeWindow, fullscreenWindow |
| `inspect` (14) | getAttribute, getCssValue, getTagName, getElementLocation, getElementSize, getElementsText, countElements, isClickable, isDisplayed, isEnabled, isSelected, getPageSource, getPageScripts, getPageStyles |
| `actions` (12) | doubleClick, rightClick, hover, clickAndHold, releaseClick, dragAndDrop, dragAndDropByOffset, scrollBy, scrollIntoView, scrollToBottom, scrollToTop, uploadFile |
| `network` (13) | startNetworkCapture, stopNetworkCapture, getNetworkLog, getNetworkEntry, clearNetworkLog, blockRequests, clearBlockedRequests, mockResponse, clearMockResponses, setNetworkConditions, getNetworkConditions, clearNetworkConditions, setBasicAuthCredentials |
| `waits` (12) | waitForPresent, waitForAttributeToBe, waitForElementCount, waitForJsCondition, waitForNumberOfWindowsToBe, waitForPageLoad, waitForTextPresent, waitForTitleContains, waitForUrlContains, waitForNetworkIdle, getPendingRequestCount, getAutoWait |
| `select` (6) | selectByIndex, selectByValue, selectByVisibleText, deselectAllOptions, isMultipleSelect, getSelectedOptionsText |
| `scripts` (6) | executeScript, addInitScript, removeInitScript, startConsoleCapture, getConsoleLogs, clearConsoleLogs |
| `http` (6) | httpGet, httpPost, httpPut, httpPatch, httpDelete, httpRequest |
| `frames` (5) | switchToFrame, switchToFrameByIndex, switchToFrameByNameOrId, switchToParentFrame, switchToDefaultContent |
| `alerts` (5) | acceptAlert, dismissAlert, getAlertText, isAlertPresent, sendKeysToAlert |
| `cookies` (5) | addCookie, getCookie, getAllCookies, deleteCookie, deleteAllCookies |
| `output` (2) | printToPdf, takeElementScreenshot |

- Give several toolsets comma-separated, e.g. `--toolsets core,frames,alerts`; `--toolsets=core` works too.
- The `SELENIUM_MCP_TOOLSETS` environment variable sets the same thing when there is no argument.
- The default is `all`: every tool is listed, there are no gateway tools, and the tool list is the same as before toolsets existed.
- An unknown toolset name stops the server at startup, and the log lists the valid names.
- When the list is not `all`, listed tools are sent in a compact form:
  - Each tool keeps the first sentence of its description.
  - Parameter descriptions are shortened.
  - Annotations that only restate MCP defaults, titles equal to the name, `$schema` and integer `format`s are dropped.
  - Parameter names, types, enums and required parameters are unchanged, and `describeTool` gives the full text.
- When the list is not `all`, the server instructions also gain one sentence naming the listed toolsets and pointing the agent to `listTools` and `describeTool`.
- Leave the server switched on rather than toggling it mid-chat. Changing the tool list invalidates the client's prompt cache.

#### Tool groups: remove tools from the server

Tool classes are grouped, and groups you don't need can be switched off with a launch argument. Unlike toolsets, a group that is switched off is gone from the server: `callTool` can't reach it either. `BrowserTools` (lifecycle, navigation, click, sendKeys) is always on.

Groups: `actions`, `alerts`, `api`, `cookies`, `elements`, `files`, `frames`, `network`, `page-source`, `screenshots`, `script`, `select`, `system`, `wait`, `window`.

```json
"args": ["-jar", "/absolute/path/to/selenium-mcp.jar", "--selenium.mcp.exclude-tool-groups=api,network,cookies,alerts,select,files"]
```

Or allow-list instead: `--selenium.mcp.tool-groups=elements,page-source,wait,script,screenshots`. The exclude example above takes the server from 124 tools to 82.

### Running several browsers

One server can drive several browsers at once, e.g. an admin and a customer logged in side by side, or several debug browsers that tests failed in. Each browser is a named **session** with its own cookies, network mocks and console log. Every tool acts on the **active** session, so tool signatures stay the same:

1. The first `openBrowser`/`connectToBrowser`/`launchDebugBrowser` creates the session `default`.
2. To open another alongside it, pass a `session` name, e.g. `openBrowser(session: "admin")`. The new session becomes active. An unnamed open while a browser is already open is refused rather than silently reusing or adding a browser.
3. `switchSession` changes the active session; `listSessions` shows them all.
4. `closeBrowser` closes the active session (or `session: "<name>"`, or `all: true`), and the most recently opened remaining session becomes active.

While more than one session is open, navigation, `click`, `sendKeys`, `getTitle` and `getCurrentUrl` results are prefixed with the session name, e.g. `[admin] Navigated to ...`. Tool calls still run one at a time. At most 5 sessions can be open; raise that with `--selenium.mcp.max-sessions=<n>`. All sessions are closed when the server shuts down. A session whose browser was closed by hand or crashed is dropped the next time `openBrowser`, `listSessions` or `switchSession` runs; until then, tools on it answer that the browser is no longer reachable.

### Wait strategy for generated tests

This server is for generating Selenium tests, so by default a session behaves like plain Selenium: no implicit wait, and nothing waited for after an action. A step that only passes because the server quietly waited would fail in the generated test. Instead, you set the session's wait strategy to match the framework you are generating for, and the server tells the agent exactly which waits the test needs and where.

1. **Set the strategy** when opening the browser (`openBrowser`/`connectToBrowser`/`launchDebugBrowser` take `implicitWaitSeconds`, `networkIdleMillis`, `animationIdleMillis`) or at any point with `setAutoWait`. That tool also takes timeouts and `ignoreUrls`, for background requests such as analytics or long polling.
   - **Recommended for almost every app: `networkIdleMillis=500` and `animationIdleMillis=300`.** These don't hide anything from the generated test: every wait they make is reported as one the test needs. Without them, requests and animations an action sets off go unseen, and the test misses waits that only matter on a slow CI run. The server recommends them to the agent on connect, when a browser opens without them, and when a step fails the way a missing wait makes it fail.
   - `implicitWaitSeconds` is Selenium's own `implicitlyWait`, with the same semantics: a lookup that finds nothing, including `elementExists` and `countElements`, waits the full timeout first.
   - `networkIdleMillis` makes every action wait afterwards until no fetch/XHR request has been in flight for that long.
   - `animationIdleMillis` then waits until no CSS transition/animation or Web Animation has run for that long. Ignored, since a test never has to wait for them: animations that repeat forever (spinners), animations over in under 150 ms, and transitions that only change colours, shadows or outlines (`color`, `background-color`, `border-*-color`, `outline-*`, `box-shadow`, `text-shadow`, `text-decoration-color`, `caret-color`, `fill`, `stroke`), such as focus rings and hover styles. Fades and slides (`opacity`, `transform`, sizes, positions) still count.
   - Timing out is not an error: the action already happened, and the result says what was still busy. A network timeout names up to 5 requests still in flight (path only, plus host for another origin, never the query string), gives a ready `ignoreUrls` value in case they are background requests, and doesn't prescribe `Waits.networkIdle` for that step, which would time out in the test too. It suggests a longer explicit wait for the next step's element instead. The `Waits` helper's `TimeoutException` names the requests still in flight in the same way.
2. **Each action reports what it set off.** Navigation, clicks, typing, selects, mouse and key actions, uploads and alert answers all do. The report covers any request or animation the action started, however fast it finished, since a request that takes 40 ms locally can take seconds in CI. It also names the wait the generated test needs at that step:

   ```text
   Clicked element located by id=save
   [java] driver.findElement(By.id("save")).click(); Waits.networkIdle(driver);
   [auto-wait] This step set off 1 request(s). Waited 820ms for network idle. In the generated test, follow this step with: Waits.networkIdle(driver);
   ```

   A click whose target was covered when it was attempted (by an overlay or spinner) is reported too, whatever the strategy, because `click` retrying through `waitIfCoveredSeconds` is a wait the test has to make as well.

   The `[java]` line is the Selenium Java for the step, followed by the same wait the `[auto-wait]` note gives, so the agent can paste it rather than translate the tool call. A covered click finds its target with `Waits.clickable(driver, ...)`; a step whose network wait timed out gets no network wait, only a comment to wait for the next step's element. The locator is the step's own for `id`, `name`, `css`, `xpath`, `className`, `linkText`, `partialLinkText` and `tagName`. For `text`, `partialText` and `label` (whose XPath is too long to paste) and for `index`/`visibleOnly` (which would be a fragile `findElements(...).get(n)`), the server suggests a short `By` for the element, as `getPageElements` does, and uses it only if the element is its first match; otherwise the line says there is no short locator rather than print a long or wrong one. Typed text is never echoed: `sendKeys` prints `sendKeys(<text>)`, since the field may hold a password or a token.
   **Toasts and alerts are reported too, whatever the strategy.** A "Saved successfully" toast is often what a test should assert, and it is usually gone before anyone looks for it. A page script watches for elements matching `[role=alert]`, `[role=status]`, `[aria-live]`, `.toast`, `.alert`, `.snackbar`, `.notification` or `.Toastify__toast` that are shown with text, whether they're added or an existing one is made visible, directly, through a wrapper around it, or by a CSS transition. Each action's result names the ones that appeared while the step ran, or after the previous step returned, with when they appeared and whether they were still shown. It also gives the wait that checks for one:

   ```text
   [feedback] During this step the page showed div.Toastify__toast "Saved Successfully" (420ms in, gone after 300ms). To check it, right after the step that caused it: new WebDriverWait(driver, Duration.ofSeconds(5)).until(ExpectedConditions.textToBePresentInElementLocated(By.cssSelector(".Toastify__toast"), "Saved Successfully")); It is transient (shown only 300ms), so make a lasting result (the saved row, a now-disabled field) the main assertion.
   ```

   **A toast on top of a control is reported with that control.** If the message is still shown when the step ends, or when the next action starts, the result names the visible controls whose centre is under it (up to 5), with their `By`:

   ```text
   div.Toastify__toast covers By.cssSelector(".modal.show #close-button"). A test gets there sooner than this session, and a click while it is covered can fail with ElementClickInterceptedException, so before clicking it: Waits.clickable(driver, By.cssSelector(".modal.show #close-button"));
   ```

   `getWaitReport` lists it under the step that showed the toast, even if the toast had gone by the time the session clicked there. Disabled controls, and those behind an open dialog, are left out, as is a toast that lets clicks through (`pointer-events: none`).

   **Loading indicators are not something to assert.** A spinner (`.spinner`, `.loading`, `[aria-busy=true]` and similar) or a message that says only "Loading..." or "Please wait" can be gone before a test starts waiting for it. The first one in a session comes with the advice to wait for the step's outcome, and for the indicator to go (`invisibilityOfElementLocated`) where it can be in the way. After that, one that comes and goes within a step isn't mentioned. One that is still shown when the step ends, or that starts after the previous step returned, still is. A toast shown alongside it keeps its own advice.

   With no network wait, a step returns before the response that shows its toast, so the toast turns up in the *next* action's result, as `After step 4 (click By.id: save) returned, ... - that step's feedback, not this one's`. That keeps the agent from attaching it to the wrong step. Turning on `networkIdleMillis` brings it into the step that caused it. This is reporting only: the script isn't part of the `Waits` helper and makes no step wait. No script runs while a JavaScript alert is open, since the browser would dismiss the alert. On Chrome/Edge the script runs from the start of every page load. On other browsers it is installed before the next action, so it misses messages shown during a load.

   **URL changes are reported too, whatever the strategy.** The server reads the URL before each action and again once the step (and any wait after it) is done. When it changed, the result says where to and gives the condition that waits for it, which doubles as a check that the step landed on the right page:

   ```text
   [url] URL changed to https://app.example.com/index.html#/app/home. To wait for it, or check it, in the test: new WebDriverWait(driver, Duration.ofSeconds(10)).until(ExpectedConditions.urlContains("#/app/home"));
   ```

   The condition uses the shortest part of the new URL that the old one didn't contain: the fragment for a hash route, the path (with the host, for another origin) otherwise, and `urlToBe` with the whole URL when the old URL already contained that part. The query string is never shown, since it can hold typed text or tokens; a step that changed only the query string says so without the value. `navigate` says nothing when the page ends on the URL it asked for, and names the URL when it was redirected. With no network wait, a route that changes only after a response hasn't changed yet when the step returns. As with toasts, it turns up in the *next* action's result, also if that action fails, as `After step 4 (click By.id: login) returned, the URL changed to ... - that step's effect, not this one's`, with the same condition. The two URLs are compared only within one window, so switching tabs is not reported as a URL change, and an `executeScript` starts the comparison afresh. The URL isn't read while a JavaScript alert is open, since that would dismiss the alert.
   **Fields the page fills in are reported too, whatever the strategy.** An app may generate a number once another field loses focus, or set one field from another. A test that uses such a value has to wait for it. The server compares the visible text fields and selects before and after each action, and names the ones the action didn't target:

   ```text
   [fields] During this step the page itself filled in By.id("batchNo") (was empty, now "C104312"). If the test needs the value of By.id("batchNo"), wait for it after the step that caused it: new WebDriverWait(driver, Duration.ofSeconds(10)).until(ExpectedConditions.attributeToBeNotEmpty(driver.findElement(By.id("batchNo")), "value")); Don't hard-code a generated value, which differs on the next run: read it with getDomProperty("value").
   ```

   Up to 5 fields are listed. As with toasts, a field filled after the step returned turns up in the next action's result, put down to the step before. Password fields are never reported. The value is left out when the field looks sensitive by its id, name, label or `autocomplete` (token, card number, one-time code) or repeats a password. Checkboxes, radio buttons, and fields that only just became visible are not compared, and a page load, a frame switch or an `executeScript` starts the comparison afresh.
   **An alert that opens while a step settles stays open.** Every check of the page is a script, and the browser dismisses an open JavaScript alert when a script runs. The session therefore asks the driver for an alert before each check, and stops waiting when there is one. The result says so and gives `ExpectedConditions.alertIsPresent()` as the wait after that step, not a `Waits` call, which would fail in the test while the alert is open. An alert can still open in the few milliseconds between the two; the result then says that it was dismissed.
3. **Failures caused by a missing wait get a hint.** These are no-such-element, click-intercepted, not-interactable and stale-element failures. The hint says what the generated test needs before that step. A failed step reports toasts and alerts as well, since a toast is often what covered the target.
4. **Before writing the test**, `getWaitReport` lists the steps that need a wait and which one. That includes requests that started only after a step had returned, such as search-as-you-type sending its query once typing pauses: `Waits.networkIdle` can miss those, so the report names them and says to wait for their result. The session doesn't wait longer to catch them. It asks the page tracker when the next action starts or the report is built, and counts requests that started within 5 seconds of the step. After a page load in between there is nothing to compare, so nothing is reported. The report also lists steps that left a toast on top of a control, and steps after which the page itself changed a field. `closeBrowser` prints the report too, since closing discards it. If `getWaitReport` already returned the same report, it only says the report is unchanged. `getWaitCodeSnippets` returns:
   - usage rules: conditions not sleeps, waits only where the report says, no mixing of implicit and explicit waits, reusing the project's own wait utilities;
   - the setup lines for right after creating the driver;
   - a `Waits` helper class (`clickable`, `networkIdle`, `animationsIdle`, `afterAction`), for Java 11+ and Selenium 4. It is saved as `Waits.java` in the output folder (`.selenium-mcp/` by default, see [Whole-page results go to a file](#whole-page-results-go-to-a-file)) and the result gives its path, since at about 13,000 characters it would otherwise be the largest thing in the chat. The file starts with a comment where the package line goes, and each call rewrites it for the active session's strategy. With `--selenium.mcp.page-output=inline`, or if the folder can't be written, the class comes in the result instead.

The helper runs the same page scripts the server runs: the fetch/XHR and animation tracker, and the covered-element check. A step that settled in the session therefore settles in the test by the same rule. On Chrome/Edge the tracker is registered to run from the start of every page load. On other browsers it is installed once a page has loaded, so requests made during the load aren't seen, and the results say so.

The server's instructions, sent to the client on connect, tell the agent about this workflow. Most clients put them in the agent's system prompt.

## Available tools

For the full searchable tool surface (124 tools across 16 categories) with parameters and examples, see the [MCP Tools Reference](https://selenium-mcp.voltajeba.com/docs/tools) on the docs site. Summary by category below.

Locator strategies accepted throughout: `id`, `name`, `css`/`cssSelector`, `xpath`, `className`/`class`, `linkText`, `partialLinkText`, `tagName`/`tag`, `text`, `partialText`, `label`.

`text` matches an element by its visible text (whitespace-normalized), e.g. `locatorType=text, locatorValue=Create Put` instead of `//button[normalize-space()='Create Put']`; `partialText` matches text that contains the value. The innermost element holding the text matches, promoted to its button/link-like ancestor if it has one, so `<button><span>Create Put</span></button>` resolves to the button. Submit/button `<input>`s match on their `value`.

`label` matches what has no text of its own, exactly and whitespace-normalized: a field by its `<label>` text (through `for`, or a label wrapping the field), and any element by its `aria-label`, `title`, `alt` or `placeholder`. For example, `locatorType=label, locatorValue=Add New` finds `<img title="Add New" role="presentation">`, an icon that has neither text nor an accessible role. It is one plain XPath 1.0 expression, so a test can use the same expression; `getPageElements` gives a shorter `By` for each match.

Every tool that acts on one element also takes optional `index` (zero-based, which match to use when the locator matches several elements) and `visibleOnly` (ignore hidden matches, applied before `index`). Tools that act on every match (`elementExists`, `countElements`, `getElementsText`, `waitForElementCount`) take `visibleOnly` only.

When such a locator matches more than one element, the step still acts on the one Selenium would (the first, or the one `index`/`visibleOnly` picks), but the result explains the duplicates in a `[matches]` note. On failure it lists each match's state (hidden, disabled, offscreen, covered and by what, inside or behind the open dialog), says which one the step used, and how to reach the likely target, e.g. `id=jobCode matches 2 elements (an id should be unique); this step used #0. #0: covered by div#batch.modal.fade.show, behind the open dialog div#batch.modal.fade.show; #1: clickable, inside the open dialog. In the test, By.id: jobCode finds #0. To reach #1, use By.cssSelector("#batch #jobCode"), which matches only it; in this session, pass index=1.` The locator is found the same way as `getPageElements`' `by`; when none finds only that element, the note says to use one that does, without naming it. On success the note appears only for an `id` locator (ids are meant to be unique), or when the match used was hidden or covered, and never when `index` was passed. Matches are checked in one script, without scrolling the page; actions check them before acting, queries and waits after.

`click` retries for up to `waitIfCoveredSeconds` (default 5) while another element, such as a loading overlay, intercepts the click. When the target was covered, the result says so, because the generated test has to wait for it too (see [Wait strategy for generated tests](#wait-strategy-for-generated-tests)).

Errors come back as the driver's one-line message (e.g. `Script error: javascript error: Cannot read properties of undefined (reading 'click')`), without Selenium's build/system/capabilities/session diagnostics.

### Browser lifecycle & navigation (`BrowserTools`)

| Tool | Description |
| --- | --- |
| `openBrowser` | Opens a browser window (`chrome`, `firefox`, or `edge`; defaults to `chrome`), with optional `headless`, `incognito`, `windowSize` (e.g. `1920x1080`), `userAgent`, and the wait strategy (`implicitWaitSeconds`, `networkIdleMillis`, `animationIdleMillis`; see [Wait strategy for generated tests](#wait-strategy-for-generated-tests)). The result gives the browser's version, e.g. `chrome 143.0.7499.41 browser opened.` Reuses an already-open browser, unless a new `session` name is given (see [Running several browsers](#running-several-browsers)). |
| `connectToBrowser` | Connects to a Chrome/Edge that is already running with remote debugging (`--remote-debugging-port=<port>` plus a separate `--user-data-dir`), via `debuggerAddress` (defaults to `127.0.0.1:9222`). Takes an optional `session` name. |
| `launchDebugBrowser` | Launches Chrome/Edge with remote debugging on `port` (default `9222`) and connects to it. The browser keeps running after `closeBrowser`, so test code can attach to the same browser with `ChromeOptions.setExperimentalOption("debuggerAddress", "127.0.0.1:9222")`. Useful for letting an agent inspect the live page where a test failed. If something is already listening on the port, connects to it instead. Takes an optional `session` name; without a `port`, a second debug browser gets the next free one (`9223`, ...). |
| `closeBrowser` | Closes the active browser session and releases the driver, or the one named by `session`, or every session with `all`. A browser connected via `connectToBrowser`/`launchDebugBrowser` is only disconnected and keeps running. |
| `listSessions` | Lists the open browser sessions (name, browser, attached address, current URL, wait strategy) and marks the active one. |
| `switchSession` | Makes another open session the active one, so all tools act on its browser. |
| `navigate` | Navigates the open browser to a URL. |
| `back` / `forward` / `refresh` | Browser history navigation. |
| `getCurrentUrl` | Returns the URL of the current page. |
| `getTitle` | Returns the title of the current page. |
| `getPageSource` | Saves the full HTML of the current page to a file and returns its path (see [Whole-page results go to a file](#whole-page-results-go-to-a-file)). |
| `click` | Clicks an element, located by strategy and value. |
| `sendKeys` | Types text into an element, with an option to clear existing content first. |

### Page inspection (`PageSourceTools`) — the flagship feature

Token-efficient, JSON-shaped alternatives to the raw HTML from `getPageSource` — read only what you actually need instead of parsing the whole page, and never guess at a locator again. This is the capability described in [The problem this solves](#the-problem-this-solves) above, and what sets `selenium-mcp` apart from other Selenium MCP servers.

| Tool | Description |
| --- | --- |
| `getPageScripts` | Every `<script>` on the page as a JSON array, saved to a file — `src` for external scripts, `content` for inline ones (truncated over 10,000 characters). No markup, no styles, no noise. |
| `getPageStyles` | Every stylesheet as a JSON array, saved to a file — `href` for external `<link rel="stylesheet">`s, `content` for inline `<style>` tags (same truncation). |
| `getPageElements` | **The tool for finding locators.** Given a locator, finds *every* matching element (not just the first) and returns each as JSON — tag, notable attributes and its own text, with `<script>`/`<style>`/comments left out. With no locator, returns the whole page as a tree from `<body>` instead (depth-capped via `maxDepth`, default 20). Three optional context toggles for matches: `includeAncestors` — the parent chain up to `<html>`, with `siblingIndex`/`siblingCount` on every node so you can build a locator that's actually unique (e.g. `div.container > form#login > input:nth-of-type(2)`) instead of hitting "multiple elements found"; `includeSiblings` — the other children of the same parent, e.g. a `<label>` right next to an `<input>`; `includeDescendants` — expand a match's own children, for when the locator targets a container rather than a leaf. In a tree, interactive elements (links, buttons, form fields, ARIA buttons, anything with `onclick`/`tabindex`) get the `visible`/`enabled`/`clickable` flags. So do icons that a script handler makes clickable without any of those, such as a React `onClick` on an `<img>`: a named `<img>`/`<svg>` (id, title, alt or aria-label) or an `<i>`/`<span>` with a title or aria-label, showing a pointer cursor and not inside an interactive element. They are marked `pointerIcon: true`, since a pointer cursor suggests a click handler but doesn't prove one. Results are capped (`limit`, default 50) and the response always reports `totalMatches`/`returnedMatches`/`truncated`. `visibleOnly=true` drops hidden matches before the limit is applied and adds `visibleMatches`, so a menu's hidden dropdown items don't crowd out the visible ones while `totalMatches` still shows the locator isn't unique. It uses the `visible` flag below (non-zero size, not `visibility: hidden`, not `opacity: 0`), which can differ from Selenium's `isDisplayed` behind the action tools' `visibleOnly`: an `<option>` in a closed `<select>`, for example, is not visible here but is displayed to Selenium. Long attribute values are shortened: a `data:` URL such as an inline icon's base64 `src` becomes `data:image/png;base64,...(6022 chars)`, and other values over 200 characters are cut with the count of characters left out. `id`, `name`, `type`, `role`, `for` and `data-testid` are never cut. While a modal or dialog is open (`.modal.show`, `[role=dialog]`, `[role=alertdialog]`, `[aria-modal=true]`, `<dialog open>`; the topmost visible one), the response names it in `openModal`, and each match and interactive element gets `inModal: true` or `behindModal: true` — so a repeated id such as a search panel's `#jobCode` behind a popup's `#jobCode` shows up at once, and the locator can be scoped to the dialog (`.modal.show #jobCode`). A match also gets `by`, a Selenium Java locator to paste into the test, such as `By.id("prefix")`, `By.cssSelector("img[title='Add New']")` or `By.xpath("//a[normalize-space()='Supervisor']")`. Candidates are tried in this order: its `id`, the id with its tag (`input#batchNumber`, for an id that other kinds of element repeat), `name` and `data-testid`, a short CSS selector (tag plus `aria-label`/`title`/`alt`/`placeholder`, or up to two stable classes), then an XPath on its text. A container's text is its children's run together and breaks when any of them changes, so it isn't used: a table row is found by one button, link or cell in it (`By.xpath("//tr[.//button[normalize-space()='C104312']]")`), and a container with nothing else to go by gets no `by`. The first one that finds only this element wins. If none does, each candidate is scoped to the nearest ancestor with a unique id and to the open dialog (`By.cssSelector("#batch #batchNumber")`). If still none does, the response gives the candidate with the fewest matches, plus `byMatches` (how many elements it finds) and `byIndex` (this element's position, to pass as `index`). Ids and classes that look generated (`css-1x2y3z`, `:r1:`, `field_1700123456`) and state classes (`active`, `show`) are never used. |
| `getPageOutline` | **A first look at a page or popup.** One line per visible interactive element, each with the `By` to use in the test, indented under the landmarks, forms, fieldsets, tables, menus and dialogs that hold them and the headings above them. Each line reads `kind "name" [= "value"] By [(N matches, index=i)] [flags]`. The name comes from the `aria-label`, `<label>`, placeholder, text, `alt` or `title`, and the `By` is the one `getPageElements` suggests. Flags are `disabled`, `readonly`, `checked`, `selected`, `expanded`/`collapsed`, `filled` (a password, never shown), `offscreen`, `covered by <element>` and `behind dialog`. Icons a test clicks but an accessibility snapshot drops count as interactive: an `<img>`/`<svg>` with an id, title, alt or aria-label, and a pointer-cursor `<i>`/`<span>` with a title. Hidden elements are left out and counted. While a dialog is open, only the dialog is outlined, with a count of what is behind it (`locatorType=tagName, locatorValue=body` lists the whole page). With a locator, the first match is outlined. `limit` (default 200) caps the elements listed, and the rest are counted. Iframe contents need `switchToFrame` first, and shadow DOM is not entered. In the `core` toolset. |

`getPageElements` example: `locatorType=xpath`, `locatorValue=//input`, `includeAncestors=true` returns one entry per `<input>` on the page, each annotated with exactly the ancestor path and sibling position needed to disambiguate it from every other `<input>`.

`getPageOutline` on a page with a search form:

```text
Outline of the page: 5 elements, each with a By for the test. 1 hidden one left out.

nav.navbar:
  link "Labor" By.xpath("//a[normalize-space()='Labor']")
main:
  h2 "Current Batches"
  img "Add Button" By.id("addNew")
  form#search "Find batch":
    input "Batch number" = "123" By.id("batchNo")
    select "Status" = "A - ACTIVE" By.id("status")
    button "Search" By.cssSelector("button.btn") [disabled]
```

#### Whole-page results go to a file

`getPageSource`, `getPageScripts` and `getPageStyles` save their result to a file and return only its path, size and the page it came from. A whole page can run to hundreds of kilobytes, and anything a tool returns stays in the chat and is sent again on every later turn; an agent with file tools (Claude Code, Copilot agent mode and so on) searches the file for the part it needs instead.

`getPageElements` and `getPageOutline` answer directly up to 20,000 characters (about 5,000 tokens; change with `--selenium.mcp.inline-limit=<n>`), which a locator usually keeps it under. A larger result — the whole page of most real apps, or `//div` with descendants — goes to a file too, and the reply gives its path, `totalMatches`/`returnedMatches`/`truncated`, and how to narrow the query.

- Files go to `.selenium-mcp/` in the server's working directory (usually the project the MCP client opened), which gets a `.gitignore` ignoring everything in it. If that folder can't be created, they go to `selenium-mcp/` in the temp directory. Choose the folder with `--selenium.mcp.output-dir=<path>`.
- JSON is pretty-printed and HTML gets one tag per line, so a search hit is one element rather than the whole page.
- Files are snapshots and aren't deleted by the server; delete the folder whenever you like. The one exception to the timestamped names is `getWaitCodeSnippets`' `Waits.java`: a Java file has to be named after its class, so each call overwrites it.
- For a client that can't read files on the machine running the server, `--selenium.mcp.page-output=inline` returns results in the tool result as before.

### Element queries (`ElementQueryTools`) — read-only

| Tool | Description |
| --- | --- |
| `getText` | Visible text of an element. |
| `getAttribute` | Value of an HTML attribute/DOM property. |
| `getCssValue` | Computed CSS property value. |
| `getTagName` | HTML tag name. |
| `isDisplayed` / `isEnabled` / `isSelected` | Element state checks. |
| `isClickable` | Whether a click would reach the element: displayed, enabled and not covered by another element. Returns `true`, or `false: <reason>`, e.g. `false: covered by div.spinner-backdrop`. When the element on top is a toast or a loading indicator (spinner, `.loading`, `[aria-busy=true]`), the reason says it is likely transient and gives the wait for it to go, e.g. `false: covered by div.Toastify__toast-body (inside toast div.Toastify__toast, likely transient: wait until invisibilityOfElementLocated(By.cssSelector(".Toastify__toast")) first)`. A `waitForClickable` timeout names it the same way. |
| `getElementSize` / `getElementLocation` | Rendered dimensions / position. |
| `elementExists` | Whether a locator matches anything, without throwing. |
| `countElements` | Count of elements matching a locator. |
| `getElementsText` | Text of every element matching a locator. |

### Waits (`WaitTools`)

| Tool | Description |
| --- | --- |
| `waitForVisible` / `waitForClickable` / `waitForPresent` / `waitForInvisible` | Explicit waits on an element, with configurable timeout (default 10s). The result says how long the wait took and suggests a timeout for the test: twice that, and at least 10s. Time before the call, such as the previous step's own wait, isn't counted. |
| `waitForTextPresent` | Waits until an element contains given text. |
| `waitForTitleContains` / `waitForUrlContains` | Waits on page title / URL. |
| `waitForPageLoad` | Waits until `document.readyState` is `"complete"`. |
| `waitForJsCondition` | Waits until a custom JavaScript expression evaluates truthy. |
| `waitForElementCount` | Waits until the number of elements matching a locator equals an expected count. |
| `waitForAttributeToBe` | Waits until an element's attribute/DOM property equals an expected value. |
| `waitForNumberOfWindowsToBe` | Waits until the number of open windows/tabs equals an expected count. |
| `setAutoWait` / `getAutoWait` | Sets or shows the session's wait strategy: implicit wait, network idle and animation idle after each action, timeouts, ignored URLs. Answers with the matching Java setup lines. See [Wait strategy for generated tests](#wait-strategy-for-generated-tests). |
| `getWaitReport` | The steps whose generated code needs a wait, and which one, including steps followed by a delayed request. |
| `getWaitCodeSnippets` | Usage rules, setup lines and a `Waits` helper class for generated tests that runs the same page checks as the session. The class is saved to `.selenium-mcp/Waits.java`, and the result gives the path. |

For waiting on in-flight network requests to settle (e.g. after a click that triggers XHR/fetch calls), see `waitForNetworkIdle` under [Network Tools](#network-capture-mocking--console-logs-networktools--chromeedge-only) below. It is more exact than the wait strategy's network wait, because it sees every request through Chrome DevTools, but a generated test can't make the same check. The wait strategy uses an in-page tracker that the test can run as well.

### Alerts (`AlertTools`)

| Tool | Description |
| --- | --- |
| `acceptAlert` / `dismissAlert` | Accept or dismiss a JS alert/confirm/prompt. |
| `getAlertText` | Read the dialog's text. |
| `sendKeysToAlert` | Type into a prompt dialog. |
| `isAlertPresent` | Check whether a dialog is open. |

### Frames (`FrameTools`)

| Tool | Description |
| --- | --- |
| `switchToFrameByIndex` / `switchToFrameByNameOrId` / `switchToFrame` | Switch focus into a frame/iframe. |
| `switchToDefaultContent` | Return focus to the main document. |
| `switchToParentFrame` | Move focus up one frame level. |

### Windows & tabs (`WindowTools`)

| Tool | Description |
| --- | --- |
| `maximizeWindow` / `minimizeWindow` / `fullscreenWindow` | Window state. |
| `setWindowSize` / `getWindowSize` | Resize / read window size. |
| `setWindowPosition` | Move the window on screen. |
| `getWindowHandle` / `getWindowHandles` | Current / all window handles. |
| `switchToWindow` | Switch focus to a window/tab by handle. |
| `openNewTab` | Open and switch to a new tab. |
| `closeCurrentWindow` | Close the focused window/tab (without ending the driver session). |

### Cookies (`CookieTools`)

| Tool | Description |
| --- | --- |
| `addCookie` | Add a cookie, optionally with domain/path. |
| `getCookie` / `getAllCookies` | Read cookies. |
| `deleteCookie` / `deleteAllCookies` | Remove cookies. |

### Screenshots (`ScreenshotTools`)

| Tool | Description |
| --- | --- |
| `takeScreenshot` | Viewport screenshot by default; `fullPage=true` captures the whole scrollable page (Chrome/Edge via CDP, Firefox natively). Returns the PNG as MCP image content the client can show the model directly, or saves to a file path if given. Content scrolling inside its own container is only captured as far as it's visible. |
| `takeElementScreenshot` | Screenshot of a single element, returned as an image or saved to a file path. |

### JavaScript & scrolling (`ScriptTools`)

| Tool | Description |
| --- | --- |
| `executeScript` | Runs JavaScript in the page context and returns the result (objects/arrays as JSON; a returned Promise is awaited). Optional `timeoutMs` overrides the 30-second script timeout for that call. |
| `addInitScript` / `removeInitScript` | Registers JavaScript that runs at the start of every page load in the current tab (CDP `Page.addScriptToEvaluateOnNewDocument`), so helpers and hooks survive navigations and reloads. Chrome/Edge only. |
| `scrollIntoView` | Scrolls an element into view. |
| `scrollBy` | Scrolls by a pixel offset. |
| `scrollToTop` / `scrollToBottom` | Scrolls to the page extremes. |

### Mouse & keyboard actions (`ActionsTools`)

| Tool | Description |
| --- | --- |
| `hover` | Moves the mouse over an element. |
| `doubleClick` / `rightClick` | Double-click / context-click an element. |
| `clickAndHold` / `releaseClick` | Press-and-hold / release the mouse button. |
| `dragAndDrop` | Drags one element onto another. |
| `dragAndDropByOffset` | Drags an element by a pixel offset. |
| `pressKey` | Sends a single named key (e.g. `ENTER`, `TAB`, `ESCAPE`) to the focused element. |

### Dropdowns (`SelectTools`)

| Tool | Description |
| --- | --- |
| `selectByVisibleText` / `selectByValue` / `selectByIndex` | Select an option from a `<select>`. |
| `deselectAllOptions` | Clear selections in a multi-select. |
| `getSelectedOptionsText` | Read the currently selected option(s). |
| `isMultipleSelect` | Whether the dropdown allows multiple selections. |

### Files (`FileTools`)

| Tool | Description |
| --- | --- |
| `uploadFile` | Uploads a local file via an `<input type="file">` element. |
| `printToPdf` | Prints the current page to PDF — returns base64, or saves to a file path if given. |

### Network capture, mocking & console logs (`NetworkTools`) — Chrome/Edge only

Built on Selenium 4's Chrome DevTools Protocol (CDP) support (`HasDevTools`/`NetworkInterceptor`). Not available on Firefox — every tool below returns an explanatory message instead of throwing if called on an unsupported browser.

#### Every session's requests are logged to a file

Network capture starts when a Chrome or Edge session opens, and `openBrowser`'s result says where the log goes: `.selenium-mcp/network/<started>_<session>.001.jsonl` (under `--selenium.mcp.output-dir`). Each request is one JSON line: `id`, `step`, `action`, `msAfterStep`, `method`, `url`, `status`, `durationMillis`, `mocked`, then headers and bodies. An agent with file tools can search it directly; `getNetworkLog` gives a one-line-per-request summary instead, and `getNetworkEntry` one request in full.

- **Step tags.** Each request carries the step started before it, numbered as in `getWaitReport` (`step 4 = click By.id: submit`), and how long after that step finished it started (`msAfterStep`; empty if it started during the step). This shows which API calls an action set off, so the test gets the right wait and, if needed, a REST Assured check of the same call. A request that starts seconds after a step (polling, analytics) was probably not caused by it.
- **Logs are kept** after the browser closes. When all logs together go over `--selenium.mcp.network-log-limit` (default `500MB`; e.g. `2GB`), the oldest files are deleted first. A log is split into parts of up to 50MB (`.001`, `.002`, …) so even a long-running session's oldest parts can go; the part being written is never deleted.
- **Credentials are masked**: `Authorization`, `Proxy-Authorization`, `Cookie` and `Set-Cookie` header values are logged as `***`. `--selenium.mcp.network-log-mask-secrets=false` logs them as sent. Request bodies, such as a login form's, are logged as sent, so the folder is git-ignored.
- Bodies over 20,000 characters are truncated, and binary bodies (images, fonts, uploads) are noted but not logged.
- `launchDebugBrowser` debug browsers are captured like launched ones; disconnecting removes the interceptor, so a debug browser left running for a test isn't slowed by it. Browsers reached with `connectToBrowser` aren't captured automatically, since they may be your own browser or a running test's; call `startNetworkCapture`, or set `--selenium.mcp.network-capture-attached=true`.
- `--selenium.mcp.network-capture=off` turns automatic capture off; `startNetworkCapture` still starts it, with a log file, for one session.
- Capture routes every request through Selenium's interceptor, which adds a few milliseconds to each. It doesn't change what passes or fails, but if a page with very many requests gets slow, turn it off.

| Tool | Description |
| --- | --- |
| `startNetworkCapture` / `stopNetworkCapture` | Start (or restart, with a URL regex filter) / pause capture. Capture usually starts by itself when the session opens. |
| `getNetworkLog` | One line per captured request (id, step, method, status, duration, URL), filtered by URL regex, method, `status`, `step` or `sinceStep`; the most recent matches (default 50) in order, and the log file's path. |
| `getNetworkEntry` | One request in full, by id: headers and bodies. |
| `clearNetworkLog` | Clear the requests kept in memory without stopping capture. The log file keeps them. |
| `waitForNetworkIdle` | Wait until there have been no in-flight HTTP requests for a continuous idle period — the "wait until all requests complete" custom wait, handy in place of a fixed sleep after an action that triggers XHR/fetch calls. |
| `getPendingRequestCount` | Number of HTTP requests currently in flight. |
| `mockResponse` / `clearMockResponses` | Stub out responses for requests matching a URL regex (status, headers, body) without hitting the real network — e.g. to fake a backend response in a UI test. |
| `blockRequests` / `clearBlockedRequests` | Block requests matching a URL regex (immediate 403), e.g. to strip out ads/trackers/third-party calls that would otherwise slow down or flake a test. |
| `setNetworkConditions` / `getNetworkConditions` / `clearNetworkConditions` | Simulate offline mode, latency, and throughput limits. |
| `setBasicAuthCredentials` | Register HTTP Basic auth credentials so a login popup never blocks navigation. |
| `startConsoleCapture` | Start capturing browser console output (`console.log`/`warn`/`error` and similar). |
| `getConsoleLogs` / `clearConsoleLogs` | Read/clear captured console log entries as JSON, optionally filtered by type. |

### REST API automation (`ApiTools`)

A standalone HTTP client, independent of the browser session — usable whether or not a browser is open. Lets an agent exercise a backend API directly (seed/verify test data, or test a service with no UI at all) alongside browser-driven automation. Every response comes back as JSON: `{status, headers, body, durationMillis}`.

| Tool | Description |
| --- | --- |
| `httpGet` / `httpDelete` | Send a GET/DELETE request with optional headers. |
| `httpPost` / `httpPut` / `httpPatch` | Send a POST/PUT/PATCH request with a body and optional headers. |
| `httpRequest` | Send a request with an arbitrary HTTP method (e.g. HEAD, OPTIONS). |

Headers are passed as a JSON object string, e.g. `{"Authorization": "Bearer xyz", "Content-Type": "application/json"}`.

### System (`SystemTools`)

| Tool | Description |
| --- | --- |
| `getStatus` | Checks that the server is running and returns its version. |

## Project structure

```text
src/main/java/com/voltajeba/selenium/mcp/
├── McpServerApplication.java     # Spring Boot entry point
├── tools/                        # @McpTool-annotated classes — the MCP-facing surface
│   ├── BrowserSessions.java       # Named browser sessions and which one is active
│   ├── BrowserTools.java          # Sessions, lifecycle, navigation, click/sendKeys
│   ├── PageSourceTools.java       # Token-efficient JSON views of the page: scripts, styles, element tree, filtered element queries
│   ├── ElementQueryTools.java     # Read-only element state queries
│   ├── WaitTools.java             # Explicit waits, the session wait strategy, wait report and code snippets
│   ├── AutoWaitMessages.java      # Wait notes, failure hints and the wait report text
│   ├── AlertTools.java            # JS alert/confirm/prompt dialogs
│   ├── FrameTools.java            # Frame/iframe switching
│   ├── WindowTools.java           # Window/tab management
│   ├── CookieTools.java           # Cookie management
│   ├── ScreenshotTools.java       # Page/element screenshots
│   ├── ScriptTools.java           # JS execution & scrolling
│   ├── ActionsTools.java          # Mouse gestures & key presses
│   ├── SelectTools.java           # <select> dropdowns
│   ├── FileTools.java             # File upload & PDF printing
│   ├── NetworkTools.java          # CDP network capture/mocking/blocking, console logs (Chrome/Edge)
│   ├── ApiTools.java              # REST API automation, independent of the browser session
│   └── SystemTools.java
├── webdriver/                    # Plain-Java Selenium layer, no MCP/Spring dependency
│   ├── Tools.java                 # Facade / entry point for this package
│   ├── BrowserFactory.java        # Creates WebDriver instances per browser
│   ├── BrowserOptions.java        # Launch options: headless, incognito, window size, user agent
│   ├── BrowserSession.java        # Owns a single driver's lifecycle
│   ├── Locators.java               # Resolves locator strategy strings to By
│   ├── Navigator.java              # Navigation (get/back/forward/refresh/url/title)
│   ├── ElementInteractor.java      # click / sendKeys
│   ├── PageSourceInspector.java    # JS-driven scripts/styles/element-tree extraction, backing PageSourceTools
│   ├── PageOutliner.java           # JS-driven outline of the visible interactive elements with a locator each, backing getPageOutline
│   ├── ElementInspector.java       # Read-only element queries
│   ├── WaitHelper.java             # Explicit waits, incl. page load / JS condition / element count
│   ├── AutoWaiter.java             # Session wait strategy around every action; records what each one set off
│   ├── AutoWaitSettings.java       # Implicit wait, network/animation idle times, timeouts, ignored URLs
│   ├── WaitRecord.java             # What one action set off and waited for
│   ├── WaitCodeGenerator.java      # The Waits helper and setup lines for generated tests
│   ├── AlertHandler.java           # Alert/confirm/prompt dialogs
│   ├── FrameHandler.java           # Frame/iframe switching
│   ├── WindowManager.java          # Window/tab management
│   ├── CookieManager.java          # Cookie management
│   ├── ScreenshotTaker.java        # Page/element screenshots
│   ├── ScriptRunner.java           # JS execution & scrolling
│   ├── ActionsHelper.java          # Mouse gestures & key presses
│   ├── SelectHelper.java           # <select> dropdowns
│   ├── FileHelper.java             # File upload & PDF printing
│   ├── NetworkMonitor.java         # CDP network capture/mocking/blocking/conditions/basic auth
│   └── ConsoleLogMonitor.java      # CDP browser console log capture
└── http/                         # Standalone HTTP client, no Selenium/MCP/Spring dependency
    ├── package-info.java
    └── ApiClient.java              # REST client used by tools.ApiTools
```

The `webdriver` package has no MCP or Spring dependency — it's a standalone Selenium utility layer that can also be used directly to hand-write or generate Selenium tests. `http` is likewise standalone and has no Selenium dependency — it's a plain REST client usable on its own. `tools` is a thin translation layer on top of both for MCP clients.

`NetworkMonitor` and `ConsoleLogMonitor` are built on Selenium 4's Chrome DevTools Protocol (CDP) support and only work against Chrome/Edge; on Firefox their methods throw `UnsupportedOperationException`, which `NetworkTools` turns into an explanatory message rather than a failure.

They also depend on the Selenium version: each release bundles CDP bindings for only a few Chrome versions (Selenium 4.51.0 covers Chrome 153–155). Against a newer Chrome they fail with `DevToolsException: You are using a no-op implementation of the CDP`, and the fix is to bump `selenium.version` in `pom.xml`. Full-page screenshots and init scripts send raw CDP commands instead and aren't affected.

## Configuration

See [application.properties](src/main/resources/application.properties). Notably, `spring.main.web-application-type=none` and stdio transport are required for the server to work as an MCP server — don't add a web server or enable console logging, as that would corrupt the stdio protocol stream.

## Logging

Logs go to `mcp-server.log` (rotated), not the console — console output is reserved for the MCP stdio protocol. When run through the npm package, the log is at `~/.selenium-mcp/mcp-server.log`; when running the jar directly, it's written to the working directory unless you pass `--logging.file.name=/path/to/mcp-server.log`.

## npm distribution

The [`npm/`](npm/) directory holds the `@voltajeba/selenium-mcp` package behind the [Quick start](#quick-start-no-java-install-needed). On every push to `main`, CI builds a trimmed Java 21 runtime with `jlink` on Windows x64, Linux x64, macOS Intel and macOS Apple Silicon, packs each with the jar into a platform package (`@voltajeba/selenium-mcp-<platform>-<arch>`), smoke-tests it over MCP stdio, and publishes it to npm via trusted publishing (with provenance), waiting until the registry serves each platform package before publishing the launcher. The `@voltajeba/selenium-mcp` launcher lists the platform packages as `optionalDependencies`, so npm installs only the one matching the user's machine, and starts the jar on that runtime. The package's former name, `@xpathy/selenium-mcp`, is still published with every release as a thin alias that depends on `@voltajeba/selenium-mcp` of the same version and runs its launcher; CI publishes it once the launcher is served.

## For AI coding agents

See [AGENTS.md](AGENTS.md) for conventions and guidance when generating or modifying code in this repo.

## Contributing

Contributions are welcome — see [CONTRIBUTING.md](CONTRIBUTING.md) for the development setup, architecture layering rules, and PR process. Please also read [AGENTS.md](AGENTS.md), which is the source of truth for how this codebase is organized. This project follows the [Code of Conduct](CODE_OF_CONDUCT.md).

## Security

To report a security vulnerability, please follow the process in [SECURITY.md](SECURITY.md) rather than opening a public issue.

## Changelog

See [CHANGELOG.md](CHANGELOG.md) for release history.

## License

[MIT](LICENSE.md)
