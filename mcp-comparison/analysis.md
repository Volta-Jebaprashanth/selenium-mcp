# selenium-mcp vs playwright-mcp: comparison and improvement backlog

Sources: `handover-selenium-mcp.md` (log entries cited as **S#n**) and `handover-playwright-mcp.md` (**P#n**). Both runs did the same task: on the test app, log in, go to Labor → Supervisor → Current Batches, create a batch (prefix C, status F, job code JOB01), save it, close the popup, search for it, check the row, and write a Selenium Java test. Both used the same model (Claude Opus 5.5 in Claude Code) on the same day. Each run happened once.

The yardstick is the one in `AGENTS.md`: **does it help produce a reliable, maintainable Selenium Java test?** Getting the browser task done faster doesn't count on its own.

---

## 1. Head-to-head

| Metric | selenium-mcp | playwright-mcp | Winner, gap |
| --- | --- | --- | --- |
| **Outcome** | PASS (batch C102314). Test written, not run | PASS (batch C102315). Test written, not run | **Tie** |
| **Wall-clock, whole run** | 177 s | 202 s | **selenium**, −25 s (−12%) |
| Wall-clock, steps 1–7 only | 168 s | 196 s | **selenium**, −28 s (−14%). Both include model thinking time (see §5) |
| **Browser tool calls, total** | 52 | 37 | **playwright**, −15 (−29%) |
| Tool calls, steps 1–7 only | 49 | 37 | **playwright**, −12 (−24%). selenium's step 8 (report, snippets, close) has no Playwright counterpart |
| Calls per step (S / P) | 2/2 · 4/2 · 11/6 · 5/5 · 17/14 · 5/6 · 5/2 · 3/– | | The whole gap is in step 3 (+5, the login-timing recovery S#7–S#10), step 5 (+3) and step 7 (+3, a wrong row XPath S#47) |
| **Failed calls** | 1 (S#30) | 3 (P#12, P#23, P#33) | **selenium**, −2 |
| Unintended / useless results | 3 (S#7, S#39, S#47) | 2 (P#11, P#31) | playwright, −1 |
| Calls wasted in total (failed + useless) | 4 | 5 | **Roughly a tie** |
| **Tool-output characters** | ≈74,500 + 4 screenshots | ≈54,000, no images | **playwright**, −20,500 (−28%) |
| Output chars, steps 1–7 only | ≈55,700 + 4 screenshots | ≈54,000 | **Tie** (±3%). selenium's extra is step 8: snippets 13.5 k, report 2.6 k, close 2.7 k |
| Self-inflicted output bloat | ≈9 k of base64 `src` (S#21, S#36) + an 8.5 k ancestor dump (S#24) | 17.5 k from one over-broad `evaluate` (P#18) | Tie: each run had one bad query, and selenium also had tool-side noise |
| **Tokens / cost** | Not filled in | Not filled in | **No data** (`/context`, `/cost` left as USER TO FILL) |
| **Locator quality** | All 19 locators seen working in the session, as native `By`. Every id ambiguity was found and scoped. Mean self-rated stability 3.6/5 | 5 of 19 are guesses: login fields, menu `<li>`, status menuitem naming, `.loader-icon`. Refs (`e15`…) and `getByRole` don't map to `By`. Every id came from hand-written JS (4 `evaluate` calls, ≈20 k chars). Mean self-rated 3.7/5 | **selenium, large gap.** The ratings look alike, but selenium's are verified and Playwright's include guesses |
| **Wait handling** | Each action reported what it set off and the `Waits.*` call needed (S#2, #13, #17, #22, #37, #44). The login timeout was flagged (S#6). Got a wait report (S#50) and Java helper (S#51) | "The MCP never told me whether it waited." Every wait in its §5 is a guess. No wait reporting at all | **selenium, very large gap** |
| **Generated test quality** | POM, JUnit 5. Waits based on what the session observed. Scoped locators. `Waits.clickable` on the close icon that the toast covered (seen in S#38). Weak spots: no toast locator, so save is confirmed only indirectly (`#batchNo` disabled). `isBatchListed` can only return true or throw a TimeoutException, so a wrong status or job code doesn't produce a clear assertion message | POM, JUnit 5, with good assertions: exactly 1 row, status and job code asserted separately, toast visibility, `urlContains`. Weak spots: guessed login and menu locators. `elementToBeClickable` passes for an element under an overlay, so `close()` risks `ElementClickInterceptedException` while the toast covers it. The `.loader-icon` wait was never seen working | **selenium, moderate gap.** Playwright's test has better assertions, but selenium's waits and locators come from the session instead of guesses |
| Secrets in output | Password not echoed. `sendKeys` returns only the locator (`BrowserTools.java:471`) | Plain-text password echoed in P#3 | **selenium** |

**Overall:** Playwright needed ~25% fewer calls and roughly the same output for the browsing part. selenium-mcp produced a test whose locators and waits come from what the session observed rather than from guesses, which is what the tool is for. Most of Playwright's call savings came from two selenium-side stumbles that the backlog below targets: the login timing in step 3 and an ambiguous id in step 5.

---

## 2. Where Playwright MCP did better, and why

| # | What Playwright did better | Evidence | Useful for Selenium test authoring? | Only helps the browser task? |
| --- | --- | --- | --- | --- |
| P-1 | **An ambiguous locator failed loudly and listed every match.** Strict mode rejected `input#jobCode` (2 matches) and `#batchNumber` (101 matches) and showed each candidate's HTML | P#23, P#33, each fixed in 1 retry. selenium silently used the first `id=jobCode` (behind the modal), retried 5 s while it was covered, then failed (S#30). It took 2 inspections (S#31, S#32) to learn the ids were duplicated | **Yes.** `By.id` in the generated test picks the same wrong first match. Knowing about the duplicates is what makes the test locator correct | The *failing* half is a Playwright safety net that Selenium doesn't have. selenium-mcp must not copy it: an action has to behave like `driver.findElement`. It should **report** the ambiguity instead (backlog #1) |
| P-2 | **Captured the save toast and its role** (`alert "Saved Successfully"`) | P#29. selenium took a screenshot (S#38), but the toast was gone by S#39, so the Selenium test has no toast locator (its assumption 3) | **Yes.** A positive "save succeeded" assertion is better than an indirect signal | Partly luck: P#29 came sooner after the save than S#39 did. Backlog #5 makes it reliable |
| P-3 | **Action results showed the URL change** (`→ #/app/home`, `→ …/currentbatches`) | P#4, P#10. The Playwright test turned these into `urlContains` waits. selenium needed a separate `getCurrentUrl` (S#12) and its test has no URL checks | **Yes.** `ExpectedConditions.urlContains` is a cheap, robust explicit wait and assertion | No (backlog #4) |
| P-4 | **Compact text search** (`browser_find` ~500 chars, `maxResults`) for menus and menuitems | P#5–P#9, P#25 | Partly. selenium already has the `text`/`partialText` strategies and `getPageElements` `limit`, but its run used XPath with `includeAncestors` (≈1 k chars per call). What would really help is filtering out hidden matches (backlog #3) | Partly: it made exploration faster |
| P-5 | **Fewer calls for login** (`fill_form`, 1 call for 2 fields) | P#3 | **No.** `fill` sets the value without keystrokes (Playwright assumption 7). The test uses `sendKeys` anyway | **Yes**, browser task only. Not recommended |
| P-6 | **Login appeared to finish faster** (no recovery calls) | Step 2: 11 s and 2 calls, against selenium's step 2+3 recovery (S#6–S#10) | Not an MCP difference. Playwright ran ~9 min later against a warmed-up backend (see §5), and its click auto-waits for actionability | Playwright's hidden actionability waits are what AGENTS.md forbids copying. The selenium-side fix is better *reporting* of the timeout (backlog #2, #6) |
| P-7 | **Better test assertions** (row count, field-level `assertEquals`) | Playwright test §8 | Yes, but this is the model's authoring choice, not something the MCP provided | – |
| P-8 | **No helper-class payload.** Fewer chars because nothing like `getWaitCodeSnippets` exists | 0 vs 13.5 k (S#51) | The payload is useful. Its *size* in context is the issue (backlog #7) | – |

Not counted as Playwright wins, because they work against test authoring: the accessibility snapshot with refs (refs don't translate to `By`, and it **omitted every icon button**: P#11–P#14, P#17, P#18), and auto-waiting for actionability with no report of it (§5 of the Playwright handover: "every wait is defensive, from guess").

---

## 3. Where selenium-mcp did better: keep these, don't regress them

1. **Wait evidence per step.** Every action said what it set off and named the `Waits.*` call (S#2, #13, #15, #17, #22, #27, #37, #44). `getWaitReport` (S#50) and `getWaitCodeSnippets` (S#51) turned that into code. Playwright had nothing comparable. This is the main reason to use selenium-mcp. (`AutoWaiter`, `AutoWaitMessages`, `WaitCodeGenerator`, `wait-tracker.js`.)
2. **Honest about its own waits.** The login click said the network never went idle and that it carried on anyway (S#6). The covered-click retry said it retried and for how long (S#30). Keep `AutoWaitSettings.NONE` as the default and keep every wait visible.
3. **DOM-level element descriptions with real attributes.** `getPageElements` showed `id`, `class`, `title` and `src` for `<img>` icons, which Playwright's a11y snapshot dropped entirely. `totalMatches`, `visible`, `clickable` and `coveredBy` exposed the duplicate ids and the modal overlay (S#24, S#31). Playwright needed 4 `evaluate` calls (≈20 k chars) to get the same ids.
4. **Native `By` vocabulary end to end.** Locators were given as id/css/xpath and echoed as `By.id:`/`By.cssSelector:` in reports, with Selenium exception names (`element click intercepted`). Translatability was rated 5/5 vs 2/5.
5. **`ClickabilityChecker`'s "not covered" definition.** The selenium test waits out the toast over the close icon with `Waits.clickable`. The Playwright test uses `elementToBeClickable`, which AGENTS.md says passes under an overlay.
6. **Error text that names the cause** (S#30 named the covering `div.modal-header`, rated 5/5).
7. **Compact action results** (~230–420 chars, no inline snapshot), and the password is never echoed.
8. **Small core toolset.** 25 tools listed (22 core + 3 gateway), one `ToolSearch`, and no gateway calls needed.

Any backlog change below must keep these: no new hidden waits, no change to which element an action hits, and no growth of `core` beyond what `ToolsetsServerTest` allows.

---

## 4. Improvement backlog (ranked by impact ÷ effort)

None of these adds a tool, so **nothing new goes in `core`**. Items 1–6 change result text or tool parameters, and item 3 adds one optional parameter to `getPageElements`, which is a core tool. The ranking is a judgement call; impact is estimated from the calls and characters each item would have saved, or the test risk it would have removed, in this run.

| Rank | Item | Impact | Effort |
| --- | --- | --- | --- |
| 1 | Report ambiguous matches on single-element actions | High | S |
| 2 | Don't prescribe a network wait for a step whose network wait timed out | High | S |
| 3 | `getPageElements`: `visibleOnly` filter + shorten `data:` URIs and long attribute values | Medium–High | S |
| 4 | Report URL changes in action results | Medium | S |
| 5 | Report transient feedback elements (toasts/alerts) seen during an action | Medium–High | M |
| 6 | Name the in-flight requests when the network wait times out | High | M |
| 7 | Deliver `getWaitCodeSnippets`' helper class as a file | Medium | S |
| 8 | Don't repeat an unchanged wait report on `closeBrowser` | Low | XS |
| 9 | Treat pointer-cursor icons as interactive in `getPageElements` trees | Low | S |

### 1. Report ambiguous matches on single-element actions

- **Problem.** `click id=jobCode` hit the search-panel input behind the modal. It retried 5 s while that input was covered, then failed (S#30). The agent needed S#31 (201 matches) and S#32 to learn that ids are duplicated across the search panel, the modal and every dropdown item. The same app produced Playwright's two strict-mode failures (P#23, P#33). The generated test's `By.id` would hit the same wrong element without any error.
- **Change.** Keep the action exactly as Selenium would do it (first match). When the locator matches more than one element, add a note to the result, success or failure, such as: `id=jobCode matched 201 elements (2 visible); used the first, which is covered by div.modal-header. A By.id in the test hits the same element: scope it (e.g. css .modal.show input#jobCode) or pass visibleOnly=true.` Always note duplicate **ids**, because they are supposed to be unique. For other strategies, note it only when the first match isn't visible or isn't clickable, so that `text=`/`css` locators that are rightly ambiguous don't add noise.
- **Where.** A new read-only method on `webdriver/Tools`, e.g. `describeMatches(By)` returning total, visible count and the first match's `ClickabilityChecker` state. It could live in `webdriver/ElementInspector.java`. Wire it into `click`, `sendKeys` and `getText` in `tools/BrowserTools.java` (click at lines 419–450) and the `waitFor*` tools in `tools/WaitTools.java`. Put the message text in a `tools/` helper next to `AutoWaitMessages`.
- **Detail.** Count *before* the action, because the DOM changes after it. With a non-zero implicit wait, an extra `findElements` that returns 0 matches would double the wait on a failing step. So count up front only when the session's implicit wait is zero (the default); otherwise count only after a failure. Running it inside `AutoWaiter.run` would skew the recorded timings, so run it outside.
- **Toolset.** No new tool. It is text appended to core tools' results.
- **Verify.** A unit test with a mocked driver returning 3 elements (1st hidden) checks the note's wording, in the style of `ElementInteractorTest`. A Chrome integration test, in the style of `ChromeIntegrationTest`, uses a page with two `#dup` inputs, the first under a modal: assert that the click still acts on the first (same as `By.id`) and that the result names the match count and the covering element.
- **AGENTS.md.** Complies. It doesn't change which element is hit and adds no wait. It must **not** fall back to the visible match automatically, because that would hide exactly what the test would hit.

### 2. Don't prescribe a network wait for a step whose network wait timed out

- **Problem.** For the login click, the auto-wait timed out with 1 request in flight (S#6). Even so, the result and the report (S#50 item 4) said "follow this step with `Waits.afterAction(driver)`". The `Waits` helper throws `TimeoutException` when its condition isn't met (`WaitCodeGenerator.java:68`), so following the advice would make the test fail at 10 s. The agent spotted this and went against the report (selenium handover §5, assumption 2). The cause: `WaitRecord.needsNetworkWait()` is true when `networkTimedOut`, so `AutoWaitMessages.afterAction` (line 100) and `reportLine` go through `followUp` (line 205), which returns a network wait.
- **Change.** When `networkTimedOut`, recommend: `Waits.animationsIdle` if animations ran, then an explicit wait on the element the **next** step needs, with a timeout longer than the time observed, or `ignoreUrls` once the URL is known (item 6). Rephrase the timeout note too. "Background requests (analytics, long polling)" is one explanation. The other is "a slow request the next step depends on", and here that was the real one: login was still in progress at S#7–S#9.
- **Where.** `tools/AutoWaitMessages.java` (`afterAction`, `reportLine`, `followUp`). `WaitRecord.needsWait()` stays true: the step does need *a* wait, just not that one.
- **Toolset.** n/a.
- **Verify.** In `AutoWaitMessagesTest`: a `WaitRecord` with `networkTimedOut=true, pending=1` must not produce `Waits.afterAction`/`Waits.networkIdle` and must mention waiting for the next element. Existing tests for non-timed-out records stay unchanged.
- **AGENTS.md.** Directly enforces "results should translate into test code".

### 3. `getPageElements`: `visibleOnly` filter, and shorten `data:` URIs and long attribute values

- **Problem.** About 9 k of the ~74.5 k output chars were inline base64 `src` (S#21, S#36). S#19 returned 278 matches whose first 15 were all hidden dropdown items, and S#28 and S#31 had the same noise. `getPageElements` has no `visibleOnly` (`tools/PageSourceTools.java:98`), unlike `click`/`elementExists`. In the page script, `describe()` copies every notable attribute unshortened (`webdriver/PageSourceInspector.java:94–119`); only `text` is truncated (120 chars).
- **Change.** (a) Add an optional `visibleOnly` parameter using `ElementMatch.VISIBLE_ONLY_ALL_DESC`, resolved through `tools.locator(...)`/`FilteredBy` as AGENTS.md requires. Report both `totalMatches` (unfiltered) and `visibleMatches`, so the duplicate-id signal from item 1 isn't lost. (b) In `describe()`, replace `data:` values with `data:image/png;base64,…(4.1 KB)`, and cap other attribute values at ~200 chars with a marker. Never shorten `id`, `name`, `type`, `role`, `for` or `data-testid`, because locators are built from them.
- **Where.** `tools/PageSourceTools.java` (parameter), `webdriver/PageSourceInspector.java` (`ELEMENTS_JS`), and `webdriver/Tools.getPageElements` overloads (`Tools.java:237–253`).
- **Toolset.** `getPageElements` is already `core`. One more optional parameter adds a few dozen tokens to every chat's schema. Check that `ToolsetsServerTest`'s 15% budget for core still passes, and keep the compact description short.
- **Verify.** `PageSourceInspectorTest` covers the argument plumbing (it mocks the executor). A Chrome integration test covers the JS: a page with an `<img src="data:…">` of a few KB and hidden duplicates; assert that the output contains the `…(N KB)` marker and that `visibleOnly` drops the hidden matches while `totalMatches` still counts them.
- **AGENTS.md.** Complies. Read-only.

### 4. Report URL changes in action results

- **Problem.** Playwright's results showed the route change (P#4, P#10), and its test turned that into `urlContains` waits. selenium needed `getCurrentUrl` (S#12), and its test has no URL checks.
- **Change.** In `AutoWaiter.run`/`runCoverable`, read `getCurrentUrl()` before the action and again after the configured settle. If it changed, record it, and add a line to the result: `URL changed to …#/app/home. In the test: wait.until(ExpectedConditions.urlContains("/app/home"))`. Catch `UnhandledAlertException` and similar, and skip the line in that case. Strip the query string from what's shown.
- **Where.** `webdriver/AutoWaiter.java` (`run` line 116, `runCoverable` line 128), `webdriver/WaitRecord.java` (new component), `tools/AutoWaitMessages.afterAction`, and a report line in `reportLine`.
- **Toolset.** n/a.
- **Verify.** `AutoWaiterTest` with a mocked driver returning two URLs. In `ChromeAutoWaitIntegrationTest`, a button that sets `location.hash`.
- **AGENTS.md.** Complies. It only observes and adds no wait. Under `NONE` the second URL read happens right after the action, so an SPA route change may not have happened yet. In that case say nothing rather than guess.

### 5. Report transient feedback elements (toasts/alerts) seen during an action

- **Problem.** The "Saved Successfully" toast covered the modal's icons (S#38) but was gone by S#39. The Selenium test therefore has no locator for the save confirmation and relies on "`#batchNo` disabled" (assumption 3), which is weaker. Playwright happened to catch it as `role=alert` (P#29).
- **Change.** A page-side `MutationObserver` records elements added during the step that match `[role=alert], [role=status], [aria-live], .toast, .alert, .snackbar, .notification`: a short description (same format as `ClickabilityChecker.shortDescription`), text (≤120 chars), and whether it is still present when the step returns. Report it as: `Appeared during this step: div.toast[role=alert] "Saved Successfully" (gone again before the step returned). It's transient: in the test, wait for it right after the action: visibilityOfElementLocated(By.cssSelector("[role=alert]"))`. Also show what appeared between steps at the next tool call, since a toast often shows up after the settle.
- **Where.** A **new** resource next to `wait-tracker.js` (e.g. `webdriver/feedback-observer.js`), installed the same way `AutoWaiter` installs the tracker, plus collection in `AutoWaiter` and text in `AutoWaitMessages`. Keep it **out of `wait-tracker.js`**. It isn't a wait, and the tracker is embedded in the `Waits` helper that ships to test projects.
- **Toolset.** n/a.
- **Verify.** Chrome integration test: a button inserts `<div role="alert">Saved</div>` and removes it after 300 ms. Assert that the click result names it and says it's gone. A second case where it stays: "still present".
- **AGENTS.md.** Complies. It only observes. The observer must not delay the step's return.

### 6. Name the in-flight requests when the network wait times out

- **Problem.** "1 request(s) in flight … add their URL to ignoreUrls" (S#6, S#50) gives no URL, so `ignoreUrls` can't be filled in. The agent couldn't tell a background poll from a slow login call, spent 4 calls recovering (S#7–S#10), and hand-rolled a 60 s wait in the test. `wait-tracker.js` counts `pending` but keeps no URLs, and `WaitRecord.pending` is an `int`.
- **Change.** In `wait-tracker.js`, keep a small set of pending request URLs: path only, no query string (which also avoids leaking tokens), at most 5. Return them from `t.status()`. Carry them as `List<String> pendingUrls` on `WaitRecord`, and print them in `AutoWaitMessages` with a ready `ignoreUrls` value. Have the generated `Waits` helper's `TimeoutException` message include them too, so a CI failure says which request never finished.
- **Where.** `src/main/resources/com/voltajeba/selenium/mcp/webdriver/wait-tracker.js`, `webdriver/AutoWaiter.java` (`Status` record line 382, parsing ~291), `webdriver/WaitRecord.java`, `tools/AutoWaitMessages.java`, `webdriver/WaitCodeGenerator.java` (`settle` line 154).
- **Toolset.** n/a.
- **Verify.** `ChromeAutoWaitIntegrationTest` already serves `/api/hang`. Click `#hang` with a short network timeout and assert the result contains `/api/hang`. The same test already compiles and runs the generated helper (lines ~204–233), so extend it to assert that the helper's `TimeoutException` message names `/api/hang`. Update `AutoWaiterTest` for the new `WaitRecord` component.
- **AGENTS.md.** Change the tracker only in the `.js` resource (rule kept), in ES5 the Java 11 helper can carry. **Don't** source the URLs from `NetworkLogFiles`/CDP, even though network capture already tags entries per step: the rule "don't switch auto-waits to CDP network events" exists because the test can't make the same check, and CDP sees requests the tracker doesn't count, so the two would disagree.

### 7. Deliver `getWaitCodeSnippets`' helper class as a file

- **Problem.** S#51 was the largest output of the run (≈13.5 k chars, 18% of the total). The agent copies it verbatim and the handover doesn't repeat it, so it does nothing in context after the first read.
- **Change.** Write `Waits.java` under `.selenium-mcp/` through `PageSnapshotFiles` and return the path, the setup lines and the short usage rules inline. Keep it inline when the server runs with `--selenium.mcp.page-output=inline`. The agent can then copy the file into the test project with its file tools.
- **Where.** `tools/WaitTools.java` (`getWaitCodeSnippets`, line 350), `tools/PageSnapshotFiles.java` (new `Kind`).
- **Toolset.** Stays `core`. Its description shrinks slightly.
- **Verify.** `PageSnapshotFilesTest` for the new kind, and an assertion that the file compiles (`ChromeAutoWaitIntegrationTest` already compiles the helper).
- **AGENTS.md.** Complies. Code still targets the user's project. One trade-off: an agent that never opens the file can't adapt it to the project's existing utilities, so the inline text should say to read it before merging.

### 8. Don't repeat an unchanged wait report on `closeBrowser`

- **Problem.** `closeBrowser` repeated the 2.7 k report that S#50 had returned one call earlier (S#52).
- **Change.** Remember the record count at the last `getWaitReport` per session. If nothing was recorded since then, say "wait report unchanged since getWaitReport (17 steps)".
- **Where.** `tools/BrowserTools.pendingReport` (line 553). Keep the state in `tools/` (e.g. with the session in `BrowserSessions`), not in `webdriver/`.
- **Verify.** `BrowserSessionsTest`-style unit test.
- **AGENTS.md.** Complies. It keeps the safety net for agents that never asked for the report.

### 9. Treat pointer-cursor icons as interactive in `getPageElements` trees

- **Problem.** `img#addNew-button`, `#save-button` and `#close-button` are clickable `<img>`s. With a locator they get state flags, but inside a descendants tree (S#21) `isInteractive` skips them, so a tree view doesn't show which icons are clickable.
- **Change.** In `isInteractive`, also count `img`/`svg`/`span` that have a `title` and `cursor: pointer`.
- **Where.** `ClickabilityChecker.STATE_FN` (`isInteractive`). It is embedded in the generated `Waits` helper, so check that `ChromeAutoWaitIntegrationTest`'s helper compile still passes. `isInteractive` only affects listings, not `Waits.clickable`.
- **Verify.** Chrome integration test with a `<img title=… style="cursor:pointer">` inside a container queried with `includeDescendants`.
- **AGENTS.md.** Complies.

### Considered and rejected

- **Fail on ambiguous locators (Playwright strict mode).** A Selenium test doesn't fail there, so the MCP mustn't either. Item 1 reports instead.
- **Auto-wait for actionability or retry after the login timeout.** These are hidden waits. The default stays `NONE`, and the fix is to report better (items 2, 6).
- **Accessibility snapshot with refs, or `fill_form`.** Refs don't translate to `By`, the snapshot missed the icons, and `fill` skips keystroke events the test's `sendKeys` sends.
- **A new `find` tool.** `getPageElements` with `text`/`partialText` plus item 3 covers it without another core schema.

---

## 5. Caveats: what makes this comparison unfair or noisy

1. **One run each.** Model variance alone could swing calls by ±10 and chars by ±20 k. The biggest outputs on both sides were the model's own over-broad queries (S#24, P#18), not tool behaviour.
2. **Order and app state.** selenium ran first (epoch …2252), Playwright about 9 min later (…2772): batch C102314 was followed by C102315. Login took >10 s for selenium (S#6–S#10) and ~11 s in total, with no recovery, for Playwright. A cold-vs-warm backend could explain the 5-call step-3 gap rather than either MCP.
3. **Independence of the sessions is unknown.** If the Playwright run could see the selenium run's findings (same conversation or memory), it had an advantage: it went straight to `input#status`, the dropdown pattern and JOB01. Nothing in the handovers settles this.
4. **Different scope at the end.** selenium did step 8 (wait report, snippets, close: 3 calls, ≈18.8 k chars, 5 s). Playwright had no equivalent and didn't close the browser. Compare steps 1–7 for like-for-like numbers.
5. **Timings include model thinking.** Both runs measured with `date` calls. Playwright's step 1 (45 s for 2 calls) is mostly thinking. Wall-clock is a weak signal at this sample size.
6. **Images aren't in the char counts.** selenium took 4 viewport screenshots and Playwright none. Their token cost isn't known (`/cost` not filled in), so selenium's real context use is somewhat higher than its char count suggests.
7. **Neither test was run.** "Test quality" is judged on design and evidence, not on a pass. The biggest risks are untested: selenium's indirect save signal and close-under-toast, Playwright's guessed login and menu locators and `elementToBeClickable` under the toast.
8. **Browser setup differs or is unknown.** selenium: headed Chrome, 1920×1080, auto-wait on. Playwright: browser, headless mode and viewport weren't reported. Layout-dependent behaviour (what covers what) may differ.
9. **Self-rated scores.** Locator stability and feedback ratings were given by the same agent that wrote each handover, without a shared rubric. Treat the 3.6 vs 3.7 means as roughly equal, and rely on the verified-vs-guessed distinction instead.
10. **selenium-mcp version not recorded** (`getStatus` not called). The backlog was checked against the code on `main` at `772d237`. If the run used an older npm build, some behaviours may differ.
