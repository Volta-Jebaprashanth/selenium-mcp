# selenium-mcp (after the fixes) vs playwright-mcp: comparison and backlog

## Sources

- **S#n**: `mcp-comparison-after-fix/handover-selenium-mcp.md`, run on 21 Dec 2026.
- **P#n**: `mcp-comparison/handover-playwright-mcp.md`, run on 16 Dec 2026. Playwright was not re-run.
- **S1#n**: `mcp-comparison/handover-selenium-mcp.md`, the selenium-mcp run before the fixes, 16 Dec.

## What I checked beyond the handovers

- **Server build.** `.mcp.json` points at the jar for commit `7f1c4a8`. The only changes since then are a Spring Boot version bump and one removed import, so the current source is what ran.
- **Network log of the run** (`.selenium-mcp/network/20261221-100007-359_default.001.jsonl`), cited as **NET**.
- **Local reproduction**, cited as **REPRO**. I opened a small local HTML page with the same server build and default tracking settings. The test app was not touched.
- **Compilation.** Both generated tests compile with `javac --release 11`, Selenium 4.51.0 and JUnit 5.10.3. Neither has been run.

**The yardstick** is AGENTS.md: does it help produce a reliable, maintainable Selenium Java test?

## Summary

- **selenium-mcp gives the better test material**, by a wide margin on waits and a clear one on locators. Playwright still explores with fewer calls and less output.
- **The fixes improved the output's quality more than its cost.** Failed-click recovery, URL waits and slow-login advice now work. Steps 1-7 still took the same time as before (169 s vs 168 s) and returned about 11% more text.
- **Two shipped features did not deliver in this run.** Toast reporting missed the one toast that mattered and flagged "Loading..." nine times. `getPageOutline` was never used, because it isn't in the tool list.
- **Four small fixes come first** (backlog 1-4). They fix or expose code that already exists.

---

## 1. Head-to-head

Like-for-like numbers use steps 1-7. Step 8 (wait report, snippets, close) has no Playwright equivalent.

