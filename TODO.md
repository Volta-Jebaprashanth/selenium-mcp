# TODO: Selenium MCP improvements

Open work only. It comes from the selenium-mcp run of 21 Dec 2026, made after the first round of fixes, compared with the Playwright MCP run of 16 Dec. Playwright was not re-run.

- **Analysis:** [mcp-comparison-after-fix/analysis.md](mcp-comparison-after-fix/analysis.md)
- **Call log of the new run:** [mcp-comparison-after-fix/handover-selenium-mcp.md](mcp-comparison-after-fix/handover-selenium-mcp.md). S#n below is a call number in it.
- **Playwright's call log:** [mcp-comparison/handover-playwright-mcp.md](mcp-comparison/handover-playwright-mcp.md) (P#n).
- **Finished items**, with their design notes, are in this file's git history (`git show ea3e31a:TODO.md`) and in [CHANGELOG.md](CHANGELOG.md).

The causes below were checked against the code at `ea3e31a`. Anything not confirmed is marked as such.

## Where things stand

- **Better than Playwright, keep:** wait evidence per step, `By` locators and `[java]` lines, "clickable" meaning not covered, icon buttons, URL waits, passwords never echoed.
- **Still behind Playwright:** more calls (43 vs 37) and about 10% more output for steps 1–7, and it missed the save toast that Playwright caught.
- **Two shipped features didn't deliver:** toast reporting missed the one toast that mattered (items 1 and 2), and `getPageOutline` was never used (item 3).

## Rules for every item

Read [AGENTS.md](AGENTS.md) first. Change what the server **reports**, not what it **does**: a step must still fail where plain Selenium fails.

- **No hidden waits**, retries, JavaScript clicks or automatic fallback to another match.
- **Keep reporting scripts out of `STATE_FN` and `wait-tracker.js`.** Both ship in the generated `Waits` helper. Item 5 is the one exception, because it extends the tracker itself.
- **One script per question**, not one WebDriver call per element. Reporting must not scroll or change the page.
- **Run no page script while a JavaScript alert is open.** It dismisses the alert.
- **Each item needs** tests next to the existing ones, a CHANGELOG entry, and a README update if a tool's behaviour changes.

## Overview

Do 1–4 first: they are small, and they fix or expose code that already exists.

| # | Item | Impact | Size | Depends on |
| --- | --- | --- | --- | --- |
| 1 | Toast observer misses nested toasts | High | XS | – |
| 2 | Don't suggest asserting on loading spinners | High | S | – |
| 3 | Make `getPageOutline` discoverable | High | S | – |
| 4 | Better `by` suggestions | High | S | – |
| 5 | Wait report: late effects | High | XS (A), M (B) | – |
| 6 | Say how long an explicit wait took | Medium | XS | – |
| 7 | Say which controls a visible toast covers | Medium | M | 1, 2 |
| 8 | Report fields the app filled in | Medium | M | – |
| 9 | Report server and browser versions | Low | XS | – |

## P1: fix what shipped but didn't deliver

