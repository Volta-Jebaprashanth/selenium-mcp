# TODO: Selenium MCP improvements

Found by running the same flow with selenium-mcp and Playwright MCP: create a batch in SWMS (Labor → Supervisor → Current Batches) and search for it. On that flow, selenium-mcp was better at producing reliable test material. Playwright was cheaper and less error-prone to explore with. These items close that gap without adding hidden waits or retries.

The flow has been run twice. Both runs used the code on `main` (Run 2 at `772d237`), and nothing below has been implemented yet.

- **Run 1** was an exploratory run. Its findings are in the sections below.
- **Run 2** was a timed benchmark of both MCPs, with a log of every call. Its handovers and analysis are in [mcp-comparison/](mcp-comparison/analysis.md). Its call numbers (S#n for selenium-mcp, P#n for Playwright) are cited below.

Where the two runs found the same problem, the items below merge them.

**Before starting, read [AGENTS.md](AGENTS.md).** Its scope and hard constraints apply to every item here:

- The server is for writing Selenium Java tests. It is not a general browser agent.
- It must not add hidden waits, retries or JavaScript clicks.
- It must not write to stdout.
- Selenium logic goes in `webdriver/`. MCP wrappers go in `tools/`.
- Every new tool goes in a toolset in `tools/Toolsets`.

## How Run 1 was done

The flow was:

1. Log in.
2. Open Labor → Supervisor → Current Batches.
3. Click the plus icon.
4. In the Batch popup, enter batch prefix `c`, choose batch status `F - FUTURE` and pick a job code.
5. Save, then close the popup.
6. Search for the new batch number.
7. Check that it is listed.

Both MCPs completed it.

- selenium-mcp ran in `core` toolset mode with `networkIdleMillis=500` and `animationIdleMillis=300`.
- Playwright MCP was the stock `@playwright/mcp`.

## The app's traps (useful for test cases)

The SWMS frontend is a React and Bootstrap app with these features:

- **Repeated ids.** The search panel and the Batch popup both have inputs `#jobCode`, `#batchNumber`, `#batchDate` and `#parentBatchNo`. When the popup is open, `By.id("jobCode")` matches the search panel's field behind it first.
- **Hidden duplicate close button.** After saving, the page contains two `#close-button` images. The first is hidden (`visible:false`) and the second is the real one.
- **Toast over the header icons.** A "Saved Successfully" toast covers the popup's save and close icons for a few seconds.
- **Menus are dropdown buttons, not `<select>` elements.** A dropdown's options are `button.dropdown-item[role=menuitem]` inside `.dropdown-menu.show`. The batch-number dropdown keeps 100 hidden options in the DOM, all with `id="batchNumber"`.
- **Icon images with `role="presentation"`.** The header icons (`img#addNew-button[title='Add New']`, `img#save-button`, `img#close-button`) are clickable images. They have ids, titles and alt text, but their role is `presentation`.
- **Navigation is `a.nav-link` elements** whose visible text is "Labor", "Supervisor" or "Current Batches". Each submenu appears only after its parent is clicked.

## How the two compared (Run 1)

**Where selenium-mcp was better, which must be kept:**

- **Results that match a real test.** It added no hidden waits. The one retry it made (Search was covered by the batch-number dropdown for 103ms) was reported, together with the wait the test needs: `Waits.clickable`.
  - Playwright's automatic waiting hid three real problems: the toast, the `#jobCode` clash and the covered Search button. A plain Selenium test would have failed on all three.
- **Wait advice after every action.** Each result said what the action triggered and which wait the test needs, for example "8 requests, 13 animations → `Waits.afterAction(driver)`". Playwright has nothing like this.
- **Selenium-oriented element data.** `getPageElements` returns ids, classes, visible/enabled/clickable state and sibling positions. Playwright's accessibility snapshot left out the plus, save and close icons entirely because of `role="presentation"`.
- **Wider set of tools.** It covers network mocking, HTTP calls, cookies, frames, alerts and wait helpers.

**Where Playwright was better:**

- **Cheap search.** `browser_find("Supervisor")` returned the matching node and the nodes around it, with a ref, in a few hundred tokens.
  - selenium-mcp needed hand-written XPath or CSS for every menu item.
  - One `getPageElements` call returned about 6 KB of base64 because it outputs `src` whole.
- **Refs instead of locators.** The agent clicks `e786` without writing a selector first.
- **Code for every step.** Every action printed the code it ran, for example `page.getByRole('menuitem', { name: 'F - FUTURE' }).click()`.
- **Dialog scoping.** The snapshot nests the popup's fields under `dialog`, so the popup's `#jobCode` and the search panel's `#jobCode` are never confused.
- **No wrong turns.** The Playwright run had none. The selenium-mcp run had three:
  - `click id=jobCode` failed. The error blamed a covering `.card-header`, but the locator had matched the field behind the popup.
  - `waitForClickable id=close-button` spent 15s on the hidden duplicate.
  - The first `getPageElements` call for the popup's controls returned two full base64 PNGs.

**What not to copy from Playwright:**

- Automatic waiting before actions. It hides the very problems a Selenium test will hit, and AGENTS.md forbids it.
- Refs as the main way to identify elements. Refs aren't valid in a test. The agent needs a `By` it can paste.
- CDP-only approaches for anything the generated test has to repeat.

## Design principle for every item below

Change what the server **reports**, not what it **does**. A step should still fail where plain Selenium fails. The failure message should explain why and name the fix: which locator, which index, or which wait.

Each item needs:

- unit tests next to the existing ones under `src/test`
- a README update if it adds or changes a tool
- a `tools/Toolsets` entry for any new tool

`ChromeIntegrationTest` (`mvn test -Dselenium.it=true`) can host a small HTML page that reproduces the traps above.

## Run 2 in brief

Full numbers and caveats are in [mcp-comparison/analysis.md](mcp-comparison/analysis.md). It was one run each, so treat the gaps as indications.

- **Both passed.** selenium-mcp took 177 s and 52 calls; Playwright took 202 s and 37 calls.
- **Calls and output.** Playwright made about 25% fewer calls and returned about as much output for steps 1–7.
- **Test quality.** selenium-mcp's test had all 19 locators and every wait taken from what the session saw. Five of Playwright's locators and all its waits were guesses.
- **Where selenium-mcp lost calls:**
  - login timing (5 calls)
  - the duplicate `#jobCode` (3 calls)
  - a wrong row XPath
- **Keep these, which Run 2 confirmed:**
  - wait evidence on every step, plus `getWaitReport` and `getWaitCodeSnippets`
  - honest reports of the waits the server makes itself
  - `ClickabilityChecker`'s "not covered" definition
  - `By` vocabulary throughout
  - compact action results
  - passwords never echoed
- **Not to do (considered and rejected):**
  - failing on ambiguous locators, as Playwright's strict mode does
  - retrying or auto-waiting after a timed-out login
  - accessibility refs
  - `fill_form`

## P1: wrong wait advice, and the biggest exploration costs

These come first because they undermine selenium-mcp's main advantage, wait advice the generated test can trust, or because they cost the most calls in both runs.

- [ ] **Don't recommend a network wait after a step whose network wait timed out.** *(Run 2)*
  - **Bug:** the login click's network wait timed out with 1 request in flight (S#6). The result and the wait report still said `Waits.afterAction(driver)`. The `Waits` helper throws `TimeoutException` when its condition isn't met, so following that advice makes the test fail at 10 s. The agent spotted this and ignored the report.
  - **Cause:** `WaitRecord.needsNetworkWait()` is true when `networkTimedOut`, so `followUp` in `tools/AutoWaitMessages` returns a network wait.
  - **Fix:** when `networkTimedOut`, recommend `Waits.animationsIdle` (if animations ran), then an explicit wait for the element the *next* step needs, with a timeout longer than the time observed. Also rephrase the timeout note: background requests are one explanation, and a slow request the next step depends on is the other (that was the real cause here). `WaitRecord.needsWait()` stays true.
  - **Test:** in `AutoWaitMessagesTest`, a record with `networkTimedOut=true, pending=1` must not produce `Waits.afterAction`/`Waits.networkIdle`. The existing cases stay unchanged.

- [ ] **Name the requests still in flight when the network wait times out.** *(Runs 1 and 2)*
  - **Problem:** "1 request(s) in flight … add their URL to ignoreUrls" gives no URL, so `ignoreUrls` can't be filled in. In Run 2 the agent couldn't tell a background poll from a slow login call and spent 4 calls recovering (S#7–S#10).
  - **Fix:**
    - In `wait-tracker.js`, keep up to 5 pending request URLs, path only with no query string, so no tokens leak. Return them from `status()`.
    - Carry them as `List<String> pendingUrls` on `WaitRecord` (via `AutoWaiter.Status`).
    - Print them in `AutoWaitMessages` with a ready `ignoreUrls` value.
    - Make the generated `Waits` helper's `TimeoutException` message name them too (`WaitCodeGenerator.settle`), so a CI failure says which request never finished.
  - **Constraints:** change the tracker in the `.js` resource only, in ES5. Don't take the URLs from CDP or `NetworkLogFiles`: the test can't make the same check, and CDP counts requests the tracker doesn't.
  - **Test:** `ChromeAutoWaitIntegrationTest` already serves `/api/hang`. Assert that the result and the compiled helper's timeout message both name it. Also update `AutoWaiterTest`.

- [ ] **Stop over-flagging animation waits.** *(Runs 1 and 2)*
  - **Problem:** the wait report said 17 of 19 actions need a wait in Run 1, and 16 of 17 in Run 2. That includes `sendKeys` into the login fields ("1–2 animations"), which are almost certainly focus/hover transitions. When nearly every step is flagged, the report stops telling the agent anything, and the test gets `animationsIdle` after every line.
  - **Fix (in `wait-tracker.js` only):** ignore transitions under ~150 ms, and transitions of only decorative properties (`box-shadow`, `outline`, `border-color`, `background-color`, `color`) on the focused or hovered element. In the report, mark animation-only steps (no requests, nothing covered) as optional, separate from waits that are required.
  - **Test:** a Chrome integration page whose input has a focus `box-shadow` transition. `sendKeys` into it must not be flagged, and a modal fade-in still must be. Check that the generated helper still compiles.

- [ ] **Explain duplicate matches on single-element tools.** *(Runs 1 and 2)*
  - **Problem:** `By.id("jobCode")` matched the search panel's field behind the popup first.
    - Run 1: the click failed blaming a covering `.card-header`, and `waitForClickable id=close-button` spent 15 s on a hidden first match while a visible one existed.
    - Run 2: the click retried 5 s while covered, then failed (S#30). It took 2 inspections (S#31, S#32) to learn the ids were duplicated.
    - Playwright's strict mode caught both duplicates at once (P#23, P#33).
  - **Fix:** keep the action exactly as Selenium does it (first match). Change only the message:
    - **On failure**, when the locator matches more than one element: list each match's state (hidden, disabled, covered and by what, inside or behind an open dialog), say which one the step used, and how to reach the likely target. For example: *"id=jobCode matches 2 elements; #0 is behind the open dialog and covered by div.modal-header, #1 is inside the dialog and clickable. A By.id in the test hits #0 too: scope it (css .modal.show #jobCode) or pass index=1 / visibleOnly=true."*
    - **On success**, always add a one-line note when an `id` locator matched more than one element, because ids are meant to be unique. For other strategies, add it only when the first match is hidden or covered, so rightly ambiguous `text`/`css` locators add no noise.
  - **Where:**
    - A read-only `webdriver/` method (e.g. on `ElementInspector`) that returns the match count and each match's `ClickabilityChecker` state.
    - The message text goes in a `tools/` helper next to `AutoWaitMessages`.
    - Wire it into every single-element tool, the `waitFor*` tools included.
  - **Detail:** count before the action and outside `AutoWaiter.run`, so recorded timings aren't skewed. Only do that when the implicit wait is 0 (the default); otherwise a 0-match count adds another implicit wait to a failing step, so count only after a failure. Never fall back to a different match automatically.
  - **Test:** a unit test with a mocked driver returning 3 elements, the first hidden. A Chrome integration page with two `#dup` inputs, the first under a modal: the click still acts on the first, and the result names the count and the covering element.

- [ ] **`getPageElements`: add `visibleOnly` and shorten long attribute values.** *(Runs 1 and 2)*
  - **Problem:** inline icons came back as full base64 `src`: about 6 KB in Run 1, and about 9 k of Run 2's ~74.5 k output chars (S#21, S#36). One query returned 278 matches whose first 15 were hidden dropdown items (S#19), so the agent had to write narrower XPath. `getPageElements` has no `visibleOnly`, unlike the action tools.
  - **Fix:**
    - Add an optional `visibleOnly` (`ElementMatch.VISIBLE_ONLY_ALL_DESC`), resolved via `tools.locator(...)` / `FilteredBy`.
    - Report both `totalMatches` (unfiltered) and `visibleMatches`, so the duplicate-match signal isn't lost.
    - In `PageSourceInspector`'s `describe()`, replace `data:` values with `data:image/png;base64,…(4.1 KB)` and cap other attribute values at ~200 characters with a marker. Never shorten `id`, `name`, `type`, `role`, `for` or `data-testid`.
  - **Toolset:** `getPageElements` is in `core`, so keep the new parameter's description short and check `ToolsetsServerTest`'s 15% budget.
  - **Test:** `PageSourceInspectorTest` for the plumbing. A Chrome integration page with a few-KB `data:` image and hidden duplicates.

## P2: find locators faster, and catch more of what a test asserts

- [ ] **Search by text, `title`, `alt`, `aria-label` and `placeholder`, and give each match a locator.** *(Run 1)*
  - **Problem:** most of Run 1's calls went to hand-writing XPath for menu items, and the "Add New" icon (`<img title="Add New" alt="Add Button">`, no text) needed a hand-written XPath. Playwright's `browser_find("Supervisor")` returned matches in a few hundred tokens (P#5–P#9).
  - **Decide first:** Run 1 proposed a new `find` tool in `core`. Run 2's analysis argued against it: each core schema is paid for in every chat, and `getPageElements` with `text`/`partialText`, plus `visibleOnly`, covers most of it. Recommended way to do it without a new core tool:
    - Add a `label` strategy to `Locators.toBy()` that matches `aria-label`, `title`, `alt`, `placeholder` or the associated `<label for>` text. Existing `text` locators keep their behaviour.
    - Have `getPageElements` give each match a suggested `By` that is unique (or the shortest that is) and how many elements it matches, e.g. `By.xpath("//a[normalize-space()='Supervisor']")`: unique, or `By.id("jobCode")`: 2 matches.
  - Add the new strategy to the strategy lists in the tool descriptions and the README.

- [ ] **Report URL changes in action results.** *(Run 2)*
  - **Problem:** Playwright's results showed route changes (`→ #/swms/appinfo`, P#4, P#10), and its test turned them into `urlContains` waits. selenium-mcp needed a separate `getCurrentUrl` (S#12), and its test has no URL checks.
  - **Fix:** in `AutoWaiter.run`/`runCoverable`, read `getCurrentUrl()` before the action and after the configured settle. If the URL changed, record it on `WaitRecord`. Add a result line such as: `URL changed to …#/swms/appinfo. In the test: wait.until(ExpectedConditions.urlContains("/swms/appinfo"))`. Strip the query string. Skip the line on `UnhandledAlertException`. Under `NONE` the route may not have changed yet, so say nothing rather than guess.
  - **Test:** `AutoWaiterTest` with a mocked driver that returns two URLs, and a `location.hash` button in `ChromeAutoWaitIntegrationTest`.

- [ ] **Report toasts and alerts that appear during a step.** *(Runs 1 and 2)*
  - **Problem:** the "Saved Successfully" toast covered the popup's icons (S#38) but was gone by the next call (S#39). The test has no locator for the save confirmation and relies on the weaker signal "`#batchNo` disabled". Playwright happened to catch it as `role=alert` (P#29).
  - **Fix:**
    - Add a new page script, e.g. `webdriver/feedback-observer.js`, installed the way the tracker is. Its `MutationObserver` records elements added during the step that match `[role=alert], [role=status], [aria-live], .toast, .alert, .snackbar, .notification, .Toastify__toast`.
    - For each one, record a short description (`ClickabilityChecker.shortDescription` format), its text (≤120 chars), and whether it's still present when the step returns.
    - Report what appeared between steps at the next call too.
    - The result text says it's transient and gives the wait, e.g. `visibilityOfElementLocated(By.cssSelector("[role=alert]"))` right after the action.
  - **Constraints:** keep it out of `wait-tracker.js`. It isn't a wait, and the tracker ships in the `Waits` helper. It must not delay the step's return.
  - **Test:** a Chrome integration button that inserts `<div role="alert">` and removes it after 300 ms, asserting the result reports it as gone, plus a case where it stays.

- [ ] **Mark elements inside or behind an open modal or dialog.** *(Run 1)*
  Detect `.modal.show`, `[role=dialog]` and `<dialog open>`. Mark each element in `getPageElements` as `inModal: true` or `behindModal: true`. The duplicate-match message above should reuse the same detection.

- [ ] **Show a Java line for every step.** *(Run 1)*
  Add the Selenium Java for each action to its result, for example `driver.findElement(By.id("addNew-button")).click(); Waits.afterAction(driver);`. The server already knows the `By` and the wait. Playwright prints the code for every step. Keep results compact: one line, no imports.

## P3: polish

- [ ] **Add an outline view of the page.** *(Run 1)*
  A short indented view of the visible, interactive elements, each with its best locator.
  - Include `role=presentation` images that have an `id`, `title` or `alt`. Playwright's snapshot dropped the plus, save and close icons on this app (P#11–P#14).
  - Give each element a locator, not a ref.
  - Put it in a non-`core` toolset unless it replaces something already in `core`.
- [ ] **Treat pointer-cursor icons as interactive in `getPageElements` trees.** *(Run 2)*
  `ClickabilityChecker.isInteractive` skips `<img>`/`<svg>`/`<span>` with a `title` and `cursor: pointer`, so a descendants tree doesn't flag the save and close icons. It's embedded in the `Waits` helper, so re-check that the helper compiles.
- [ ] **Name a temporary covering element in `isClickable` / `waitForClickable` failures.** *(Run 1)*
  For example: "blocked by toast `.Toastify__toast`, likely transient". Then the agent knows to use `waitForInvisible` on it. Share the selector list with the toast reporting above.
- [ ] **Explain `waitForClickable` timeouts.** *(Run 1)*
  On timeout, report the element's state on the last try: hidden, disabled, or covered (and by which element).
- [ ] **Write `getWaitCodeSnippets`' helper class to a file.** *(Run 2)*
  It was Run 2's largest output (≈13.5 k chars, 18% of the total), and it's copied verbatim.
  - Save `Waits.java` under `.selenium-mcp/` via a new `PageSnapshotFiles.Kind`.
  - Return the path, the setup lines and the usage rules inline, with a note to read the file before merging it with the project's own utilities.
  - Keep it inline when `--selenium.mcp.page-output=inline`.
- [ ] **Don't repeat an unchanged wait report on `closeBrowser`.** *(Run 2)*
  `BrowserTools.pendingReport` repeated the 2.7 k report that `getWaitReport` had returned one call earlier (S#52). Remember the record count at the last `getWaitReport` per session, in `tools/` and not in `webdriver/`, and say "unchanged since getWaitReport (N steps)".
- [ ] **Reduce what the gateway costs.** *(Run 1)*
  Finding the non-`core` tools took one extra `listTools` call per session. Keep `core` small.
- [ ] **Faster settle when nothing happened (low priority).** *(Run 1)*
  If a step's first status check finds no requests and no animations, return straight away instead of waiting out the idle windows. Every step pays at least ~0.8 s today. The recorded `WaitRecord` must be the same either way.

## P4: measure again

- [ ] **Re-run the benchmark once P1 lands, with the caveats in analysis.md §5 fixed:**
  - Call `getStatus` to record the selenium-mcp version.
  - Alternate which MCP runs first, or warm the backend for both.
  - Make sure the sessions can't see each other's findings.
  - Fill in `/context` and `/cost`.
  - Report the same browser and viewport for both.
  - Run the generated tests.
  - Compare steps 1–7 separately from the wait report and close.
