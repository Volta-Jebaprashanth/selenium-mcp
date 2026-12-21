# selenium-mcp after fix round 2: comparison and backlog

## Sources

| Cited as | Run | File |
| --- | --- | --- |
| **T#n** | selenium-mcp after fix round 2, 21 Dec 2026 (14:39) | `mcp-comparison-after-fix-2/handover-selenium-mcp.md` |
| **S#n** | selenium-mcp after fix round 1, 21 Dec (10:00) | `mcp-comparison-after-fix-1/handover-selenium-mcp.md` |
| **S1#n** | selenium-mcp, initial run, 16 Dec | `mcp-comparison/handover-selenium-mcp.md` |
| **P#n** | playwright-mcp, 16 Dec, not re-run | `mcp-comparison/handover-playwright-mcp.md` |

**What I checked beyond the handovers:**

- **Build.** `.mcp.json` points at the jar for commit `a9addec`, which has all nine fixes from the previous backlog.
- **NET:** the network log this run left in `.selenium-mcp/network/`.
- **REPRO:** a small local HTML page, opened with the same jar. The test app was not touched.
- **Compilation.** The new generated test compiles with `javac --release 11`, Selenium 4.51.0, JUnit 5 and the generated `Waits.java`. It has not been run.

Internal names from the handover are replaced with `app-` placeholders here, as in the earlier reports.

## Verdict: is fix 2 better or worse?

**Better overall, with one regression to fix.** The handover gives better test material than either earlier run, but the agent needed more calls to get there.

