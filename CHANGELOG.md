# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html)
once it reaches a 1.0.0 release.

## [Unreleased] - 2.0

### Changed (breaking)

- `getPageElementsFiltered` and `getPageElements` are one tool, `getPageElements`, with an optional locator: given one it finds every match as before; with none it returns the whole page from `<body>`. `getPageElementsFiltered` is gone. The whole page now comes in the same `{totalMatches, returnedMatches, truncated, matches}` form, as one `<body>` match with `descendants`. In the Java API, `Tools.getPageElementsFiltered(...)` is `Tools.getPageElements(...)` and `PageSourceInspector.getFilteredElements(...)` is `getElements(...)`. The server has 122 tools.
- `getPageSource`, `getPageScripts` and `getPageStyles` save their result to a file instead of returning it (below).
- `getNetworkLog` returns one summary line per request (id, step, method, status, duration, URL) instead of a JSON array with headers and bodies; the new `getNetworkEntry` gives one request in full. Its `limit` (now default 50) returns the most recent matches; before, it returned the oldest. The server has 123 tools.
- Network capture starts by itself when a Chrome/Edge session opens, and credential headers (`Authorization`, `Cookie`, `Set-Cookie`, `Proxy-Authorization`) are masked as `***` (below).

### Added

- `getPageElements` takes `visibleOnly`: only matches whose `visible` flag is true are returned, with `limit` applied after the filter, and the response adds `visibleMatches` next to `totalMatches`. The filter runs in the page in one call, not one `isDisplayed` round trip per match. It also shortens long attribute values: a `data:` URL (an inline icon's base64 `src`) becomes its header and length, e.g. `data:image/png;base64,...(6022 chars)`, and any other value over 200 characters is cut with the number of characters left out. `id`, `name`, `type`, `role`, `for` and `data-testid` are never cut.
- `getPageElements` reports an open modal or dialog (`.modal.show`, `[role=dialog]`, `[role=alertdialog]`, `[aria-modal=true]`, `<dialog open>`; the topmost visible one) as `openModal`, and flags each match and interactive element `inModal: true` or `behindModal: true`. A repeated id, such as a search panel's `#jobCode` behind a popup's `#jobCode`, shows up in one call.
- Network log files: every Chrome/Edge session's requests are written to `.selenium-mcp/network/<started>_<session>.001.jsonl`, one JSON line each, and kept after the browser closes; the oldest are deleted once all logs together pass `--selenium.mcp.network-log-limit` (default 500MB). Each request is tagged with the step before it, as numbered in `getWaitReport`, and how long after that step it started, so an agent can see which API calls an action set off. `getNetworkLog` filters by `status`, `step` and `sinceStep`. Binary bodies are not logged. `--selenium.mcp.network-capture=off` turns automatic capture off; `launchDebugBrowser` debug browsers are captured too, while browsers reached with `connectToBrowser` are captured only with `--selenium.mcp.network-capture-attached=true` or `startNetworkCapture`; `--selenium.mcp.network-log-mask-secrets=false` logs credential headers as sent.
- Large page results go to a file: `getPageSource`, `getPageScripts` and `getPageStyles` save to `.selenium-mcp/` in the working directory (gitignored; `--selenium.mcp.output-dir` to change) and return the path, size and page instead of the content, so a large page doesn't stay in the chat. `getPageElements` answers directly up to 20,000 characters (`--selenium.mcp.inline-limit`); above that it saves to a file too and replies with the path, the match counts and how to narrow the query. JSON is pretty-printed and HTML has one tag per line, for searching. `--selenium.mcp.page-output=inline` returns everything directly, as before.
- Toolsets: `--toolsets core,frames,...` (or `SELENIUM_MCP_TOOLSETS`) chooses which of the 13 toolsets `tools/list` returns, for clients that load every tool schema into every chat. Every other tool stays reachable through three gateway tools, `listTools`, `describeTool` and `callTool`, so the tool list never changes during a chat. `callTool` checks arguments against the tool's schema and runs the tool through the same handler as a direct call. A hidden tool called by name directly still runs. With `--toolsets core` the client sees 25 tools instead of 122, sent in a compact form (shortened descriptions, no default metadata; `describeTool` gives the full text), at under 15% of the full list's size. The default, `all`, leaves `tools/list` unchanged, and an unknown toolset name stops the server at startup.
- Session wait strategy for generated tests: `setAutoWait` / `getAutoWait`, and `implicitWaitSeconds` / `networkIdleMillis` / `animationIdleMillis` on `openBrowser`, `connectToBrowser` and `launchDebugBrowser`. Sessions still default to plain Selenium, and the server recommends `networkIdleMillis=500` / `animationIdleMillis=300` to the agent. When set, every action waits afterwards for fetch/XHR requests and then animations to settle, using an in-page tracker. Each action reports what it set off and which wait the generated test needs there, and failures a missing wait causes get a hint.
- `getWaitReport`: the steps whose generated code needs a wait. `closeBrowser` prints it before discarding it.
- `getWaitCodeSnippets`: usage rules, setup lines and a `Waits` helper class (Java 11+, Selenium 4) that runs the same page checks as the session.
- Server instructions sent to MCP clients on connect, describing the wait workflow.
- `text` and `partialText` locator strategies: find an element by the words on screen, e.g. `text=Create Put`, without writing XPath.
- `isClickable` tool, and `visible`/`enabled`/`clickable` flags (plus `coveredBy`) on interactive elements in `getPageElements` and on every match in `getPageElementsFiltered`. Clickable means displayed, enabled and not covered by another element such as a loading overlay.
- `click` retries while another element intercepts the click, up to `waitIfCoveredSeconds` (default 5).
- `index`/`visibleOnly` on every remaining single-element tool (element state and geometry queries, waits, select, `uploadFile`, `switchToFrame`, `clickAndHold`, `dragAndDropByOffset`), and `visibleOnly` on the tools that act on every match.
- Multiple browser sessions: `openBrowser`, `connectToBrowser` and `launchDebugBrowser` take an optional `session` name to run several browsers at once (up to `--selenium.mcp.max-sessions`, default 5); new `listSessions` and `switchSession` tools; `closeBrowser` takes `session` and `all`. Every tool acts on the active session, and while several are open, status messages and every tool's failures start with `[session]` so they say which browser they came from.
- npm distribution with a bundled Java runtime: `npx -y @voltajeba/selenium-mcp`, no JDK install needed (Windows x64, Linux x64, macOS Intel/Apple Silicon). See the README's Quick start. The launcher repairs an npx cache that's missing its platform package, and releases are published via npm trusted publishing.
- `takeScreenshot` `fullPage` option for capturing the whole scrollable page (Chrome/Edge via raw CDP, Firefox natively).
- `executeScript` `timeoutMs` option to override the 30-second script timeout per call.
- `addInitScript` / `removeInitScript` tools: JavaScript that runs on every page load in the current tab (Chrome/Edge).
- Optional `index` and `visibleOnly` parameters on `click`, `sendKeys`, `getText`, `getAttribute`, `hover`, `doubleClick`, `rightClick`, `scrollIntoView`, and `takeElementScreenshot` to target the nth (visible) match.
- Tool groups: `--selenium.mcp.tool-groups` / `--selenium.mcp.exclude-tool-groups` launch arguments to load fewer tools.
- Opt-in headless Chrome integration test (`mvn test -Dselenium.it=true`).

### Changed

- The npm package is now `@voltajeba/selenium-mcp`, with platform packages `@voltajeba/selenium-mcp-<platform>-<arch>`. `@xpathy/selenium-mcp` is still released with every version as an alias that installs and runs it, so existing configs keep working.
- The docs site moved from `selenium-mcp.xpathy.uk` to [selenium-mcp.voltajeba.com](https://selenium-mcp.voltajeba.com/), and every link and package `homepage` points there.
- Java packages moved from `uk.xpathy.selenium.mcp` to `com.voltajeba.selenium.mcp`, and the Maven `groupId` from `uk.xpathy.selenium.mcp` to `com.voltajeba.selenium.mcp`. Code that uses `webdriver/Tools` or `http/ApiClient` as a library needs its imports updated.
- `takeScreenshot` and `takeElementScreenshot` return the image as MCP image content instead of a base64 string, so clients can show it to the model directly. Images too large to send inline ask for `filePath` instead.
- `waitForClickable` also waits until no other element covers the target, rather than stopping at visible + enabled.
- `click` reports when its target was covered at the moment it was attempted, even when the driver itself held the click until the cover went (newer chromedriver versions do), since the generated test has to wait for it too.
- A step whose network wait timed out no longer gets `Waits.networkIdle` / `Waits.afterAction` as its follow-up in action results, `getWaitReport` and `closeBrowser`: the `Waits` helper would time out there too and fail the generated test. The result now says why, gives both explanations (a slow request the next step depends on, or background requests to add to `ignoreUrls`), and suggests `Waits.clickable(driver, <locator>, <longer timeout>)` for the next step's element; `getWaitReport` names that step. Animations the step set off still get `Waits.animationsIdle`.
- A network wait that times out names the requests still in flight (up to 5; path only, or host and path for another origin, never the query string) in the action result, `getWaitReport` and `closeBrowser`, with a ready `setAutoWait` `ignoreUrls` value that keeps the session's current list. The generated `Waits` helper's `TimeoutException` names them too, so a failed CI run says which request never finished.
- The animation wait (session and generated `Waits.animationsIdle`) no longer counts animations over in under 150 ms, or transitions that only change colours, shadows or outlines (focus rings, hover styles). Typing into a field with a focus-ring transition was reported as needing `Waits.animationsIdle`, so almost every step was flagged and the wait report stopped telling steps apart. Fades and slides still count. The filter applies to the start and end events and to `document.getAnimations()` alike, so an ignored transition neither raises the count nor restarts the idle window.
- Browsers are closed (attached ones disconnected) when the server shuts down, instead of being left running. On Windows the npm launcher now runs the server detached and feeds it stdin, so a client killing the launcher no longer kills the server mid-flight and orphans chromedriver and browser processes.
- A browser that was closed by hand or crashed no longer stays "open": tool errors say the browser is gone and what to do, and `openBrowser`/`connectToBrowser`/`launchDebugBrowser`/`listSessions`/`switchSession` drop the dead session.
- CI runs the headless Chrome integration tests on every build.
- `navigate`, `back`, `forward`, `refresh`, `getCurrentUrl`, `getTitle` and `getPageSource` return an error message instead of throwing when the browser fails.
- Tool error messages are now the driver's own message only, without Selenium's build/system/capabilities/session diagnostics.
- `executeScript` returns objects and arrays as JSON instead of Java `toString()` output.
- `takeScreenshot` description now states it captures the viewport by default (it never captured the full page).
- Selenium bumped to 4.51.0 (CDP for Chrome 153–155). Console and network capture failed on Chrome 155 with 4.46.0 (`no-op implementation of the CDP`).

- MCP server exposing Selenium browser automation (Chrome/Firefox/Edge) over stdio, built with Spring Boot and Spring AI's MCP server starter.
- Browser lifecycle & navigation, element queries, explicit waits, alerts, frames, windows/tabs, cookies, screenshots, JS execution & scrolling, mouse/keyboard actions, dropdown handling, and file upload/PDF printing tools.
- Chrome DevTools Protocol (CDP) integration for network capture, request mocking/blocking, simulated network conditions, and console log capture (Chrome/Edge only).
- `PageSourceTools`: token-efficient JSON alternatives to the raw HTML page source — `getPageScripts`, `getPageStyles`, `getPageElements` (full page as a compact element tree), and `getPageElementsFiltered` (find every element matching a locator at once, with optional ancestor/sibling/descendant context and `siblingIndex`/`siblingCount` for building a locator that's guaranteed unique).
- Standalone REST client (`ApiTools`) for API automation independent of the browser session.
- Project documentation: [README.md](README.md), [AGENTS.md](AGENTS.md).
- Open-source project scaffolding: [LICENSE.md](LICENSE.md), [CONTRIBUTING.md](CONTRIBUTING.md), [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md), [SECURITY.md](SECURITY.md).

[Unreleased]: https://github.com/Volta-Jebaprashanth/selenium-mcp/commits/main