- [ ] **1. Report toasts nested in a wrapper that is revealed later.** *(S#31–S#34)*
  - **Problem:** the "Saved Successfully" toast was on screen in S#32, but neither S#31 nor S#34 reported it. The generated test has no toast assertion. Playwright found it as `role=alert` (P#29).
  - **Cause:** in `feedback-observer.js`, an attribute change queues only `target.closest(FEEDBACK_SELECTOR)`, which looks upwards. When a `.notification` wrapper is revealed, only the wrapper is queued, and `consider()` then skips it because a visible message sits inside it. The inner message is never queued. The analysis reproduced this on a local page.
  - **Not confirmed:** that the test app reveals its toast this way. The nesting was seen there, but the hidden start is inferred.
  - **Fix:** in `onMutations`, for an attribute change, also queue the matching elements inside the changed element. This also covers a wrapper that doesn't match the selector itself, such as `.notification-container`.
  - **Watch for:**
    - A class change on `<body>` (Bootstrap's `modal-open`) will now queue every message on the page. Where the observer was installed after the page loaded (Firefox, attached browsers), an old, already visible `.alert` must not be reported as new.
    - A toast whose reveal is itself a CSS transition may still count as hidden when the mutation fires, and nothing looks at it again. Test this case too. If it fails, re-check the hidden candidates in `take()`.
  - **Test:** `ChromeFeedbackIntegrationTest`: a nested toast revealed by a class change on its wrapper, the same with a transition, and an old alert that stays unreported when `<body>` changes class. Then confirm on the test app.

- [ ] **2. Don't suggest asserting on loading spinners.** *(S#6, S#13, S#22, S#25, S#29, S#31, S#34, S#39, S#40)*
  - **Problem:** a `role=status` spinner gets a `textToBePresentInElementLocated(..., "Loading...")` wait. That is harmful in a test, because the spinner can be gone before the wait starts. It came back on 9 results. `FeedbackNotes.of` also gives advice only for the first message, so a spinner can take that place from a real toast.
  - **Fix:**
    - Give `FeedbackObserver.Message` a `kind`. A message is a loading indicator when it matches `ClickabilityChecker.LOADING_SELECTOR`, or when its text is only "Loading" or "Please wait" (with or without dots). The text rule is needed because `LOADING_SELECTOR` doesn't match a plain `role=status`.
    - Never suggest waiting for one to appear. Suggest `invisibilityOfElementLocated`, in addition to the wait for the step's outcome, and only once per session.
    - Give the advice for the first message that isn't a loading indicator.
    - Still report a spinner that starts after the previous step returned. It is evidence of a late effect (item 5).
  - **Where:** `webdriver/FeedbackObserver.java`, `feedback-observer.js`, `tools/FeedbackNotes.java`. `FeedbackNotes` is static, so keep "already said" per session in `tools/BrowserSessions`, as the last wait report is.
  - **Test:** `FeedbackNotesTest`: a spinner alone gets no `textToBePresent` advice, and a spinner followed by a toast gets the toast's. Add a spinner to `ChromeFeedbackIntegrationTest`.

- [ ] **3. Make `getPageOutline` discoverable.** *(S#7, S#9, S#15, S#20)*
  - **Problem:** the agent wanted the visible controls on the page and called `getPageElements` with `visibleOnly` and no locator, the run's only failed call. Its fallbacks (S#9, S#15, S#20) cost about 31,900 characters, roughly half the run's output. `getPageOutline` does this job, but it is in `inspect`, so it wasn't in the tool list.
  - **Fix:**
    1. Point to `getPageOutline` in the `visibleOnly` error (`PageSourceTools.java:151`), and to `callTool` for when it isn't listed.
    2. Move it from `inspect` to `core` in `tools/Toolsets.java`.
    3. In the server instructions (`application.properties`), say: outline first, then `getPageElements` for details.
  - **Cost:** the analysis measured `core` growing from 13.92% to 14.46% of the full list. The limit is 15%, so little room is left for another `core` tool. If that is too much, do steps 1 and 3 only.
  - **Test:** `ToolsetsServerTest` (25 listed tools becomes 26, and the 15% limit), `ToolsetsTest`, and the error text asserted in `ChromeIntegrationTest`. The instructions for `all` must still not mention toolsets. Update the README toolset table (`core` 23, `inspect` 14).

- [ ] **4. Suggest better `by` locators.** *(S#20, S#23, S#36, S#42)*
  - **Problem:** about five suggestions had to be rewritten by hand.
    - **Repeated ids:** S#36 suggested a class matching 9 elements and S#20 one matching 21, where `input#batchNumber` and `.modal.show input#jobCode` work.
    - **Container text:** S#42 suggested `//tr[normalize-space()='C104312View & EditDelete…']`, and S#23 did the same for a menu. That breaks when any cell changes.
  - **Fix**, in `suggestCandidates` (`webdriver/LocatorSuggester.java`):
    1. Add `tag#id` right after the bare id. The existing scoping then also tries it inside the dialog. Escape the id with `CSS.escape`.
    2. Offer whole-text XPath only when the element has no element children, or is itself a button, link, option or similar.
    3. Optional: for a table row, offer a row found by a short unique cell or button text, e.g. `//tr[.//button[normalize-space()='C104312']]`.
  - **Watch for:** after step 2, a row or container with no other candidate gets no `by` at all. That is better than a brittle one, but `getPageElements`, `getPageOutline` and the `[java]` line must all handle it.
  - **Test:** `ChromeIntegrationTest`: an input sharing its id with menu buttons, inside and outside a dialog, and a row with several cells. `LocatorSuggesterTest` mocks the driver, so it can't cover the script.

- [ ] **5. Include late effects in the wait report.** *(S#37, S#39, S#44)*
  - **Problem:** `getWaitReport` says steps not listed "need no wait" (`AutoWaitMessages.java:177`). That was wrong for typing the batch number: the network log shows a suggestion request starting 1.1 s after the step returned, when the 500 ms idle window had already passed. The agent had to guess a 3 s quiet period, which slows every test run and may still be wrong.
  - **Part A, wording (XS):** "Steps not listed set off nothing before they returned. A delayed request (search-as-you-type) can still follow."
  - **Part B, detection (M):** at the start of the next action, before `mark()` resets the counters, read the tracker's request count. If it grew since the previous step, add the late requests to that step's record. Report: "2 requests started after this step returned. `Waits.networkIdle` can miss them, so wait for their result, e.g. the suggestion option."
    - Name the requests, since monitoring calls also arrive late and a bare count would mislead. This needs a short list of recent paths in `wait-tracker.js`, built with the existing `shortUrl()`.
    - A page load replaces the tracker, so counts from before and after it can't be compared. Recognise a new tracker and say nothing in that case.
    - The last step has no next action. Do the same read when `getWaitReport` or `closeBrowser` builds the report.
  - **Constraints:** use the page tracker, not the network log, because the test can't make a CDP-based check. Change the tracker only in the `.js` file. Don't make the session wait longer to catch late requests. Skip the read while an alert is open.
  - **Where:** `tools/AutoWaitMessages.java`, `webdriver/AutoWaiter.java`, `webdriver/WaitRecord.java`, `wait-tracker.js`.
  - **Test:** `AutoWaitMessagesTest` for the wording, `AutoWaiterTest` for the late count and a page load in between, and `ChromeAutoWaitIntegrationTest` with a debounced input.

## P2: tell the agent more about each step

- [ ] **6. Say how long an explicit wait took.** *(S#8)*
  - **Problem:** `waitForClickable` waited for the Labor menu with a 60 s limit and returned only "Element is now clickable." The agent couldn't size the test's timeout, so it kept 60 s.
  - **Fix:** return the elapsed time, e.g. "Element is now clickable (waited 3.2 s)", and suggest a test timeout with some headroom. Mention that the time doesn't include waiting done by the previous step. Time only the wait itself, not the duplicate-match check around it.
  - **Where:** `tools/WaitTools.java`: `waitForVisible`, `waitForClickable`, `waitForInvisible`, `waitForPresent`.
  - **Test:** an element that appears after a delay, in `ChromeIntegrationTest`.

- [ ] **7. Say which controls a visible toast covers.** *(S#32, S#34)*
  - **Problem:** the toast covered the close button, but it had gone by the time the agent clicked. A test runs faster and would hit it. The wait report doesn't mention it.
  - **Fix:** when a message is still shown as a step ends, check which visible controls have their centre under it, and add: "it covers `#close-button`; use `Waits.clickable` before clicking it". Carry this into the wait report.
  - **Where:** `webdriver/FeedbackObserver.java`, `feedback-observer.js`, `tools/FeedbackNotes.java`, `tools/AutoWaitMessages.java`. `STATE_FN` already gives `coveredBy`.
  - **Test:** `ChromeFeedbackIntegrationTest` with a toast over a button, and one that covers nothing.

- [ ] **8. Report fields the app filled in during a step.** *(S#22, S#24, S#30)*
  - **Problem:** the app generated the batch number when the prefix field lost focus. No result said so, and it took a screenshot and an extra read to find out. The test needs a wait for that value.
  - **Fix:** compare the visible fields before and after an action, and report the ones the action didn't target: "`#batchNo` changed from empty to `C104312`. In the test, wait for its value." List at most 5.
  - **Measure first:** it adds script calls around every action. This is the least certain item, so drop it if the cost is noticeable.
  - **Constraints:** never show a password field, and treat other values as possibly sensitive. Skip it while an alert is open.
  - **Where:** a new collaborator in `webdriver/`, called from `AutoWaiter`, with its text in `tools/`.
  - **Test:** a Chrome integration test with a field filled after a request, and a password field that must not appear.

- [ ] **9. Report the server and browser versions.**
  - **Problem:** no benchmark run could state its server version. `getStatus` returns a fixed "Uptime: 99.9%", which isn't measured (`SystemTools.java:13`).
  - **Fix:** put the server version in `getStatus`, remove the made-up uptime, and add the browser version to the `openBrowser` result. Read the version from `spring.ai.mcp.server.version`; don't hard-code it.
  - **Test:** a unit test for `getStatus`, and an assertion in `ChromeIntegrationTest`.

## P3: small follow-ups from the first round

Not raised by the new run. Pick them up when working nearby.

- [ ] **Use one source for scoped locators.** `MatchNotes.innerCss` still builds its own CSS for the duplicate-match message. Reuse `LocatorSuggester`/`LocatorCode`, best done after item 4.
- [ ] **Report a URL that changes after a `NONE` step returned**, at the next action, as `[feedback]` does. A window switch between steps must not read as a URL change.
- [ ] **Don't dismiss an alert that opens while a step settles.** A settle poll is a page script, so it can still dismiss that alert. This is rare.

## P4: measure again

- [ ] **Run the generated tests.** Both compile, but neither has been run, so the pass and fail predictions are only reasoning. Run each several times.
- [ ] **Repeat the benchmark after items 1–5:**
  - Run each MCP at least three times on the same day, alternating which goes first, on the test app and on one other app. The fixes were designed from the test app's flow.
  - Run outside this repository, so AGENTS.md isn't in the agent's context, and don't let sessions see each other's findings.
  - Record the server version (item 9), browser version, viewport, `/context` and `/cost`.
  - Compare steps 1–7 separately from the wait report and close.
- [ ] **Check in that run:**
  - The save toast is reported, and the test asserts it.
  - The agent uses `getPageOutline`, and output for steps 1–7 falls below the ~60,700 characters of this run. It rose 11% after the first round.
  - Fewer screenshots are needed. This run took 8, up from 4.
  - The duplicate-match note helps when a click hits the wrong element. It is shipped and tested, but this run never triggered it.

## Closed without more work

- **"Optional" label for animation-only waits.** Not needed. After the filter, 12 of 18 steps were flagged, down from 16 of 17, and typing into the login fields no longer is.
- **Cheaper gateway.** The run made no gateway calls. The real problem was that the agent didn't know what was behind it, which is item 3.

## Considered and rejected

- **Failing on ambiguous locators**, as Playwright's strict mode does. A Selenium test wouldn't fail there.
- **Longer default waits or retries** to catch late requests or slow logins. These are hidden waits.
- **JavaScript clicks through a covering toast.** They hide a failure the test will have.
- **`visibleOnly` without a locator** in `getPageElements`. `getPageOutline` answers that with less output.
- **Accessibility snapshots, refs and `fill_form`.** They don't translate to Selenium, and the snapshot missed the icon buttons.
- **Returning early when the first check sees no activity.** The idle window is what catches a request that starts shortly after the action.