| | Initial | Fix 1 | Fix 2 | Fix 2 against fix 1 |
| --- | --- | --- | --- | --- |
| Output characters, steps 1-7 | ~54,600 | ~60,700 | **~42,000** | **Better**, -31% |
| Failed calls | 1 | 1 | **0** | **Better** |
| Save toast found, with a locator | No | No | **Yes** (T#35) | **Better** |
| Toast over the close button reported | No | No | **Yes** (T#35) | **Better** |
| Generated batch number reported | No | No | **Yes** (T#28) | **Better** |
| Search-as-you-type wait in the test | None | 3 s quiet period | **Waits for the option** | **Better** |
| Tool calls, steps 1-7 | 49 | **43** | 54 | **Worse**, +11 |
| Calls that missed their purpose (own count) | 3 | 2 | 9 | **Worse**, +7 |
| Locators for the status and job code fields | Scoped ids | Ids, scoped where needed | XPath on label and layout | **Worse** |
| Output characters, step 8 | 18,800 | **6,070** | 10,220 | **Worse**, +68% |
| Time, steps 1-7 | 168 s | 169 s | 179 s | Slightly worse, within noise |
| Screenshots | **4** | 8 | 7 | About the same |

**One cause explains much of the regression.** `getPageOutline` is now the agent's first look at a page (10 calls, up from 0), and it leaves out two kinds of control this app relies on: menu links without an `href`, and text inputs inside a button. Both reproduce locally. Backlog items 1 and 2 fix them.

### Did each round 2 fix work?

| Fix | Seen in this run? |
| --- | --- |
| 1. Report nested toasts | **Yes.** T#35 caught "Saved Successfully", and the test now checks it |
| 2. Don't suggest asserting on spinners | **Yes.** No spinner assertion in the test. The run raises no complaint about repeated "Loading..." advice, against 9 results in fix 1 |
| 3. Make `getPageOutline` discoverable | **Used, but with gaps.** It worked for the login page and the popup. It missed the menu (T#12, T#14, T#17) and the nested inputs (T#23, T#42) |
| 4. Better `by` suggestions | **Partly.** `input#batchNumber` and `.modal.show input#jobCode` appear in the test. Three unnamed dropdown buttons still needed hand-built XPath |
| 5. Late requests in the wait report | **Yes.** T#49 and T#55. NET shows the request starting 1.1 s after typing returned |
| 6. Say how long an explicit wait took | **Not really tested.** The only explicit wait (T#9) passed at once, so the 60 s login timeout is still a guess |
| 7. Say which controls a toast covers | **Yes.** T#35 named the close button |
| 8. Report fields the app filled in | **Yes.** T#28, T#30 and T#33 |
| 9. Report versions | **Yes.** T#1. A local jar reports only `2.0-SNAPSHOT`, so the commit still has to be noted |

---

## 1. Head-to-head with Playwright

Like-for-like numbers use steps 1-7. Step 8 (wait report, snippets, locator checks, close) has no Playwright equivalent.

| Metric | selenium-mcp, fix 2 | playwright-mcp | Winner and gap |
| --- | --- | --- | --- |
| **Outcome** | PASS | PASS | **Tie** |
| **Wall-clock, steps 1-7** | 179 s | 196 s | **selenium**, -17 s (-9%). Weak signal |
| Wall-clock, as reported | 326 s, includes writing the files | 202 s, excludes it | Not comparable |
| **Tool calls, steps 1-7** | 54 | 37 | **playwright**, -17 (-31%). The gap was 6 after fix 1 |
| Tool calls, total | 59 | 37 | **playwright**, -22 (-37%) |
| **Failed calls** | 0 | 3 (P#12, P#23, P#33) | **selenium**, -3 |
| Calls that missed their purpose | 9 | 2, plus P#16 marked as mixed | **playwright**, -6 to -7 |
| **Output characters, steps 1-7** | ~42,000 | ~54,400 | **selenium**, -12,400 (-23%). Playwright won this after fix 1 |
| Output characters, total | ~52,200 | ~54,400 | **Tie** (-4%) |
| Screenshots (not in the counts) | 7 | 0 | **playwright** |
| **Tokens / cost** | Not filled in | Not filled in | **No data** |
| **Locator quality** | Native `By` throughout, nearly all used or checked live. Weak: two dropdowns located by label and layout. Mean self-rating 4.0/5 | Refs don't map to `By`. Login, menu and option locators are guesses. Mean self-rating 3.7/5 | **selenium**, clear gap |
| **Wait handling** | Each wait traced to something observed, including the toast, the generated number and the delayed filter | No wait information; every wait is a guess | **selenium**, very large gap |
| **Generated test** | Compiles. Checks the toast, the locked field, the single row, status and job code | Good assertions, but guessed locators, and `close()` is likely to fail (below) | **selenium**, clear gap, wider than after fix 1 |
| Secrets in results | No password echo recorded | Password echoed in plain text (P#3) | **selenium** |

**Playwright's `close()` risk is better supported now.** It uses `elementToBeClickable`, which ignores covering elements, straight after waiting for the toast to be visible. T#35 confirms that the toast covers the close button.

### Where the calls went

| Step | Initial | Fix 1 | Fix 2 | Playwright | Why fix 2 differs |
| --- | --- | --- | --- | --- | --- |
| 1 Open | 2 | 3 | 4 | 2 | Extra `getStatus` |
| 2 Log in | 4 | 6 | **10** | 2 | Slow login, then outlines without the menu |
| 3 Menu | 11 | 5 | 7 | 6 | Menu links not outlined |
| 4 Plus icon | 5 | 6 | **3** | 5 | The outline gave the locator directly |
| 5 Fill and save | 17 | 12 | 13 | 14 | Input ids not outlined |
| 6 Close and search | 5 | 9 | **15** | 6 | Input not outlined, then the filter read too early |
| 7 Verify | 5 | 2 | 2 | 2 | - |

My estimate is that about 10 of the 54 calls came from the outline's gaps: T#12-14, T#17-18, T#24, T#26-27 and T#43-44. Without them the run would match fix 1 with far less output.

### Risks left in the new test

- **Not run.** Only compilation is confirmed.
- **`By.id("status")` is unscoped.** S1 found this app repeats that id. It works only while the popup's field comes first.
- **`[role='alert']` was not checked for uniqueness** (its own assumption 3).
- **Monitoring traffic could upset `Waits.networkIdle` after login.** NET shows a monitoring request that took 4.8 s during login. No `ignoreUrls` was set.

---

## 2. Where Playwright MCP did better, and why

| # | What | Evidence | Useful for Selenium test authoring | Only helps the browser task |
| --- | --- | --- | --- | --- |
| 1 | **Found menu items cheaply** | P#5, P#7 and P#9: about 500 characters each. The outline never showed the menu (T#12, T#14, T#17) | **Yes.** An outline that silently omits working links misleads the author. See item 1 | - |
| 2 | **Reached the popup's fields by id** | P#19, P#20 and P#24 use `#batchPrefix`, `input#status` and `input#jobCode`. Selenium built XPath instead (T#26-28) | **Yes.** Ids make a more stable test. See item 2. Playwright got them from a 17,500-character script dump (P#18), so don't copy the method | - |
| 3 | **Shorter search step** | 6 calls against 15. It typed the number and clicked SEARCH, without using the menu | **Partly.** Finding the input sooner is useful | Skipping the menu is a route choice. S1 also did it, in 5 calls |
| 4 | **No screenshots** | 0 against 7 | **Partly.** T#13 and T#24 made up for outline gaps | T#34, T#36 and T#54 only confirmed state |
| 5 | **Login needed no recovery** | 2 calls against 10 | **Partly.** Saying "the page is still loading" would help. See item 4 | The rest is backend speed on another day, plus hidden waiting |
| 6 | **One call for the login form** | P#3 | **No.** `fill` skips the keystrokes `sendKeys` sends | **Yes** |

**No longer a Playwright advantage:** catching the save toast, and total output size.

---

## 3. Where selenium-mcp did better: keep these

1. **Wait evidence per step**, then `getWaitReport` and `getWaitCodeSnippets`.
2. **Toasts with their locator, and the controls they cover** (T#35). New this round.
3. **Fields the app fills in** (T#28, T#30, T#33). New this round. Playwright needed a script to notice the batch number (P#27).
4. **Requests that start after a step returns** (T#49, T#55). New this round, and it removed a 3 s delay from every test run.
5. **Honest timeout advice** (T#7). It named the slow request and warned against `networkIdle`.
6. **Compact outlines of a popup** (T#23). About 3,000 characters for 48 controls, against 13,500 for the same popup in S#20.
7. **Icon buttons are visible.** The plus icon took no searching (T#21, T#22). Playwright's snapshot leaves it out (P#11-14).
8. **Native `By` output and Java lines.** Nothing to translate.
9. **"Clickable" means not covered.** This is what makes `close()` safe.
10. **URL changes, and no password echo.**

---

## 4. Improvement backlog

Ranked by impact against effort. XS is under an hour of developer work, S up to a day, M a few days. These are judgement calls.

**No item adds a tool, so none adds a `core` schema.** `TODO.md` puts `core` at 14.37% of the full list, against a limit of 15%.

Paths are shortened: `tools/` and `webdriver/` are under `src/main/java/com/voltajeba/selenium/mcp/`, and tests are under `src/test/java/com/voltajeba/selenium/mcp/`.

| Rank | Item | Impact | Effort |
| --- | --- | --- | --- |
| 1 | Outline: list links without an `href` | High | XS |
| 2 | Outline: list fields inside a button | High | S |
| 3 | Outline: keep the children of a zero-size wrapper | Medium | XS |
| 4 | Outline: say when the page is still loading | Medium | S |
| 5 | Shorter wait report, with background requests grouped | Medium | M |
| 6 | Warn after typing into a field with an open menu | Medium | S |
| 7 | Show nearby label text for unnamed controls | Medium | M |
| 8 | Safer Java for "wait until the field is filled" | Low | XS |

### 1. Outline: list links without an `href`

- **Problem.** The outline returned 2 logos on a page with 17 visible menu links (T#12, T#14, T#17). It cost a screenshot and about 4 more calls.
- **Cause.** `itemKind` counts an `<a>` only if it has an `href` (`PageOutliner.java:57`). It then asks `isInteractive`, which rejects the same links (`ClickabilityChecker.java:35`). They aren't counted as hidden either, so nothing hints at the gap.
- **How sure.** REPRO: `<a class="nav-link">` with a click listener is missing, while the same link with an `href` is listed. The handover shows the app's links as `<a class="nav-link">`, but nobody recorded whether they lack an `href`. Check one link before closing this item.
- **Why tests missed it.** The outline test page gives every menu link an `href` (`ChromeIntegrationTest.java:193`).
- **Change.** In `itemKind`, also count an `<a>` as a link when it has text or a name and shows a pointer cursor.
- **Affected.** `webdriver/PageOutliner.java` (`KIND_FN`). `FeedbackObserver` shares it, so a toast over such a link is reported too.
- **Toolset.** `getPageOutline` is already in `core`; no schema change.
- **Verify.** Integration test: extend `ChromeIntegrationTest`'s outline page with a link that has only a listener, and a plain `<a name>` anchor that must stay out.
- **AGENTS.md.** No conflict. Don't edit `isInteractive`: it is in `STATE_FN`, which ships in the generated `Waits` helper.

### 2. Outline: list fields inside a button

- **Problem.** The app puts its inputs inside buttons: `<button id="app-dropdown"><input id="batchNumber"></button>`. The outline showed only nameless buttons sharing one id (T#21, T#23, T#42).
- **Effect on the test.** This is the regression. Earlier tests used `By.id("status")` and `.modal.show input#jobCode`. This one uses a long XPath through the label and its neighbouring `div`. It also cost T#26-27 and T#43-44.
- **Cause.** `walk()` doesn't look inside a `BUTTON`. The comment at `PageOutliner.java:215` says native controls can't hold others. HTML forbids it, but browsers allow it. REPRO confirms that the input is missing.
- **Change.** After listing a button or link, also walk its descendants for `input`, `select` and `textarea`, and list them indented below it. Leave other children out, so icons inside buttons add no noise.
- **Affected.** `webdriver/PageOutliner.java` (`walk` in `OUTLINE_JS`).
- **Toolset.** Already in `core`; no schema change.
- **Verify.** Integration test: a button holding an input, with menu options that repeat the input's id. Expect `input#batchNumber`. A button holding only an icon must still give one line.
- **AGENTS.md.** No conflict.

### 3. Outline: keep the children of a zero-size wrapper

- **Problem.** When an interactive wrapper has no size, `walk()` counts it as hidden and stops (`PageOutliner.java:223-226`). Visible children that overflow it are lost.
- **How sure.** Found by reading the code and confirmed in REPRO: a visible link inside a zero-height `div tabindex="0"` disappeared. **There is no evidence that it affected this run.**
- **Change.** For a wrapper, keep walking its children after counting it as hidden.
- **Affected.** `webdriver/PageOutliner.java`.
- **Toolset.** No change.
- **Verify.** Integration test: the REPRO case, plus a `display:none` wrapper whose children must stay out.
- **AGENTS.md.** No conflict.

### 4. Outline: say when the page is still loading

- **Problem.** After the login timeout the agent outlined the page twice while it was still loading (T#8, T#10), and queried a loading modal that had just gone (T#11). An outline looks complete even when it isn't.
- **Change.** Add one line when requests are in flight or a loading indicator is visible: "Still loading: 2 requests in flight (/user/authorities). This outline may be incomplete; wait for the element the next step needs."
- **Affected.** `webdriver/AutoWaiter.java` (a read-only look at the tracker's status), `webdriver/PageOutliner.java`, `tools/PageSourceTools.java` (`outlineSummary`).
- **Toolset.** No schema change. Result text only.
- **Verify.** Integration test: outline a page with a pending request, using the `/api/hang` endpoint in `ChromeAutoWaitIntegrationTest`. Check that there is no such line on an idle page.
- **AGENTS.md.** It must report and **not wait**. The outline is a read-only query, so it stays outside `AutoWaiter.run`. Without tracking, only the indicator can be reported.

### 5. Shorter wait report, with background requests grouped

- **Problem.** The report grew from about 3,300 to 6,300 characters (S#44, T#55) and was the largest output of the run. It repeats full XPaths and long URLs, and mixes in monitoring traffic.
- **Evidence for grouping.** NET shows the same monitoring URL starting 0.5 s after the Labor click and 3.6 s after closing the popup. Neither is something a test should wait for.
- **Change.**
  1. Group steps that need the same call: "`Waits.afterAction` after steps 7, 8, 11, 13".
  2. Shorten long locators, since the step number identifies the action.
  3. When one URL starts late after two or more different steps, list it once as "probably background", with a ready `ignoreUrls` value.
- **Affected.** `tools/AutoWaitMessages.java` (`report`, `reportLine`, `lateRequests`).
- **Toolset.** `getWaitReport` stays in `core`; no schema change.
- **Verify.** Unit tests in `AutoWaitMessagesTest`: grouping, one late URL after two steps, and a single late application request that must keep its own line.
- **AGENTS.md.** No conflict if nothing is dropped silently. Use recurrence, not a list of monitoring vendors, and say "probably", because an app's own polling looks the same.

### 6. Warn after typing into a field with an open menu

- **Problem.** `sendKeys` gave no hint that the list would be filtered later (T#46). The agent read the old 100 options (T#47), took a screenshot (T#48) and pressed ESCAPE (T#49). The late request was reported only then.
- **Change.** If the step set off no request and the field has `aria-autocomplete`, `role=combobox` or an open menu beside it, add: "This looks like search-as-you-type. The list may still change: wait for the exact option, here with waitForVisible and in the test with Waits.clickable."
- **Rejected version.** The handover asks `sendKeys` to watch briefly for the request. That is a hidden wait.
- **Affected.** `tools/BrowserTools.java` (`sendKeys`), and a small read-only check in `webdriver/`.
- **Toolset.** `sendKeys` is in `core`; no schema change.
- **Verify.** Integration test: a debounced field with an open menu gets the note; login fields don't. Check that the step takes no longer.
- **AGENTS.md.** Keep the check behind the alert test, and out of `STATE_FN` and `wait-tracker.js`.

### 7. Show nearby label text for unnamed controls

- **Problem.** The popup's five dropdown buttons had no name, so the agent took a screenshot to match them to labels (T#23, T#24). The app writes its labels as plain text, not `<label>`.
- **Change.** When a control has no name, show the closest short text before it, marked as a guess: `input near "BATCH STATUS" By.id("status")`.
- **Do item 2 first.** Once the input ids are listed, most of this need goes away here. Don't suggest a label-based XPath: it depends on the layout, as this run's test shows.
- **Affected.** `webdriver/PageOutliner.java` (`nameOf`, `Line.render`).
- **Toolset.** One short phrase in the outline's full description. Check that the compact listing doesn't grow.
- **Verify.** Integration test: text label beside a field, two fields in one row, and no label at all. `PageOutlinerTest` for the wording.
- **AGENTS.md.** No conflict, as long as the guess is marked.

### 8. Safer Java for "wait until the field is filled"

- **Problem.** The suggested code is `attributeToBeNotEmpty(driver.findElement(...), "value")` (`FieldNotes.java`, `condition`). It finds the element once, before waiting. If the page redraws the field, the wait throws `StaleElementReferenceException`. P#29 saw this popup redraw on save. The agent wrote its own version instead.
- **Change.** Suggest `d -> !d.findElement(<by>).getDomProperty("value").isEmpty()`, which looks it up each time.
- **Affected.** `tools/FieldNotes.java`.
- **Toolset.** No change.
- **Verify.** `FieldNotesTest` for the text, and `ChromeFieldsIntegrationTest` with a field that is replaced before it is filled.
- **AGENTS.md.** No conflict. It is an explicit wait on a condition.

### Also worth doing

- **Run the generated tests.** This has been open for three rounds and is the only real check of their quality. Each run leaves a batch behind.
- **Fix the links in `TODO.md`.** They point to `mcp-comparison-after-fix/`, which is now `mcp-comparison-after-fix-1/`.

### Considered and rejected

- **Hold `sendKeys` open to catch late requests**, or wait longer after login. These are hidden waits.
- **Fail when a locator is ambiguous.** Selenium doesn't.
- **JavaScript clicks, accessibility snapshots, `fill_form`.** Rejected earlier for reasons that still hold.
- **Put `getPageOutline` back outside `core`.** It cut the output by almost a third. Its gaps are small fixes.

---

## 5. Caveats

1. **One run per version.** Eleven more calls could partly be model variance. The outline gaps are sturdier, because REPRO confirms them.
2. **Playwright was not re-run.** Its numbers are five days older, with other data and server load.
3. **Same flow each time.** The fixes were designed from this app, so this run flatters them.
4. **Login speed varies.** NET shows about 14 s of login work here, close to the 13 s in fix 1. Playwright's whole login step took 11 s.
5. **Different routes.** This run picked the batch from the menu before clicking SEARCH; the initial run and Playwright typed the number and searched. That adds calls to step 6 whatever the tool does.
6. **Slightly different steps.** This run included `getStatus`, two locator checks in step 8 and a different job code from the earlier records.
7. **Blindness is unknown.** The fix 1 run had AGENTS.md in its context. This handover doesn't say. Its assumption 7 mentions "one run", which may only mean this one.
8. **Character counts are estimates by eye**, made by the agent. The 31% drop is larger than the +/-20% stated for fix 1, but two such errors could add up. Screenshots aren't counted.
9. **"Missed its purpose" is self-reported.** This run may simply have been stricter: T#8 and T#10 did return a true picture of a loading page.
10. **Timings include model thinking**, and there is no token or cost data.
11. **No generated test has been run.** Predictions about passing are reasoning.

**For the next benchmark:** fix items 1-3 first. Then run each MCP at least three times on the same day, on this app and one other, and run the generated tests. Success would be 43 calls or fewer in steps 1-7, output still near 42,000 characters, and `input#status`-style locators back in the test.