| Metric | selenium-mcp | playwright-mcp | Winner and gap |
| --- | --- | --- | --- |
| **Outcome** | PASS, batch C104312 | PASS, batch C102315 | **Tie** |
| **Wall-clock, steps 1-7** | 169 s | 196 s | **selenium**, -27 s (-14%). Weak signal, see section 5 |
| Wall-clock, as reported | 300 s, includes writing the test and handover | 202 s, excludes them | Not comparable |
| **Tool calls, steps 1-7** | 43 | 37 | **playwright**, -6 (-14%) |
| Tool calls, total | 46 | 37 | **playwright**, -9 (-20%) |
| **Failed calls** | 1 (S#7) | 3 (P#12, P#23, P#33) | **selenium**, -2 |
| Calls that worked but missed their purpose | 2 by its own count (S#14, S#33), plus S#15, marked "partly" | 2 (P#11, P#31), plus P#16, marked as mixed | **Tie** |
| **Output characters, steps 1-7** | ~60,700 | ~54,400 | **playwright**, -6,300 (-10%) |
| Output characters, total | ~66,800, plus `Waits.java` (19,111) read from disk | ~54,400 | **playwright**, -12,400 (-19%) |
| Screenshots (not in the counts) | 8 | 0 | **playwright** |
| **Tokens / cost** | Not filled in | Not filled in | **No data** |
| **Locator quality** | All elements located live with native Selenium strategies. About 5 suggestions had to be rewritten by hand, and 4 forms in the test are untested variants. Mean self-rating 4.1/5 | Refs and `getByRole` don't map to `By`. Login fields, menu `<li>`, option naming and the spinner are guesses. Ids came from hand-written JavaScript. Mean self-rating 3.7/5 | **selenium**, clear gap |
| **Wait handling** | Reported per step, with the `Waits` call to use. Two gaps: the toast and the late suggestion request | No wait information. Its own section 5 calls every wait defensive | **selenium**, very large gap |
| **Generated test** | Compiles. Waits come from observation, assertions are separate, and the close icon uses a covered-aware wait. Weak: a 3 s quiet period and no toast assertion | Compiles. Good assertions, including the toast. Weak: guessed locators, and `close()` is likely to fail (below) | **selenium**, moderate gap |
| Secrets in results | Password not echoed (S#5) | Password echoed in plain text (P#3) | **selenium** |

**Why Playwright's `close()` is likely to fail.** Its `save()` waits until the toast is visible, and `close()` then uses `elementToBeClickable`, which ignores covering elements. S#32 shows the toast on top of the close button, so the click would probably throw `ElementClickInterceptedException`. The selenium test's `Waits.clickable(CLOSE, 15 s)` waits the toast out.

### Did the fixes help? (selenium-mcp before and after)

| Metric | Before (S1) | After (S) | Change |
| --- | --- | --- | --- |
| Tool calls, steps 1-7 | 49 | 43 | -6 |
| Time, steps 1-7 | 168 s | 169 s | none |
| Output characters, steps 1-7 (sum of the log) | ~54,600 | ~60,700 | **+11%, worse** |
| Output characters, step 8 | 18,800 | 6,070 | -68% |
| Screenshots | 4 | 8 | **+4, worse** |

| Shipped fix | Seen working? |
| --- | --- |
| Don't prescribe a network wait after a timeout | **Yes.** S#6 warned against `networkIdle`, and the test follows it |
| Name the in-flight requests | **Partly shown.** S#6 reported 6 in flight, and NET shows exactly 6 application calls following a 6.4 s login request. The handover doesn't quote the names |
| Report URL changes | **Yes.** S#13, now a `urlContains` wait in the test |
| `visibleOnly` and shortened attributes | **Yes.** Used in S#11, S#15, S#20 and S#43, with no base64 noise reported |
| Save `Waits.java` to a file | **Yes.** 2,600 characters instead of 13,500 (S#45) |
| Short report on `closeBrowser` | **Yes.** 170 characters instead of 2,700 (S#46) |
| Explain duplicate matches | **Not exercised.** The agent scoped `jobCode` from the start, so no click hit the wrong field |
| **Report toasts** | **No.** Missed the save toast (S#31, S#34). See backlog 1 and 2 |
| **`getPageOutline`** | **Never used.** Zero gateway calls. See backlog 3 |

---

## 2. Where Playwright MCP did better, and why

| # | What | Evidence | Useful for Selenium test authoring | Only helps the browser task |
| --- | --- | --- | --- | --- |
| 1 | **Captured the save toast with its role and text** | P#29 found `alert "Saved Successfully"`, and its test asserts it. S#31 didn't mention the toast, and it was gone by S#33 | **Yes.** It confirms the save and exposes a covering element the test must wait for | - |
| 2 | **Cheap first look at a page** | `find` cost ~500 characters per menu item (P#5, P#7, P#9). S#9, S#15 and S#20 cost ~31,900 together, 48% of the run's output | **Yes, indirectly.** Less noise makes the right locator easier to pick. selenium-mcp already has the tool, but the agent couldn't see it | Part of the gain is only speed |
| 3 | **Suggested or accepted `input#batchNumber`-style locators early** | P#33's error listed the matches and P#34 fixed it in one retry. S#36 suggested a class matching 9 elements | **Yes.** `tag#id` is short and stable, and the saved S#14 dump confirms one `input` among 101 elements with that id | The hard failure itself is Playwright's strict mode, which Selenium lacks. Don't copy it |
| 4 | **Fewer calls to confirm state** | Playwright took no screenshots. selenium took 8, and S#24 and S#32 were the first sight of the generated number and the toast | **Partly.** A value the app fills in needs a wait in the test | Checking that a menu opened (S#28) is browser-task only |
| 5 | **One call for the login form** | P#3 `fill_form` | **No.** `fill` skips the keystrokes the test's `sendKeys` sends | **Yes** |
| 6 | **No recovery needed around waits** | No `wait_for` call in 37 | **No.** Playwright waits silently, so every wait in its test is a guess | **Yes.** AGENTS.md rules this out |

---

## 3. Where selenium-mcp did better: keep these

1. **Wait evidence for each step** (S#2, S#6, S#10, S#13, S#18, S#25, S#31, S#40), then `getWaitReport` and `getWaitCodeSnippets`. Playwright has nothing like it.
2. **Honest timeout advice.** S#6 said the network was still busy and warned against `networkIdle`. NET confirms login work ran for about 13 s, so the default wait would have failed the test.
3. **Icon buttons are visible.** S#17 found `addNew-button` through the DOM. Playwright's snapshot left out the plus, save and close icons (P#11, P#13, P#17).
4. **Native `By` output and `[java]` lines.** No refs to translate.
5. **"Clickable" means not covered.** This is what makes the selenium test's `close()` safe.
6. **Late effects are attributed to the right step.** S#39 linked a late spinner to the typing in S#37. Backlog 5 builds on this.
7. **URL changes become `urlContains` waits** (S#13).
8. **Passwords are never echoed** (S#5).
9. **Small default tool list.** `core` is 14,493 characters, 13.9% of the full list (measured).

No item below may add a hidden wait, change which element an action hits, or turn a Selenium failure into a pass.

---

## 4. Improvement backlog

Ranked by impact against effort. XS is under an hour of developer work, S is up to a day, M is a few days. These are judgement calls.

Paths are shortened: `tools/` and `webdriver/` are under `src/main/java/com/voltajeba/selenium/mcp/`, page scripts are under `src/main/resources/com/voltajeba/selenium/mcp/webdriver/`, and tests are under `src/test/java/com/voltajeba/selenium/mcp/`.

| Rank | Item | Impact | Effort | Toolset effect |
| --- | --- | --- | --- | --- |
| 1 | Toast observer misses toasts nested in an animated wrapper | High | XS | None |
| 2 | Stop reporting loading spinners as feedback to assert | High | S | None |
| 3 | Make `getPageOutline` discoverable | High | XS-S | Move to `core`, +558 characters |
| 4 | Better `by` suggestions: `tag#id`, no whole-container text | High | S | None |
| 5 | Wait report: include late effects, and drop "need no wait" | High | XS + M | None |
| 6 | Say how long an explicit wait took | Medium | XS | None |
| 7 | Say which controls a visible toast covers | Medium | M | None |
| 8 | Report fields the app filled in during a step | Medium | M | None |
| 9 | Report the server and browser version | Low | XS | None |

### 1. Toast observer misses toasts nested in an animated wrapper

- **Problem.** The save toast was on screen in S#32, but neither S#31 nor the next action (S#34) reported it. The test therefore has no toast assertion.
- **Cause, reproduced.** REPRO used an outer `div.notification` holding a `[role=alert]`, where the outer element starts as `visibility: hidden` and is revealed by a class change. The click result had no `[feedback]` line, although the toast was visible straight after. The same toast without the hidden start was reported.
  - When the wrapper's class changes, `onMutations` queues only `target.closest(FEEDBACK_SELECTOR)`, which is the wrapper.
  - `consider()` then skips the wrapper because a visible message sits inside it. The inner message is never queued.
- **How sure is the link to the test app?** The nested shape is confirmed by Playwright's saved snapshot and the `.notification-container` in S#33. The hidden start is inferred, because nobody captured the app's CSS.
- **Change.** In `onMutations`, for an attribute change, also queue the matching elements inside the changed element. The "innermost wins" rule then picks the right one.
- **Affected.** `feedback-observer.js`.
- **Verify.** Add a case to `tools/ChromeFeedbackIntegrationTest` with a nested toast revealed by a class change on its wrapper. The existing class-change test has no nested message, which is why it passes. Then confirm on the test app.
- **AGENTS.md.** No conflict. Reporting only, and it isn't part of the `Waits` helper.

### 2. Stop reporting loading spinners as feedback to assert

- **Problem.** "Loading..." advice came back on 9 results (S#6, S#13, S#22, S#25, S#29, S#31, S#34, S#39, S#40). REPRO shows the wording: a `role=status` spinner gets a `textToBePresentInElementLocated(..., "Loading...")` wait. **That is harmful in a test**, because the spinner can disappear before the wait starts.
- **Side effect.** `FeedbackNotes.of` gives advice only for the first message, so a spinner can take the advice slot from a real toast.
- **Change.** Classify a message as a loading indicator when it matches `ClickabilityChecker.LOADING_SELECTOR` or its text is only "Loading" or "Please wait".
  - Never suggest waiting for it to appear.
  - Mention it once per session, with `invisibilityOfElementLocated` as a supplement to the outcome wait.
  - Give the advice for the first message that isn't a loading indicator.
  - Keep reporting a spinner that starts after the previous step returned, because that is evidence for item 5.
- **Affected.** `webdriver/FeedbackObserver.java` (a `kind` on `Message`), `feedback-observer.js`, `tools/FeedbackNotes.java`.
- **Verify.** `FeedbackNotesTest`: a spinner gives no `textToBePresent` advice, and a spinner followed by a toast gives the toast's. Add a spinner to `ChromeFeedbackIntegrationTest`.
- **AGENTS.md.** No conflict. It enforces "results should translate into test code".

### 3. Make `getPageOutline` discoverable

- **Problem.** The agent wanted "the visible controls on this page" and tried `getPageElements` with `visibleOnly` and no locator. That is the run's only failed call (S#7). It fell back to the whole page (S#9, 11,000 characters), then S#15 (7,400) and S#20 (13,500). `getPageOutline` does exactly this job but is in `inspect`, so it wasn't listed.
- **Why it would have helped.** It lists named icons, so the plus icon missed by S#15 should appear. With a dialog open it lists only the dialog. In REPRO it described the page in 10 lines.
- **Change.**
  1. In the S#7 error, point to `getPageOutline`, and to `callTool` when it isn't listed.
  2. Move it from `inspect` to `core`.
  3. Say in the server instructions: outline first, then `getPageElements` for details.
- **Cost.** Measured against the run's jar: `core` grows from 14,493 to about 15,051 characters, **from 13.92% to 14.46%** of the full list. That passes the 15% limit but leaves little room. AGENTS.md asks that a core tool be needed by almost every session, and a first look at a page is.
- **Affected.** `tools/Toolsets.java`, `tools/PageSourceTools.java` (line 151), `src/main/resources/application.properties`, and the README toolset table.
- **Verify.** `ToolsetsServerTest` (15% limit, and its count of 25 listed tools becomes 26) and `ToolsetsTest`. Repeat the benchmark to see whether agents use it.
- **AGENTS.md.** Some tension with keeping `core` small. If you prefer not to spend the budget, do steps 1 and 3 only.

### 4. Better `by` suggestions

- **Problem.** About five suggestions were rewritten by hand:
  - **Duplicate ids.** S#36 suggested a class matching 9 elements, and S#20 one matching 21, where `input#batchNumber` and `.modal.show input#jobCode` work. REPRO shows the same.
  - **Container text.** S#42 suggested `//tr[normalize-space()='C104312View & EditDelete...']`, and S#23 did the same for a menu. That breaks when any cell changes.
- **Change**, in `suggestCandidates`:
  1. After the bare id, add `tag#id`. The existing dialog scoping then gives `.modal.show input#jobCode`.
  2. Offer whole-text XPath only when the element has no element children, or is itself a button, link, option or similar.
  3. For a table row, offer a row found by a short unique cell or button text, such as `//tr[.//button[normalize-space()='C104312']]`. This is optional.
- **Affected.** `webdriver/LocatorSuggester.java` (`SUGGEST_FN`). `getPageElements`, `getPageOutline` and the `[java]` lines all use it.
- **Verify.** `ChromeIntegrationTest`: an input sharing its id with menu buttons, inside and outside a dialog, and a row with several cells. `LocatorSuggesterTest` mocks the driver, so it can't cover the script.
- **AGENTS.md.** No conflict.

### 5. Wait report: include late effects, and drop "need no wait"

- **Problem.** `getWaitReport` ends with "Steps not listed ... need no wait" (`AutoWaitMessages.java:177`), which was wrong for typing the batch number (S#37). NET shows a suggestion request **starting 1.1 s after that step returned** and the last one finishing at about 4.5 s. The 500 ms idle window had already passed. REPRO confirms it: a request about 2 s after typing never appears in the report.
- **Effect on the test.** The agent had to infer a 3 s quiet period, which adds 3 s to every run and may still be wrong.
- **Change, part A (XS).** Reword to: "Steps not listed set off nothing before they returned. A delayed request (search-as-you-type) can still follow."
- **Change, part B (M).** At the start of the next action, before `mark()` resets the counters, read the tracker's request count. If it grew since the previous step, add the late requests to that step's record. Report them like this: "2 requests started after this step returned. `Waits.networkIdle` can miss them, so wait for their result, for example the suggestion option."
- **Naming the requests.** NET also shows monitoring calls (`/api/v2/rum`) arriving late, so a bare count would mislead. Naming them needs a short list of recent paths in `wait-tracker.js`, like the existing `pendingUrls`.
- **Affected.** `tools/AutoWaitMessages.java`, `webdriver/AutoWaiter.java`, `webdriver/WaitRecord.java`, `wait-tracker.js`.
- **Verify.** `AutoWaitMessagesTest` for the wording, `AutoWaiterTest` for the late count, and `ChromeAutoWaitIntegrationTest` with a debounced input. That last class also compiles the generated helper.
- **AGENTS.md.** Needs care:
  - Use the page tracker, **not** the network log, because the test can't make a CDP-based check.
  - Change the tracker only in the `.js` file, since it ships in `Waits`.
  - Don't make the session wait longer to catch late requests. Report them afterwards.
  - Skip the read while an alert is open. A page load resets the counters, so say nothing in that case.

### 6. Say how long an explicit wait took

- **Problem.** S#8 waited for the Labor menu with a 60 s limit and returned "Element is now clickable." The agent couldn't size the test's timeout and kept 60 s.
- **Change.** Return the elapsed time, for example "Element is now clickable (waited 3.2 s)", and suggest a test timeout with some headroom.
- **Affected.** `tools/WaitTools.java`: `waitForVisible`, `waitForClickable`, `waitForInvisible` and `waitForPresent`.
- **Verify.** `WaitToolsTest`, or `ChromeIntegrationTest` with an element that appears after a delay.
- **AGENTS.md.** No conflict. It reports a wait the agent asked for. Mention that the time excludes any wait made by the previous step.

### 7. Say which controls a visible toast covers

- **Problem.** The toast covered the close button (S#32), but it had gone by S#34. A test runs faster and would hit it. The wait report doesn't mention it.
- **Change.** When a message is still shown as a step ends, check which visible controls have their centre under it. Add: "it covers `#close-button`; use `Waits.clickable` before clicking it". Carry it into the wait report.
- **Affected.** `webdriver/FeedbackObserver.java`, `feedback-observer.js`, `tools/FeedbackNotes.java`, `tools/AutoWaitMessages.java`. `STATE_FN` already gives `coveredBy`.
- **Depends on** item 1. Without it, this toast isn't seen at all.
- **Verify.** `ChromeFeedbackIntegrationTest` with a toast over a button, and one that covers nothing.
- **AGENTS.md.** No conflict. The click behaves as before, and the script stays out of the `Waits` helper.

### 8. Report fields the app filled in during a step

- **Problem.** The app generated the batch number when the prefix lost focus. No result said so, and it took S#24 and S#30 to find it. NET shows the cause: `get-next-seq1`, sent by the click on the status field (S#22).
- **Change.** Compare the visible fields before and after an action, and report the ones the action didn't target: "`#batchNo` changed from empty to `C104312`. In the test, wait for its value." Limit it to 5, and never show a password field.
- **Affected.** A new collaborator in `webdriver/`, called from `AutoWaiter`, with its text in `tools/`.
- **Verify.** A Chrome integration test with a field filled after a request, plus a password field that must not appear.
- **AGENTS.md.** Two constraints: skip it while an alert is open, and treat other values as possibly sensitive. It adds a script call around every action, so measure the cost first. This is the least certain item.

### 9. Report the server and browser version

- **Problem.** No selenium-mcp run could state its version, which makes runs hard to compare. `getStatus` returns the fixed text "Uptime: 99.9%", which isn't measured (`tools/SystemTools.java`).
- **Change.** Add the server version to `getStatus`, remove the made-up uptime, and add the browser version to the `openBrowser` result.
- **Affected.** `tools/SystemTools.java`, `tools/BrowserTools.java`.
- **Verify.** A unit test for `getStatus` and an assertion in `ChromeIntegrationTest`.
- **AGENTS.md.** Read the version from `spring.ai.mcp.server.version`. Don't hard-code it.

### Considered and rejected

- **Fail when a locator is ambiguous**, as Playwright's strict mode does. A Selenium test wouldn't fail there.
- **Wait longer by default, or retry**, to catch late requests or slow logins. These are hidden waits.
- **Click with JavaScript when a toast covers the target.** It hides a failure the test will have.
- **Allow `visibleOnly` without a locator.** `getPageOutline` already answers that need with less output.
- **Accessibility snapshot, refs or `fill_form`.** They don't translate to Selenium, and the snapshot missed the icons.

---

## 5. Caveats

1. **One run each.** Differences of a few calls or 10% in output are within what model variance could cause. The wait and locator findings are sturdier, because the code, the network log or the reproduction confirms them.
2. **Different days.** Playwright ran on 16 Dec and selenium-mcp on 21 Dec, with different data and server load. Playwright was not re-run.
3. **Login speed varies a lot.** NET shows about 13 s for login work in this run. In a partial selenium session two minutes earlier, the follow-up calls started more than 33 s after the login step ended. Playwright's whole login step took 11 s.
4. **That earlier partial session** (09:58, stopped after the plus icon) isn't mentioned in the handover. It may have warmed up the app. Whether the agent learned anything from it is unknown.
5. **The selenium run was not blind.** AGENTS.md was loaded in its context, as its handover says.
6. **The fixes were designed from this same flow.** A different app would be a fairer test of them.
7. **Different scope.** selenium's total includes step 8 and writing the files. Playwright's excludes writing and skips closing the browser.
8. **Timings include model thinking.** Playwright's step 1 took 45 s for 2 calls.
9. **Character counts are estimates.** The selenium handover states +/-20%, which is larger than the 10% gap in steps 1-7. The 8 screenshots aren't counted, so its real context use is higher.
10. **No token or cost data** for either run.
11. **Neither test was run.** They compile, but the pass and fail predictions here are reasoning, not results.
12. **Self-ratings** have no shared scale. Rely on verified versus guessed instead.

**Best next step for the comparison:** run both generated tests several times, then repeat each MCP run at least three times on the same day, on this app and one other.

**Private data:** the internal QA address and test username in the new selenium handover were replaced with placeholders, as in the earlier handovers.
