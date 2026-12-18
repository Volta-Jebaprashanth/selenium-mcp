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
- **Calls and output.** Playwright made 29% fewer calls in total (37 vs 52), about 25% fewer for the browsing part, and returned about as much output for steps 1–7.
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

## Feasibility review (2026-12-16)

Every item below was checked against the code at `877fb05`. The causes the items name are accurate: the code does what they say. The verdicts:

| Item | Verdict | Effort | Main correction |
| --- | --- | --- | --- |
| P1 Network-timeout advice | Do | S | `getWaitReport` can name the *next* recorded step, which an after-action note can't know |
| P1 Pending request URLs | Do | M | Use `WebDriverWait.withMessage(Supplier)` for the helper's timeout text |
| P1 Animation over-flagging | Do, amended | M | Filter in three places, not one; drop the focus/hover condition; defer "optional" |
| P1 Duplicate matches | Do, amended | L | Check every match with `interactState(el, false)` (no scroll), in one script; needs the modal detection, moved into P1 |
| P1 `getPageElements` `visibleOnly` + shortening | Do, amended | S | Filter in the page, not via `FilteredBy` (278 `isDisplayed` round trips) |
| P1 Inside/behind modal (moved from P2) | Do | S | Prerequisite of the duplicate-match message |
| P2 `label` strategy + suggested `By` | Do | L | Build one `webdriver/LocatorSuggester`; the Java-line item depends on it |
| P2 URL changes | Do | S | No change |
| P2 Toasts/alerts | Do, amended | M | Under `NONE` most toasts appear after the step returns; say so |
| P2 Java line per step | Do, after the suggester | M | `text`/`partialText`/`label`/`index` have no pasteable `By` today; never echo typed text |
| P3 Outline view | Do, after the suggester | M | No change |
| P3 Pointer-cursor icons | Do | S | Check tag + `title` before `getComputedStyle` |
| P3 Name a temporary covering element | Do | S | Shares the toast selector list |
| P3 Explain `waitForClickable` timeouts | Partly done | S | "last covered by" already exists; add the hidden, disabled and not-found cases |
| P3 `Waits.java` to a file | Do | S | No change |
| P3 No repeated report on close | Do | S | No change |
| P3 Gateway cost | Decide or drop | – | Not actionable as written; see the item |
| P3 Faster settle | **Drop** | – | Breaks the `restartIdle` rule that a request started shortly after the action still counts |

**Suggested order.** It follows the dependencies:

1. P1 items 1–3. They are independent and touch only the wait path. **Done.**
2. Modal detection, then `getPageElements`, then duplicate matches. These share one page script. **Done.**
3. `LocatorSuggester`, then the `label` strategy, then the Java line, then the outline view. **Done.**
4. Toasts, then the covering-element names. **Done.**
5. Everything else.

**Cross-cutting rules found in the review:**

- **Keep reporting scripts out of `STATE_FN` and `wait-tracker.js`.** Both ship in the generated `Waits` helper, so anything added to them is paid for in every generated test. Modal detection, toast observation and locator suggestion go in their own script constants in `webdriver/`.
- **One script per question.** Results that need per-element state (duplicate matches, `visibleOnly`, suggestions) should pass the whole element list to one `executeScript` call, not loop over WebDriver calls.
- **Reporting must not change the page.** `interactState(el, true)` scrolls. Only the element the step acts on may be scrolled to, as a click would; every other match is checked with `scroll=false` and reported `offscreen` when its centre is outside the viewport.

## P1: wrong wait advice, and the biggest exploration costs

These come first because they undermine selenium-mcp's main advantage, wait advice the generated test can trust, or because they cost the most calls in both runs.

- [x] **Don't recommend a network wait after a step whose network wait timed out.** *(Run 2)* **Done** in `tools/AutoWaitMessages` (`needsFollowUp`/`networkWaitHelps`); `report()` names the next recorded step.
  - **Bug:** the login click's network wait timed out with 1 request in flight (S#6). The result and the wait report still said `Waits.afterAction(driver)`. The `Waits` helper throws `TimeoutException` when its condition isn't met, so following that advice makes the test fail at 10 s. The agent spotted this and ignored the report.
  - **Cause:** `WaitRecord.needsNetworkWait()` is true when `networkTimedOut`, so `followUp` in `tools/AutoWaitMessages` returns a network wait.
  - **Fix:** when `networkTimedOut`, recommend `Waits.animationsIdle` (if animations ran), then an explicit wait for the element the *next* step needs, with a timeout longer than the time observed. Also rephrase the timeout note: background requests are one explanation, and a slow request the next step depends on is the other (that was the real cause here). `WaitRecord.needsWait()` stays true.
  - **Review:** `afterAction` runs before the next step exists, so it can only say "wait for the element your next step uses". `report()` can do better: the record for step N+1 holds that step's action (e.g. `click By.id: menu`), so the report line can name the element to wait for. Also check that `report()` and the `closeBrowser` report go through the same `followUp` path; today they do (`reportLine` → `followUp`).
  - **Test:** in `AutoWaitMessagesTest`, a record with `networkTimedOut=true, pending=1` must not produce `Waits.afterAction`/`Waits.networkIdle`. The existing cases stay unchanged.

