# TODO: Selenium MCP improvements

Open work, plus items ticked off since the last run. It comes from the selenium-mcp run of 21 Dec 2026, made after the first round of fixes, compared with the Playwright MCP run of 16 Dec. Playwright was not re-run.

- **Analysis:** [mcp-comparison-after-fix/analysis.md](mcp-comparison-after-fix/analysis.md)
- **Call log of the new run:** [mcp-comparison-after-fix/handover-selenium-mcp.md](mcp-comparison-after-fix/handover-selenium-mcp.md). S#n below is a call number in it.
- **Playwright's call log:** [mcp-comparison/handover-playwright-mcp.md](mcp-comparison/handover-playwright-mcp.md) (P#n).
- **Finished items**, with their design notes, are in this file's git history (`git show ea3e31a:TODO.md`) and in [CHANGELOG.md](CHANGELOG.md).

The causes below were checked against the code at `ea3e31a`. Anything not confirmed is marked as such.

## Where things stand

- **Better than Playwright, keep:** wait evidence per step, `By` locators and `[java]` lines, "clickable" meaning not covered, icon buttons, URL waits, passwords never echoed.
- **Still behind Playwright:** more calls (43 vs 37) and about 10% more output for steps 1–7, and it missed the save toast that Playwright caught.
- **Two shipped features didn't deliver:** toast reporting missed the one toast that mattered (items 1 and 2), and `getPageOutline` was never used (item 3). Both are fixed since, but not yet confirmed in a new run.

## Rules for every item

Read [AGENTS.md](AGENTS.md) first. Change what the server **reports**, not what it **does**: a step must still fail where plain Selenium fails.

- **No hidden waits**, retries, JavaScript clicks or automatic fallback to another match.
- **Keep reporting scripts out of `STATE_FN` and `wait-tracker.js`.** Both ship in the generated `Waits` helper. Item 5 is the one exception, because it extends the tracker itself.
- **One script per question**, not one WebDriver call per element. Reporting must not scroll or change the page.
- **Run no page script while a JavaScript alert is open.** It dismisses the alert.
- **Each item needs** tests next to the existing ones, a CHANGELOG entry, and a README update if a tool's behaviour changes.

## Overview

Items 1–9 and the P3 follow-ups are done. Next is P4: measure again.

| # | Item | Impact | Size | Depends on |
| --- | --- | --- | --- | --- |
| 1 | Toast observer misses nested toasts (done, confirm on the test app) | High | XS | – |
| 2 | Don't suggest asserting on loading spinners (done) | High | S | – |
| 3 | Make `getPageOutline` discoverable (done, confirm in the next benchmark) | High | S | – |
| 4 | Better `by` suggestions (done, confirm in the next benchmark) | High | S | – |
| 5 | Wait report: late effects (done, confirm in the next benchmark) | High | XS (A), M (B) | – |
| 6 | Say how long an explicit wait took (done, confirm in the next benchmark) | Medium | XS | – |
| 7 | Say which controls a visible toast covers (done, confirm in the next benchmark) | Medium | M | 1, 2 |
| 8 | Report fields the app filled in (done, confirm in the next benchmark) | Medium | M | – |
| 9 | Report server and browser versions (done) | Low | XS | – |

## P1: fix what shipped but didn't deliver