- [x] **Name the requests still in flight when the network wait times out.** *(Runs 1 and 2)* **Done:** `wait-tracker.js` keeps an `inFlight` map and `pendingUrls()`; `WaitRecord.pendingUrls`; `AutoWaitMessages` prints them with a ready `ignoreUrls` value (merged with the session's list); the `Waits` helper's timeout message names them. One deviation: a cross-origin request is shown as host + path, since a bare path like `/g/collect` is useless for `ignoreUrls`.
  - **Problem:** "1 request(s) in flight … add their URL to ignoreUrls" gives no URL, so `ignoreUrls` can't be filled in. In Run 2 the agent couldn't tell a background poll from a slow login call and spent 4 calls recovering (S#7–S#10).
  - **Fix:**
    - In `wait-tracker.js`, keep up to 5 pending request URLs, path only with no query string, so no tokens leak. Return them from `status()`.
    - Carry them as `List<String> pendingUrls` on `WaitRecord` (via `AutoWaiter.Status`).
    - Print them in `AutoWaitMessages` with a ready `ignoreUrls` value.
    - Make the generated `Waits` helper's `TimeoutException` message name them too (`WaitCodeGenerator.settle`), so a CI failure says which request never finished.
  - **Constraints:** change the tracker in the `.js` resource only, in ES5. Don't take the URLs from CDP or `NetworkLogFiles`: the test can't make the same check, and CDP counts requests the tracker doesn't.
  - **Review, how:**
    - Replace the `pending` counter's bookkeeping with a small map of in-flight entries (`id → path`). `started()` returns the id, and `finished(id)` deletes it. Keep `pending` as the map's size, so `networkIdle()` is unchanged.
    - Get the path with `new URL(url, location.href).pathname` inside `try/catch`, falling back to the raw string cut at `?`.
    - `fetch(Request)` already passes `input.url`, so no other change is needed there.
    - In the helper, `new WebDriverWait(...).withMessage(() -> ...)` can run one more script on timeout to read the paths. `withMessage(Supplier)` is in Selenium 4 and Java 8, so it fits the helper's target.
    - `WaitCodeGenerator.codeLines` drops `//` comment lines, so keep comments in the tracker on their own lines, as now.
  - **Test:** `ChromeAutoWaitIntegrationTest` already serves `/api/hang`. Assert that the result and the compiled helper's timeout message both name it. Also update `AutoWaiterTest`.

- [x] **Stop over-flagging animation waits.** *(Runs 1 and 2)* **Done** in `wait-tracker.js`: one `counts(animation)` (infinite, under 150 ms with delay, or a restyle-only `transitionProperty`), used by the start listeners, the end listeners (via `eventCounts`, which falls back to `propertyName`/`elapsedTime` once the transition is gone) and `runningAnimations()`. No focus/hover check, and no "optional" label yet. **Still to do:** re-measure in P4 how many steps are flagged, then decide on the label.
  - **Problem:** the wait report said 17 of 19 actions need a wait in Run 1, and 16 of 17 in Run 2. That includes `sendKeys` into the login fields ("1–2 animations"), which are almost certainly focus/hover transitions. When nearly every step is flagged, the report stops telling the agent anything, and the test gets `animationsIdle` after every line.
  - **Fix (in `wait-tracker.js` only):** ignore transitions under ~150 ms, and transitions of only decorative properties (`box-shadow`, `outline`, `border-color`, `background-color`, `color`) on the focused or hovered element. In the report, mark animation-only steps (no requests, nothing covered) as optional, separate from waits that are required.
  - **Review, the filter must go in three places.** The tracker sees animations in three ways, and filtering only the event would not fix the problem:
    1. the `transitionrun` listener, which increments the count
    2. the `transitionend`/`transitioncancel` listener, which resets `lastAnimation` and so restarts the idle window
    3. `runningAnimations()`, which uses `document.getAnimations()`. That includes CSS transitions (`CSSTransition` objects), so a 200 ms `box-shadow` focus ring still holds `animationsIdle` false and raises `t.animations` through `Math.max`.

    Put the decision in one `counts(animation)` function that works on the `Animation` object. It reads `transitionProperty` and `effect.getComputedTiming().duration`. The event listeners find the matching object through `event.target.getAnimations()` (Chrome 84+, Firefox 75+, Safari 14+).
  - **Review, drop the focus/hover condition.** A decorative-property transition doesn't need a wait on *any* element, and after a click the mouse stays over the clicked element anyway. Filtering on the property alone is simpler and needs no `:hover` checks. Fades and slides use `opacity`/`transform`, which stay counted.
  - **Review, defer "optional".** A modal fade-in is an animation-only step that *does* need a wait: clicks inside a fading modal land on the backdrop. Labelling every animation-only step optional would undo that. Land the filter first, re-measure how many steps are still flagged, and decide on the label afterwards.
  - **Test:** a Chrome integration page whose input has a focus `box-shadow` transition. `sendKeys` into it must not be flagged, and a modal fade-in still must be. Check that the generated helper still compiles.

- [x] **Explain duplicate matches on single-element tools.** *(Runs 1 and 2)* **Done:** `webdriver/MatchInspector` (read-only; `Tools.inspectMatches`) runs one `findElements` on the locator without its `index`/`visibleOnly`. With 2+ matches it runs one script (`STATE_FN` + `MODAL_FN`, `interactState(el, false)`, so nothing scrolls) that returns each match's state, its modal position and a CSS scope for the open modal. `FilteredBy.position()` says which match the step used. `tools/MatchNotes` writes the `[matches]` note and is wired into all 33 single-element tools, the `waitFor*` ones included. The action itself is unchanged and never falls back to another match. Deviations:
  - **Implicit wait.** Instead of skipping the pre-action count when an implicit wait is set, `MatchInspector` sets the implicit wait to 0 for its lookup and restores it, so a 0-match lookup never waits. Notes therefore work with any wait strategy. The cost is two extra timeout calls, made only when an implicit wait is set.
  - **When it inspects.** Actions (`click`, `sendKeys`, `select*`, mouse actions, `uploadFile`, `switchToFrame`, `waitForInvisible`) inspect before the step, outside `AutoWaiter.run`. Read-only queries and the other waits inspect after it: they don't change the page, and the state after a wait is the one the test sees. Every failure inspects again after the step, since the page as it is now explains it. A `NoSuchElementException` on an unfiltered locator is skipped, because nothing matched.
  - **Not shared with `click`'s pre-check.** `ElementInteractor.coveredBy` still runs its own scrolled check. Sharing it would put the inspection inside `AutoWaiter.runCoverable` and make the pre-check scroll other matches. The cost is one extra `findElements` per click, plus a script only when there are 2+ matches.
  - **Likely target.** The first match inside the open dialog that is clickable (else visible), then the first clickable match, then the first visible one. The scoped CSS is offered only for strategies that have a CSS form (`id`, `name`, `css` without commas, a simple `className`, `tagName`). `visibleOnly=true` is suggested only when the target is the first visible match. Up to 5 matches are listed, then a count of the rest and how many of them are clickable.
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
  - **Review:**
    - **Don't scroll.** Check every match with `interactState(el, false)`, which reports `offscreen` instead of scrolling. With `scroll=true`, checking a hidden duplicate further down the page would scroll the page before the real action, which changes what the step does.
    - **One script.** Pass the `findElements` list to a single `executeScript` that returns each match's state and its modal position. Don't make one `check()` call per element.
    - **Reuse `click`'s check.** `click` already checks before acting (`ElementInteractor.coveredBy` → `ClickabilityChecker.check`), so the duplicate count can share that pre-check instead of adding another round trip.
    - **Which locators.** Skip the success note when the caller passed `index`; it chose a match on purpose. Still note it when `visibleOnly` was the only filter, because the test needs a locator that is unique on its own.
    - **Modal detection.** "Inside or behind the open dialog" needs the modal detection from P2. That item is moved here, as the next one.
  - **Test:** a unit test with a mocked driver returning 3 elements, the first hidden. A Chrome integration page with two `#dup` inputs, the first under a modal: the click still acts on the first, and the result names the count and the covering element.

- [x] **Mark elements inside or behind an open modal or dialog.** *(Run 1; moved from P2, since the item above needs it)* **Done:** `webdriver/ModalScope.MODAL_FN` (`findOpenModal()`, `modalPosition(el, modal)`), outside `STATE_FN`. `getPageElements` names the modal in `openModal` and flags matches and interactive tree nodes `inModal`/`behindModal`. Nested candidates count as their outermost; "topmost" is the last one whose centre isn't covered by something outside it, so a top-layer `<dialog>` wins over a Bootstrap modal. `behindModal` means "outside the modal", so a toast layered above it is flagged too; its `clickable`/`coveredBy` still tell the truth. The duplicate-match item can reuse `MODAL_FN` in its one script.
  - Detect `.modal.show`, `[role=dialog]`, `[aria-modal=true]` and `<dialog open>`. Take the topmost one that is visible.
  - Mark each element in `getPageElements` as `inModal: true` or `behindModal: true`.
  - Write it as a separate script constant in `webdriver/`, not in `STATE_FN`, which ships in the `Waits` helper.

- [x] **`getPageElements`: add `visibleOnly` and shorten long attribute values.** *(Runs 1 and 2)* **Done:** `PageSourceInspector.getElements(..., visibleOnly)` passes every match to `ELEMENTS_JS`, which filters on `interactState(el, false).visible` (computed once and reused for the match's flags) and applies `limit` after the filter; the response adds `visibleMatches`, and `truncated` is relative to it. Without `visibleOnly` the call and response are unchanged. `attrValue()` in `describe()` shortens `data:` URLs to `<header>,...(N chars)` and other values to 200 chars + `...(+N chars)`; `id`/`name`/`type`/`role`/`for`/`data-testid` are exempt. It applies to ancestors, siblings and the whole page too. `visibleOnly` without a locator returns a message rather than being ignored. Deviations: the documented difference from the action tools' `visibleOnly` uses `<option>` in a closed `<select>` as its example (not visible here, displayed to Selenium; the integration test asserts both), since the `opacity: 0` example wasn't verified. The `visibleOnly` filter applies to matches only, not to the whole-page tree; filtering hidden subtrees out of the tree is a possible follow-up.
  - **Problem:** inline icons came back as full base64 `src`: about 6 KB in Run 1, and about 9 k of Run 2's ~74.5 k output chars (S#21, S#36). One query returned 278 matches whose first 15 were hidden dropdown items (S#19), so the agent had to write narrower XPath. `getPageElements` has no `visibleOnly`, unlike the action tools.
  - **Fix:**
    - Add an optional `visibleOnly` (`ElementMatch.VISIBLE_ONLY_ALL_DESC`), resolved via `tools.locator(...)` / `FilteredBy`.
    - Report both `totalMatches` (unfiltered) and `visibleMatches`, so the duplicate-match signal isn't lost.
    - In `PageSourceInspector`'s `describe()`, replace `data:` values with `data:image/png;base64,…(4.1 KB)` and cap other attribute values at ~200 characters with a marker. Never shorten `id`, `name`, `type`, `role`, `for` or `data-testid`.
  - **Toolset:** `getPageElements` is in `core`, so keep the new parameter's description short and check `ToolsetsServerTest`'s 15% budget.
  - **Review, filter in the page, not via `FilteredBy`.** `FilteredBy` calls `WebElement.isDisplayed()` once per match. For S#19's 278 matches that is 278 WebDriver round trips, each one running Selenium's `isDisplayed` atom. Instead, pass every match to `ELEMENTS_JS`, filter on the `visible` flag `interactState` already computes, and apply `limit` after filtering. That costs one call and keeps the filter consistent with the `visible` field in the output.
    - Say in the description that this `visible` is the `ClickabilityChecker` definition. The action tools' `visibleOnly` uses Selenium's `isDisplayed`, and the two differ: for example `opacity: 0` is hidden here and displayed to Selenium. Either align them or document the difference.
    - Currently `getPageElements` resolves its locator with `locators.toBy`, not `tools.locator(...)`, so no `FilteredBy` is involved today. Keep it that way.
  - **Review, shortening:** `NOTABLE_ATTRS` also includes `href` and `value`, which the ~200-char cap should cover too. `data:` URLs can appear in `href` as well as `src`.
  - **Test:** `PageSourceInspectorTest` for the plumbing. A Chrome integration page with a few-KB `data:` image and hidden duplicates.

## P2: find locators faster, and catch more of what a test asserts

- [x] **Search by text, `title`, `alt`, `aria-label` and `placeholder`, and give each match a locator.** *(Run 1)* **Done, without a new tool.**
  - **`label` strategy:** `Locators.byLabel` uses the XPath 1.0 union below, with `normalize-space()` on the attributes too, and reports itself as `By.label: X`.
  - **`webdriver/LocatorSuggester`:** `SUGGEST_FN` is a reporting script that needs `MODAL_FN`. `modalScope()` moved there from `MatchInspector`.
    - Candidates, in order: `id`, `name`, `data-testid`, `tag[aria-label|title|alt|placeholder]`, a submit `<input>`'s `value`, `tag` plus up to 2 stable classes, then `//tag[normalize-space()=…]`.
    - If none is unique, each is scoped to the nearest ancestor with a unique id, then to the open dialog. If still none is unique, the candidate with the fewest matches is used.
    - Generated ids and classes (`:r1:`, `css-…`, 4+ digits, mixed hash suffixes) and state classes are skipped.
    - Matches are counted with `querySelectorAll`/`document.evaluate`, for every element in one script call.
  - **`getPageElements`:** each match gets `by` (Java source). When no unique locator was found, it also gets `byMatches` and, if the element isn't the first match, `byIndex`.
  - **Strategy description:** the copied strategy text (11 copies) is now one constant, `ElementMatch.LOCATOR_TYPE_DESC`. `CompactToolListingTest` keeps it within the 200 characters the compact listing shows.
  - **Deviations and follow-ups:**
    - `by` goes on matches only, not on the nodes of a whole-page or descendants tree. That is for the outline view.
    - `MatchNotes` still builds its own scoped CSS for the duplicate-match message. Switching it to the suggester is a follow-up.
    - The Java API `LocatorSuggester.suggest(...)` has no caller in `tools/` yet. The Java-line item is its first.
    - The text candidate skips text holding `&nbsp;`, which XPath's `normalize-space()` doesn't collapse.
  - **Problem:** most of Run 1's calls went to hand-writing XPath for menu items, and the "Add New" icon (`<img title="Add New" alt="Add Button">`, no text) needed a hand-written XPath. Playwright's `browser_find("Supervisor")` returned matches in a few hundred tokens (P#5–P#9).
  - **Decide first:** Run 1 proposed a new `find` tool in `core`. Run 2's analysis argued against it: each core schema is paid for in every chat, and `getPageElements` with `text`/`partialText`, plus `visibleOnly`, covers most of it. Recommended way to do it without a new core tool:
    - Add a `label` strategy to `Locators.toBy()` that matches `aria-label`, `title`, `alt`, `placeholder` or the associated `<label for>` text. Existing `text` locators keep their behaviour.
    - Have `getPageElements` give each match a suggested `By` that is unique (or the shortest that is) and how many elements it matches, e.g. `By.xpath("//a[normalize-space()='Supervisor']")`: unique, or `By.id("jobCode")`: 2 matches.
  - Add the new strategy to the strategy lists in the tool descriptions and the README.
  - **Review:**
    - **One suggester.** Build a `webdriver/LocatorSuggester` that, given an element, produces candidate `By`s and counts their matches in one script (`querySelectorAll` / `document.evaluate`). Candidates go in this order: unique `id`, `name`, `data-testid`, short CSS, then short XPath. The Java-line item, the outline view and the duplicate-match message all need the same thing, so build it once.
    - **The `label` XPath works in XPath 1.0.** It is `//*[@id=//label[normalize-space()=X]/@for] | //label[normalize-space()=X]//*[self::input or self::select or self::textarea] | //*[@aria-label=X or @title=X or @alt=X or @placeholder=X]`. Report it as `By.label: X`, as `TextBy` does.
    - **Naming.** Matching `title`/`alt` under the name `label` stretches the word. Playwright splits these into `getByLabel`, `getByTitle`, `getByAltText` and `getByPlaceholder`. One strategy is cheaper for the `core` schemas. Document exactly which attributes it matches.

- [x] **Report URL changes in action results.** *(Run 2)* **Done:** `AutoWaiter.runCoverable` reads `getCurrentUrl()` before the action and after the settle, and records an `AutoWaiter.UrlChange` (`Tools.getLastUrlChange`) when they differ. `tools/UrlNotes` writes the `[url]` note, appended by `AutoWaitMessages.afterAction`, so every action tool has it.
  - **Condition:** the shortest part of the new URL that the old one didn't contain: the fragment for a hash route (`urlContains("#/swms/appinfo")`), the path otherwise, host + path for another origin. If the old URL already contained it (`#/batch/edit` → `#/batch`), or it is just `/`, `urlToBe(<whole URL>)`. No condition when that URL had a query string or has no host (`about:blank`, `data:`). Timeout 10 s.
  - **Alerts:** the URL isn't read while an alert is open, before or after the action, and after a settle the alert check runs again, since `getCurrentUrl` with an alert open would dismiss it (the unhandled-prompt behaviour), as a page script does. So `AutoWaiter` now asks the driver for an alert before every action, not only when tracking or observing.
  - **Deviations:**
    - Kept off `WaitRecord`: under `NONE` there is no record for most steps, and a URL change isn't a wait the test needs, so it isn't in `getWaitReport` either. It is a separate `UrlChange`, reset at the start of every action, like the feedback.
    - Reported under `NONE` too, when it is seen: a change that happened is a fact. What `NONE` can't say is that the URL *didn't* change, and nothing is said then.
    - The query string is never printed, even when only it changed (the note says so without the value): it can carry search text, tokens or one-time codes.
    - `navigate` says nothing when it lands on the URL it asked for (ignoring a trailing `/` and the query), and reports a redirect, with the condition relative to the requested URL.
    - A failed action records no change.
  - **Follow-up:** a route that changes after a `NONE` step returns could be reported at the next action, as `[feedback]` does, but a window switch between steps would read as a change too.
  - **Problem:** Playwright's results showed route changes (`→ #/swms/appinfo`, P#4, P#10), and its test turned them into `urlContains` waits. selenium-mcp needed a separate `getCurrentUrl` (S#12), and its test has no URL checks.
  - **Fix:** in `AutoWaiter.run`/`runCoverable`, read `getCurrentUrl()` before the action and after the configured settle. If the URL changed, record it on `WaitRecord`. Add a result line such as: `URL changed to …#/swms/appinfo. In the test: wait.until(ExpectedConditions.urlContains("/swms/appinfo"))`. Strip the query string. Skip the line on `UnhandledAlertException`. Under `NONE` the route may not have changed yet, so say nothing rather than guess.
  - **Test:** `AutoWaiterTest` with a mocked driver that returns two URLs, and a `location.hash` button in `ChromeAutoWaitIntegrationTest`.

- [x] **Report toasts and alerts that appear during a step.** *(Runs 1 and 2)* **Done:** `webdriver/FeedbackObserver` + `feedback-observer.js`, reported by `tools/FeedbackNotes` as a `[feedback]` note.
  - **Script:** a `MutationObserver` (child list, text, and `class`/`style`/`hidden`/`open`/`aria-hidden` attributes) records each element matching `FeedbackObserver.SELECTOR` once it is shown with text. That covers an added toast, text put into an existing live region, and a Bootstrap `.toast` that gains `show`. The innermost match wins. "Shown" means it has a size and isn't `visibility: hidden`. Opacity is ignored, since a fading-in toast is still at 0 when its class changes. Up to 20 messages are held, with text cut to 120 chars. It runs inside a function after `STATE_FN` (for `shortDescription`), so nothing leaks into the page. It isn't in `wait-tracker.js` or the `Waits` helper.
  - **When:** `AutoWaiter.runCoverable` calls `beforeStep` (what appeared since the previous step returned, attributed to that step) and `afterStep` (what appeared during the step, after the settle). It does this under every strategy, `NONE` included, and also for failed steps. Each step's feedback is consumed once (`Tools.consumeStepFeedback`), and only if it belongs to the current step.
  - **Installing:** `Page.addScriptToEvaluateOnNewDocument` on Chrome/Edge, registered lazily before the first action and removed on disconnect from an attached browser. Other browsers install it before an action, or after one that loaded a page without it.
  - **Wording:** each message gives its `tag#id.class`, text, time to appear, and "still shown" or "gone after N". The first message also gets a `WebDriverWait ... textToBePresentInElementLocated(By.cssSelector(<id, else the class or role that matched>), <start of its first line>)` and the advice to make a lasting result the main assertion. Messages from after the previous step say "that step's feedback, not this one's". `afterAction` and `failureHint` append the note, so every action tool has it with no per-tool change. A failure can show the toast that covered its target.
  - **Alerts (bug found on the way):** in Chrome, any page script run while a JS alert is open *dismisses* the alert. With tracking on, `AutoWaiter`'s `mark`/`settle` scripts already did that to an alert a click opened, before `acceptAlert` could answer it. `AutoWaiter` now asks the driver (`switchTo().alert()`) before and after each action. While an alert is open, it skips the tracker and observer scripts, and the settle records no wait. An alert that opens *mid*-settle can still be dismissed by a poll. That is pre-existing and rarer, and isn't handled.
  - **Deviations:**
    - The wait timeout is twice the time the message took to appear, and at least 5 s, rather than "short". A short timeout makes the test fail on a slow CI backend, and the lasting-result advice covers flakiness.
    - Messages are reported with the next *action*, not the next call of any tool.
    - On Chrome, a server-rendered `.alert` on a page that loads is reported for the navigation step. That is technically true, and it's kept.
  - **Tests:** `FeedbackNotesTest`, `FeedbackObserverTest` (mocked driver: before/during split, installing, no script while an alert is open, failed steps), and `ChromeFeedbackIntegrationTest`. The integration test covers a toast gone after 300 ms, one that stays, one after a request under `NONE` (reported at the next step) and under a network wait (in its own step), a Bootstrap-style class change, and `acceptAlert` after a click opens an alert under both strategies.
  - **Problem:** the "Saved Successfully" toast covered the popup's icons (S#38) but was gone by the next call (S#39). The test has no locator for the save confirmation and relies on the weaker signal "`#batchNo` disabled". Playwright happened to catch it as `role=alert` (P#29).
  - **Fix:**
    - Add a new page script, e.g. `webdriver/feedback-observer.js`, installed the way the tracker is. Its `MutationObserver` records elements added during the step that match `[role=alert], [role=status], [aria-live], .toast, .alert, .snackbar, .notification, .Toastify__toast`.
    - For each one, record a short description (`ClickabilityChecker.shortDescription` format), its text (≤120 chars), and whether it's still present when the step returns.
    - Report what appeared between steps at the next call too.
    - The result text says it's transient and gives the wait, e.g. `visibilityOfElementLocated(By.cssSelector("[role=alert]"))` right after the action.
  - **Constraints:** keep it out of `wait-tracker.js`. It isn't a wait, and the tracker ships in the `Waits` helper. It must not delay the step's return.
  - **Review:**
    - **Installing.** Install it the way `AutoWaiter.apply` installs the tracker: `Page.addScriptToEvaluateOnNewDocument` on Chrome/Edge, and on other browsers on the first call after a page loads. A navigation loses what it saw.
    - **Under `NONE`.** Under `NONE` the step returns before a toast that follows an API response appears, so it only shows up in the *next* call's result. Say so in that result ("appeared after the previous step"), so the agent doesn't attach it to the wrong step.
    - **Shared selector list.** Keep the selector list in one constant. The covering-element item in P3 uses it too.
    - **Asserting on a transient toast.** The advice should say to wait for it right after the action and keep the wait timeout short. A toast that is gone before the wait starts makes a flaky test, so also suggest the durable signal (the saved row, a disabled field) as the main assertion.
  - **Test:** a Chrome integration button that inserts `<div role="alert">` and removes it after 300 ms, asserting the result reports it as gone, plus a case where it stays.

- [x] **Show a Java line for every step.** *(Run 1)* **Done:** every action result has a `[java]` line, e.g. `driver.findElement(By.id("save")).click(); Waits.networkIdle(driver);`. It covers navigation (`driver.get`, `navigate().back()`, ...), `click`, `sendKeys`, the mouse/key actions (`new Actions(driver)...perform()`), selects (`new Select(...)`), upload and alert answers.
  - **Locator:** `webdriver/LocatorCode` (`Tools.locatorCode`). A plain pasteable strategy is its own answer, via `Locators.javaSource`, and the page isn't touched. For `text`/`partialText`/`label`, `index` and `visibleOnly`, the element is found (implicit wait off, as `MatchInspector` does) and `LocatorSuggester` proposes a `By`. It is used only if the element is that `By`'s *first* match, with `// first of N matches` when it isn't unique. Otherwise the line says `no short Java locator for this element; getPageElements with the same locator gives one`. `visibleOnly` whose first match is the visible one keeps the plain locator.
  - **Timing:** `MatchNotes.by()` looks it up before an action, next to the match check, so it describes the element the step acts on. If the element wasn't there yet (an implicit wait found it later), `MatchNotes.code()` looks it up once more after the step.
  - **Wait:** `tools/StepCode` appends `AutoWaitMessages.followUp` under the same `needsFollowUp` rule as the `[auto-wait]` note. A covered click finds its target with `Waits.clickable(driver, ...)`. A timed-out network wait gets only `// then wait for the element the next step uses, see [auto-wait]`.
  - **Typed text:** `sendKeys` prints `sendKeys(<text>)` (with `clearFirst`: `WebElement field = ...; field.clear(); field.sendKeys(<text>);`). Option text, option values, the upload path and URLs are printed, since the test needs them.
  - **Deviations and follow-ups:**
    - `dragAndDrop` (two locators, no `index`) looks up both locators itself in `ActionsTools`, not through `MatchNotes`.
    - `switchToFrame` and the other frame/window/cookie tools aren't `AutoWaiter` actions, so they have no line.
    - The `Waits` calls assume the agent uses the helper from `getWaitCodeSnippets`, as the `[auto-wait]` note already does.
    - `MatchNotes` still builds its own scoped CSS for the duplicate-match message. It could now reuse `LocatorCode`.

## P3: polish

- [x] **Add an outline view of the page.** *(Run 1)* **Done:** `getPageOutline` in `inspect`, backed by `webdriver/PageOutliner` (`Tools.getPageOutline`).
  - **Script:** one call, `STATE_FN` + `MODAL_FN` + `SUGGEST_FN` + the walk. Each visible interactive element gets `suggestLocator`'s `By` (with `(N matches, index=i)` when not unique). Elements are grouped under `nav`/`header`/`main`/`footer`/`aside`/`form`/`fieldset`/`table`/`dialog` and their ARIA roles (plus menus, tablists, toolbars, listboxes), with the `h1`–`h6` headings above them. Groups with nothing to act on are dropped. Visibility is `interactState(el, false)`, so nothing scrolls.
  - **Icons:** `<img>`/`<svg>` with an id, title, alt or aria-label, whatever their role. A pointer-cursor `<i>`/`<span>` with a title or aria-label also counts, with the attribute checked before `getComputedStyle`. `isInteractive`/`STATE_FN` are unchanged, so the `Waits` helper is too. The P3 item for `getPageElements` trees is still open.
  - **Line:** `kind "name" [= "value"] By [(N matches, index=i)] [flags]`. The name is the aria-label, aria-labelledby, `<label>` (its own words, without a wrapped `<select>`'s options), placeholder, text, alt or title. The value is a field's text or a `<select>`'s chosen option; a password is only flagged `filled`. Flags: disabled, readonly, checked, selected, expanded/collapsed, offscreen, covered by, behind dialog.
  - **Dialog:** with no locator and an open dialog, only the dialog is outlined, and the visible elements behind it are counted. `tagName=body` outlines everything, marking `[behind dialog]`.
  - **Deviations:** the output is text, not JSON, since it is meant to be read; over the inline limit it goes to a `.txt` file (new `PageSnapshotFiles.Kind.PAGE_OUTLINE`, and `format()` now only re-breaks HTML). Native controls' descendants are skipped; a `<div onclick>`/tabindex wrapper's are listed under it. Iframes are listed with a hint to `switchToFrame`, and shadow DOM isn't entered. A locator outlines its first match only.
  - **Tests:** `PageOutlinerTest` (mocked driver: script arguments, parsing, rendering) and two `ChromeIntegrationTest` cases (a page with the Run 1 traps, and `MODAL_PAGE`).
  - **Original item:** a short indented view of the visible, interactive elements, each with its best locator.
  - Include `role=presentation` images that have an `id`, `title` or `alt`. Playwright's snapshot dropped the plus, save and close icons on this app (P#11–P#14).
  - Give each element a locator, not a ref.
  - Put it in a non-`core` toolset unless it replaces something already in `core`.
  - Depends on: `LocatorSuggester` (P2).
- [x] **Treat pointer-cursor icons as interactive in `getPageElements` trees.** *(Run 2)* **Done:** `isPointerIcon(el)` in `PageSourceInspector.ELEMENTS_JS`, used by `serializeDescendants` when `isInteractive` says no. The node gets `pointerIcon: true` plus the usual state flags.
  - **What counts:** an `<img>`/`<svg>` with an id, title, alt or aria-label, or an `<i>`/`<span>` with a title or aria-label (the same names `getPageOutline` uses). It must show `cursor: pointer`, and no ancestor may be `isInteractive`. The attributes are checked before `getComputedStyle`, and the ancestor rule drops icons that only inherit the pointer from a link or button.
  - **Deviation:** `ClickabilityChecker.isInteractive` / `STATE_FN` are unchanged, so the `Waits` helper is byte-identical and nothing needed re-compiling. The check is a reporting script, like `MODAL_FN`. `getPageOutline` keeps its own icon rule, which lists named `<img>`/`<svg>` whatever their cursor.
  - **Tests:** `ChromeIntegrationTest.pageElementTreesFlagPointerCursorIconsAsInteractive` (`ICONS_PAGE`: flagged `img`/`span`/`svg`; unflagged unnamed span, no-pointer img, span inside a link).
  - **Original:** `ClickabilityChecker.isInteractive` skips `<img>`/`<svg>`/`<span>` with a `title` and `cursor: pointer`, so a descendants tree doesn't flag the save and close icons. It's embedded in the `Waits` helper, so re-check that the helper compiles.
  - **Review:** `serializeDescendants` calls `isInteractive` on every node of a whole-page tree. Check the tag and the `title`/`alt`/`id` first, and call `getComputedStyle` only for the few elements that pass. `cursor` is inherited, so every `<span>` inside a link has `cursor: pointer`; the attribute check is what keeps the list short. The helper's `CLICKABLE` script only calls `interactState`, so this change can't alter any wait.
- [x] **Name a temporary covering element in `isClickable` / `waitForClickable` failures.** *(Run 1)* **Done:** `ClickabilityChecker.COVER_FN` (a reporting script outside `STATE_FN`, so the `Waits` helper is unchanged) runs after `interactState` in `check()`. When the element on top is, or is inside, a toast (`FeedbackObserver.SELECTOR`) or a loading indicator (`ClickabilityChecker.LOADING_SELECTOR`) that doesn't also hold the target, `Clickability.cover()` names it. `describe()` and the `waitForClickable` timeout then read e.g. `covered by div.Toastify__toast-body (inside toast div.Toastify__toast, likely transient: wait until invisibilityOfElementLocated(By.cssSelector(".Toastify__toast")) first)`.
  - **Shared CSS:** `locatorCss` moved from `feedback-observer.js` to `FeedbackObserver.CSS_FN`, so a toast gets the same selector in `[feedback]` and here.
  - **Deviations:**
    - Loading indicators are covered too (`[aria-busy=true]`, `[role=progressbar]`, `.loading`, `.loader`, `.spinner*`, `.loading-overlay`, `.blockUI`), since they are the other common temporary cover. A bare `.overlay`/`.backdrop` isn't included, since a modal backdrop stays while the modal is open.
    - Wording is Selenium-only (`invisibilityOfElementLocated`), since `webdriver/` doesn't name MCP tools. The agent maps it to `waitForInvisible`.
    - `click`'s covered retry (`ElementInteractor.coveredBy` → `WaitRecord`) and `getPageElements`/`MatchInspector`'s `coveredBy` are unchanged. The `[auto-wait]` advice there is already `Waits.clickable`, and the `[feedback]` note names the toast.
  - **Tests:** `ClickabilityCheckerTest`; `ChromeIntegrationTest.aToastOverATargetIsNamedWithTheWaitForItToGo` (toast over an icon, a target inside an `.alert`, a modal backdrop) and the updated overlay test.
  - Original: for example: "blocked by toast `.Toastify__toast`, likely transient". Then the agent knows to use `waitForInvisible` on it. Share the selector list with the toast reporting above.
- [x] **Explain `waitForClickable` timeouts.** *(Run 1)* **Done:** `WaitHelper.ClickableCondition` replaces the anonymous condition and records why every try failed, not only the covered one. The timeout message ends `(last check: <reason>)`, where the reason is one of: `no element matched`, `found but not displayed`, `displayed but disabled`, what `STATE_FN` adds when Selenium passed the element (`zero-size, visibility:hidden or opacity:0`; `aria-disabled="true" or inside an [inert] element`), `covered by …` (with the toast/loading-indicator wait from `COVER_FN`), or `replaced in the DOM (stale)`. A successful check clears it.
  - **Same condition as before:** it runs `findElements(locator).get(0)` → `isDisplayed` → `isEnabled` → `ClickabilityChecker.check`, which is what `elementToBeClickable` + the covered check did. It only changes the message, so the `Waits` helper and its `clickable` wait are unchanged.
  - **Duplicate matches:** nothing to add. `MatchNotes.failure` already appends the `[matches]` note to the `waitForClickable` timeout (asserted in `aDuplicateIdIsExplainedWithoutChangingWhichMatchTheStepUses`).
  - **Deviation:** the covered case now reads `(last check: covered by …)` instead of `(last covered by …)`, so every reason has the same prefix.
  - **Tests:** `WaitHelperTest` (each reason, last check wins, success clears it); `ChromeIntegrationTest.aClickableTimeoutSaysWhyTheLastCheckFailed` (disabled, missing, hidden) and the updated overlay and toast tests.
  - Original: on timeout, report the element's state on the last try: hidden, disabled, or covered (and by which element).
  - **Review, partly done.** `WaitHelper.waitForClickable` already appends "(last covered by …)" to the timeout message. What's missing is the case where `elementToBeClickable` returned null first: not found, hidden or disabled. In that case the condition records nothing. Record the last reason in each branch. With duplicate matches, add the count from the duplicate-match helper.
- [x] **Write `getWaitCodeSnippets`' helper class to a file.** *(Run 2)* **Done:** `PageSnapshotFiles.Kind.WAITS_HELPER` is a fixed-name kind (`Waits.java`, overwritten by each save) written by `saveCode`. `getWaitCodeSnippets` keeps the source line, usage rules and setup inline and returns the file's path, size, and a note to read it before merging it with the project's own wait utilities (rule 5). `WaitTools` now takes `PageSnapshotFiles`.
  - **Deviations:**
    - The file's first line is `// Add your test project's package line here.`, so it says where the package goes and still compiles as-is.
    - If the folder can't be written, the helper comes inline, as `deliverIfLarge` does: too long beats no answer. The failure is logged, not reported.
    - With two sessions, the file holds the strategy of whichever session called last. The note says so.
  - **Tests:** `WaitToolsTest` (file vs inline, overwrite, the saved file compiles, unwritable folder) and `PageSnapshotFilesTest.codeGoesToAFileNamedAfterItsClassThatEachSaveOverwrites`.
  - **Original:** it was Run 2's largest output (≈13.5 k chars, 18% of the total), and it's copied verbatim.
  - Save `Waits.java` under `.selenium-mcp/` via a new `PageSnapshotFiles.Kind`.
  - Return the path, the setup lines and the usage rules inline, with a note to read the file before merging it with the project's own utilities.
  - Keep it inline when `--selenium.mcp.page-output=inline`.
  - **Review:** `PageSnapshotFiles` names files `<prefix>-<timestamp>.<ext>`. A Java file must be named after its public class, so either write a fixed `Waits.java` (overwritten each time) or tell the agent to rename the file when copying it. The fixed name is simpler.
- [x] **Don't repeat an unchanged wait report on `closeBrowser`.** *(Run 2)* **Done:** `getWaitReport` stores the report text it returned in `tools/BrowserSessions` (`rememberWaitReport`/`lastWaitReport`, keyed by the session's `Tools`, forgotten on close, prune, `closeAll` and `clear=true`). `BrowserTools.pendingReport` builds the report as before and, when it equals the stored one, returns only `The session's wait report is unchanged since getWaitReport returned it (N of M recorded step(s) need a wait); closing discards it.`
  - **Deviation:** the comparison is on the report text, not the record count. A count misses a `setAutoWait` change, which rewrites the strategy line and the follow-up waits, and a `clear` followed by the same number of new steps.
  - **Tests:** `BrowserSessionsTest.aRememberedWaitReportIsForgottenWithItsSession`; `ChromeAutoWaitIntegrationTest.closingPointsToAnUnchangedReportInsteadOfRepeatingIt` (unchanged, changed by a later step, and a real `closeBrowser`).
  - Original: `BrowserTools.pendingReport` repeated the 2.7 k report that `getWaitReport` had returned one call earlier (S#52). Remember the record count at the last `getWaitReport` per session, in `tools/` and not in `webdriver/`, and say "unchanged since getWaitReport (N steps)".
- [ ] **Reduce what the gateway costs.** *(Run 1)* **Decide or drop.**
  Finding the non-`core` tools took one extra `listTools` call per session. Keep `core` small.
  - **Review:** "keep `core` small" is already a rule in AGENTS.md, so as written this item has nothing to do. The one concrete option is to list every non-core tool name, by toolset, in the server instructions. That saves the `listTools` call, but it costs a few hundred tokens in *every* chat, which is the cost toolsets exist to avoid. One call per session is probably cheaper. Close the item unless P4 shows `listTools` costing more than one call.
- [x] ~~**Faster settle when nothing happened.**~~ *(Run 1)* **Dropped in review.**
  The proposal: if the first status check finds no requests and no animations, return at once instead of waiting out the idle windows (~0.8 s a step).
  - **Why it can't keep the `WaitRecord` the same:** the idle window *is* the measurement. `restartIdle` starts the window when the wait begins precisely so that "a request an action sets off a moment later still counts": a debounced search box, a `setTimeout` fetch, a React effect after render. A first check at ~0 ms sees nothing for all of these. The record would say "no wait needed", the generated test would have no wait, and it would fail in CI. That is the very failure this server exists to prevent.
  - **If speed matters:** the user can lower `networkIdleMillis`/`animationIdleMillis` with `setAutoWait`, which is visible and lands in the generated helper too.

## P4: measure again

- [ ] **Re-run the benchmark once P1 lands, with the caveats in analysis.md §5 fixed:**
  - Call `getStatus` to record the selenium-mcp version.
  - Alternate which MCP runs first, or warm the backend for both.
  - Make sure the sessions can't see each other's findings.
  - Fill in `/context` and `/cost`.
  - Report the same browser and viewport for both.
  - Run the generated tests.
  - Compare steps 1–7 separately from the wait report and close.