- [x] **1. Report toasts nested in a wrapper that is revealed later.** *(S#31–S#34)*
  - Fixed in `feedback-observer.js` (see [CHANGELOG.md](CHANGELOG.md)) and tested on local pages: nested toasts, transitions, and old alerts when `<body>` changes class.
  - [ ] Confirm on the test app that the save toast is reported. That it reveals its toast this way was only inferred. Save a batch there and check for a `[feedback]` line with "Saved Successfully".

- [x] **2. Don't suggest asserting on loading spinners.** *(S#6, S#13, S#22, S#25, S#29, S#31, S#34, S#39, S#40)*
  - Fixed in `feedback-observer.js`, `FeedbackObserver` and `FeedbackNotes` (see [CHANGELOG.md](CHANGELOG.md)) and tested on local pages.
  - After the first time in a session, a spinner that comes and goes within a step isn't mentioned. One still shown when the step ends, or that started after the previous step returned, still is: item 5 needs it.

- [x] **3. Make `getPageOutline` discoverable.** *(S#7, S#9, S#15, S#20)*
  - Moved to `core`, named first in the server instructions, and pointed to by `getPageElements` (see [CHANGELOG.md](CHANGELOG.md)).
  - `core` is now 14.37% of the full list (14,969 of 104,151 characters). The limit is 15%, so little room is left for another `core` tool.
  - [ ] Confirm in the next benchmark that the agent uses it (see P4).

- [x] **4. Suggest better `by` locators.** *(S#20, S#23, S#36, S#42)*
  - Fixed in `LocatorSuggester` (see [CHANGELOG.md](CHANGELOG.md)) and tested on local pages: `tag#id` for repeated ids, no whole-container text, and table rows found by one button, link or cell.
  - Text is still offered when it is a single piece, even inside a child, so a menu's `<li><i></i><span>Labor</span></li>` keeps its locator.
  - [ ] Confirm in the next benchmark that fewer suggestions are rewritten by hand (about 5 in this run).

- [x] **5. Include late effects in the wait report.** *(S#37, S#39, S#44)*
  - Fixed in `wait-tracker.js`, `AutoWaiter`, `WaitRecord` and `AutoWaitMessages` (see [CHANGELOG.md](CHANGELOG.md)) and tested on local pages with a debounced input.
  - Only requests that start within 5 s of the step are put down to it (`AutoWaiter.LATE_WINDOW_MILLIS`). An agent often takes longer than that to choose its next step, and polling or monitoring calls made meanwhile would flag nearly every step.
  - [ ] Confirm in the next benchmark that typing the batch number is listed with its suggestion request, and that the test waits for the suggestion rather than a 3 s quiet period.

## P2: tell the agent more about each step

- [x] **6. Say how long an explicit wait took.** *(S#8)*
  - Fixed in `WaitTools` (see [CHANGELOG.md](CHANGELOG.md)) and tested on local pages with elements that appear, become clickable and go after a delay.
  - The suggested timeout is twice the wait, rounded up to 5 s and at least 10 s. Time before the call isn't counted, and the result says so.
  - [ ] Confirm in the next benchmark that the test's login timeout comes from the measured wait.

- [x] **7. Say which controls a visible toast covers.** *(S#32, S#34)*
  - Fixed in `FeedbackObserver`, `AutoWaiter`, `FeedbackNotes` and `AutoWaitMessages` (see [CHANGELOG.md](CHANGELOG.md)) and tested on local pages.
  - It counts the controls `getPageOutline` would list, so icon buttons are included. The wait report puts it under the step that showed the toast, also with no wait strategy.
  - A toast that appears after the last action, with no action following, isn't seen by the wait report.
  - [ ] Confirm in the next benchmark that saving a batch reports the toast over `#close-button`.

- [x] **8. Report fields the app filled in during a step.** *(S#22, S#24, S#30)*
  - Fixed in `FieldObserver`, `AutoWaiter`, `FieldNotes` and `AutoWaitMessages` (see [CHANGELOG.md](CHANGELOG.md)) and tested on local pages, including a number filled in after a request.
  - Measured in headless Chrome: 14–19 ms more per click (about 75–90 ms without it), nearly the same for 20 and 1,000 fields, so it was kept.
  - The suggested wait doesn't contain the value, because a generated number differs on the next run.
  - Not compared: checkboxes, radio buttons, and fields that only just became visible. A field filled after the last action, with no action following, isn't seen.
  - [ ] Confirm in the next benchmark that `#batchNo` is reported without a screenshot, and that the test waits for its value.

- [x] **9. Report the server and browser versions.**
  - Fixed in `SystemTools`, `BrowserSession` and `BrowserTools` (see [CHANGELOG.md](CHANGELOG.md)). `connectToBrowser` and `launchDebugBrowser` report the browser version too.
  - A jar built locally reports `<revision>` from `pom.xml` (e.g. `2.0-SNAPSHOT`), the same for every commit. For a benchmark on a local build, also record the commit.

## P3: small follow-ups from the first round

Not raised by the new run.

- [x] **Use one source for scoped locators.**
  - `MatchNotes.innerCss` is gone. `MatchInspector` asks `LocatorSuggester` for the likely target's locator, and offers it only if it is unique (see [CHANGELOG.md](CHANGELOG.md)).
- [x] **Report a URL that changes after a `NONE` step returned**, at the next action, as `[feedback]` does.
  - Fixed in `AutoWaiter` and `UrlNotes` (see [CHANGELOG.md](CHANGELOG.md)), under every wait strategy, and tested on local pages, including a tab switch.
  - If the next action finds no element, its failure reports the change, since the page having moved on is often why.
  - A change after the last action, with no action following, isn't seen, and `getWaitReport` doesn't list URL changes.
- [x] **Don't dismiss an alert that opens while a step settles.**
  - Fixed in `AutoWaiter`, `WaitRecord` and `AutoWaitMessages` (see [CHANGELOG.md](CHANGELOG.md)). A delayed alert on a local page stayed open 30 times of 30, against 0 of 30 before.
  - The check and the script are two driver calls, so an alert that opens between them is still dismissed, more often on a busy machine (up to 2 of 5 with several browsers running). The result then says so.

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
