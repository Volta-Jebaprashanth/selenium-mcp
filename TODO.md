# TODO: Selenium MCP improvements

**Goal: use fewer tokens** without giving weaker material for the generated test. Open work only, ordered by expected saving.

It comes from the selenium-mcp run of 21 Dec 2026 made after the second round of fixes (commit `a9addec`), compared with the earlier runs and with the Playwright MCP run of 16 Dec. Playwright was not re-run.

- **Analysis:** [mcp-comparison-after-fix-2/analysis.md](mcp-comparison-after-fix-2/analysis.md)
- **Call log of this run:** [mcp-comparison-after-fix-2/handover-selenium-mcp.md](mcp-comparison-after-fix-2/handover-selenium-mcp.md). T#n below is a call number in it.
- **Finished items**, with their design notes: `git show a9addec:TODO.md` and [CHANGELOG.md](CHANGELOG.md).

## Where the tokens go

About 52,000 characters of output over 59 calls, plus 7 screenshots. Character counts are the agent's estimates by eye.

| Source | Calls | Characters | What drives it | Item |
| --- | --- | --- | --- | --- |
| `getPageElements` | 16 | ~20,100 | About 12,300 of it (T#18, T#26, T#27, T#40, T#43, T#44) made up for gaps in the outline | 1, 2, 6 |
| `click` results | 14 | ~10,800 | Grew from ~4,100 in the first run. Advice is repeated in every result | 4 |
| `getPageOutline` | 10 | ~9,900 | Four of the calls returned only 2 logos or a page still loading | 1, 7 |
| `getWaitReport` and `getWaitCodeSnippets` | 2 | ~9,200 | Full XPaths, long URLs, monitoring traffic, general rules | 3 |
| Screenshots | 7 | Not counted | Perhaps 1,800–2,800 tokens each. If so, the seven cost at least as much as all the text (~13,000 tokens) | 1, 2, 5, 6 |
| Tool list, `core` | – | ~15,000 | Paid once per chat | – |
| Tool list, `all` (the default) | – | ~104,000 | Paid once per chat, unless the client loads tools on demand | Decision below |

Token figures use about 4 characters per token, and width × height / 750 for images. They are rough: check them with `/context` in the next run. Every call also sends the conversation again, so fewer calls save tokens too.

| Steps 1–7 | Initial | Fix 1 | Fix 2 | Playwright | Target |
| --- | --- | --- | --- | --- | --- |
| Output characters | ~54,600 | ~60,700 | ~42,000 | ~54,400 | **30,000 or less** |
| Tool calls | 49 | 43 | 54 | 37 | **43 or fewer** |
| Screenshots | 4 | 8 | 7 | 0 | **3 or fewer** |

## Rules for every item

Read [AGENTS.md](AGENTS.md) first. Change what the server **reports**, not what it **does**: a step must still fail where plain Selenium fails.

- **No hidden waits** (item 16 makes a wait the default, but it is always reported), retries, JavaScript clicks or automatic fallback to another match.
- **Shorten the wording, not the evidence.** Don't drop a wait, a locator or a warning silently.
- **No new `core` tool.** `core` was 14.37% of the full list when last measured, against a limit of 15%.
- **Keep reporting scripts out of `STATE_FN` and `wait-tracker.js`.** Both ship in the generated `Waits` helper.
- **Run no page script while a JavaScript alert is open.** It dismisses the alert.
- **Each item needs** tests next to the existing ones, a CHANGELOG entry, and a README update if a tool's behaviour changes.

## Overview

Impact is on tokens unless noted. XS is under an hour of developer work, S up to a day, M a few days.

| # | Item | Impact | Size | Depends on |
| --- | --- | --- | --- | --- |
| **1** | **Outline: list links without an `href`** | **Highest: do first** | XS | – |
| **2** | **Outline: list fields inside a button** | **Highest: do first** | S | – |
| **13** | **Outline: find out why "Sign out" and the menu arrow are missing** | **High**, unconfirmed | XS to investigate | 1 |
| 3 | Shorter wait report and snippets | High | M | – |
| 4 | Say advice once, not in every action result | High | S | – |
| 5 | Fewer and smaller screenshots | High, if the estimate holds | XS (A), S (B) | Measure first (B) |
| 6 | Outline: nearby label for unnamed controls | Medium | M | 2 |
| 7 | Outline: say when the page is still loading | Medium | S | – |
| 8 | Warn after typing into a search-as-you-type field | Medium | S | – |
| 9 | Safer Java for "wait until the field is filled" | None, test quality | XS | – |
| 10 | Outline: keep the children of a zero-size wrapper | None seen in this run | XS | – |
| 11 | Tell the agent to group independent calls in one turn | Medium, a guess | XS | – |
| 12 | Outline a popup in the result of the click that opened it | Medium, a guess | M | 1, 2, benchmark |
| 14 | Suggest `data-automation-id` locators | None, test quality | S | – |
| 15 | Keep passwords out of the network log | None, **security** | S | – |
| 16 | Wait for network idle by default, with a timeout the agent can tune | Fewer timing failures; no call savings in the benchmark, where waiting was already on | M | – |

Suggested order: **the outline gaps first (1, 2 and 13)**, with 9, 10 and 11 alongside since they are small, then 15, 16 and 14, then 4 and 3, then 5A, 7, 8 and 6, then the benchmark. Decide on 12 from its results.

## P1: biggest savings

**Outline gaps, highest priority: items 1, 2 and 13.** Items 1 and 2 caused about 10 of the 54 calls in the last run, more than any other cause.

- [ ] **1. Outline: list links without an `href`.** *(T#12, T#14, T#17)*
  - **Problem:** the outline returned 2 logos on a page with 17 visible menu links. It cost a screenshot, ~3,500 characters of `getPageElements` (T#18) and about 4 calls.
  - **Cause:** `itemKind` counts an `<a>` only with an `href` (`PageOutliner.java:57`), and `isInteractive` also accepts only `href` or `onclick` (`ClickabilityChecker.java:35`). The links aren't counted as hidden either, so nothing hints at the gap.
  - **Change:** in `KIND_FN`, also count an `<a>` that has text or a name and shows a pointer cursor. Leave `isInteractive` alone: it is part of `STATE_FN`.
  - **Test:** in `ChromeIntegrationTest`, a link with only a click listener is listed, and a plain `<a name>` anchor isn't. The current test page gives every menu link an `href`, which is why this was missed.
  - [x] Checked on the test app, 21 Dec: all 17 visible menu links have no `href`, `onclick`, `role` or `tabindex`, and show a pointer cursor. The outline still listed only 2 logos after 3 s without requests, and again with the Labor submenu open, so slow loading isn't the cause.

- [ ] **2. Outline: list fields inside a button.** *(T#21, T#23, T#42)*
  - **Problem:** the app has `<button><input id="batchNumber"></button>`. The outline showed only unnamed buttons sharing one id, so the agent spent ~7,300 characters (T#26, T#27, T#43, T#44) finding the inputs. The test also got a layout-based XPath where earlier runs had `By.id("status")`.
  - **Cause:** `walk()` doesn't look inside a `BUTTON` (`PageOutliner.java:215`).
  - **Change:** after listing a button or link, also walk its descendants for `input`, `select` and `textarea`, and list them indented below it. Leave out other children.
  - **Test:** a button holding an input whose id is repeated by menu options gives `input#batchNumber`. A button holding only an icon still gives one line.

- [ ] **13. Outline: find out why "Sign out" and the menu arrow are missing.** Seen on the test app on 21 Dec, not in the analysis.
  - **Problem:** the "Sign out" control and the arrow that collapses the side menu are on screen, but the outline lists neither.
  - **Cause:** unknown; their HTML wasn't inspected. Look at it first: item 1 fixes this only if they are links without an `href`.
  - **Change:** decide once the cause is known. If they are plain elements with only a click listener and a pointer cursor, list the outermost one that has a short text or a name. The cursor is inherited, so don't list its children too.
  - **Test:** the same markup in `ChromeIntegrationTest`'s outline page, plus a large pointer-cursor container that must not hide or repeat the controls in it.

- [ ] **3. Shorter wait report and snippets.** *(T#55, T#56)*
  - **Problem:** the report grew from ~3,300 to ~6,300 characters and was the largest output of the run. The snippets add ~2,900.
  - **Change in `AutoWaitMessages.report`:**
    - Group steps that need the same call: "`Waits.afterAction` after steps 7, 8, 11, 13".
    - Shorten long locators, since the step number identifies the action, and print each host once.
    - When one URL starts late after two or more different steps, list it once as "probably background", with a ready `ignoreUrls` value. Judge by recurrence, not by a list of vendors, and say "probably": an app's own polling looks the same.
  - **Change in `WaitTools.USAGE_RULES`:** cut what the server instructions and the report already say. Give the Firefox/Safari rule only on those browsers.
  - **Test:** in `AutoWaitMessagesTest`, grouping, one URL late after two steps, and a single late application request that keeps its own line.
  - **Aim:** ~3,000 characters for the report and ~1,500 for the snippets.

- [ ] **4. Say advice once, not in every action result.** *(T#16, T#28, T#30, T#33, T#35)* Not in the analysis; found by reading the code.
  - **Problem:** `click` results averaged ~770 characters, against ~310 in the first run.
  - **Cause:**
    - The wait is printed twice: in the `[java]` line (`StepCode.line`) and again in `[auto-wait]` as "In the generated test, follow this step with: ..." (`AutoWaitMessages.java:120`).
    - `FieldNotes` repeats "Don't hard-code a generated value ..." with every filled field.
    - `FeedbackNotes` repeats "It is transient ... make a lasting result the main assertion" with every message.
  - **Change:** drop the second copy of the wait when the `[java]` line has it. Give each general explanation once per session, as the loading-indicator advice already does (`sessions.loadingAdviceGiven`). Always keep the facts and the specific wait.
  - **Test:** `StepCodeTest`, `FieldNotesTest`, `FeedbackNotesTest` and `AutoWaitMessagesTest`: the first result has the explanation, the second only the fact and the wait. An action without a `[java]` wait still gets it from `[auto-wait]`.

- [ ] **5. Fewer and smaller screenshots.** *(T#13, T#24, T#34, T#36, T#39, T#48, T#54)* Not in the analysis as an item.
  - Four made up for something the text output didn't show; items 1, 2, 6 and 8 address those. T#34, T#36 and T#54 only confirmed what text results had said or could say.
  - [ ] **A.** Say in `takeScreenshot`'s description that an image costs far more than an outline, and that `getPageOutline`, `getText` and the `[feedback]`/`[fields]` notes confirm state for less. Check that `core` stays within 15%.
  - [ ] **B.** Return smaller inline images, with a size the agent can choose.
    - **Measure first.** Take one screenshot and check its cost with `/context`. Then compare 400, 800 and 1280 px wide on the same page: tokens, and whether the agent can still read labels and field values. By width × height / 750, a 4:3 image is roughly 160, 640 and 1,640 tokens.
    - **Change:** a size option on `takeScreenshot`: small (about 400 px wide) for layout, an open popup or a blank page, and full for reading text. Pick the default from the measurement; 800 px is the candidate. Keep the page's proportions, and never enlarge.
    - Say in the caption that the image was scaled down, from what size, and how to get the full one. Files saved with `filePath` stay full size.
    - **Only when asked for.** Don't attach an image to every action result: at 54 calls that is about 8,600 tokens, mostly repeating the text.
    - **Risk:** if the small image can't be read, the agent pays for both and makes an extra call. T#24 and T#39 were taken to read labels.
    - **Test:** width and proportions of a scaled image, a page narrower than the limit, the caption, and a full-size saved file. The new parameter adds to the tool's schema: if it is in `core`, check the 15% limit.

## P2: fewer wasted calls

- [ ] **6. Outline: nearby label for unnamed controls.** *(T#23, T#24, T#39, T#40)*
  - **Problem:** the popup's five dropdown buttons had no name, so the agent took a screenshot to match them to labels. The app's labels are plain text, not `<label>`.
  - **Change:** when a control has no name, show the closest short text before it, marked as a guess: `input near "BATCH STATUS" By.id("status")`. Don't suggest a label-based XPath, which depends on the layout.
  - Do item 2 first, then check whether this is still needed.
  - **Test:** a text label beside a field, two fields in one row, and no label at all.

- [ ] **7. Outline: say when the page is still loading.** *(T#8, T#10–T#12)*
  - **Problem:** after the slow login, the agent spent about 4 calls on a page that hadn't finished loading. The outline looked complete.
  - **Change:** one line when requests are in flight or a loading indicator is visible: "Still loading: 2 requests in flight (/user/authorities). This outline may be incomplete; wait for the element the next step needs."
  - It must report, **not wait**, and stay outside `AutoWaiter.run`. Without tracking, only the indicator can be reported.
  - **Test:** outline a page with a pending request (`/api/hang` in `ChromeAutoWaitIntegrationTest`), and an idle page that gets no such line.

- [ ] **8. Warn after typing into a search-as-you-type field.** *(T#46–T#49)*
  - **Problem:** `sendKeys` gave no hint that the list would be filtered 1.2 s later. The agent read the old options, took a screenshot and pressed ESCAPE for nothing.
  - **Change:** if the step set off no request and the field has `aria-autocomplete`, `role=combobox` or an open menu beside it, add one short line: "Looks like search-as-you-type: wait for the exact option (waitForVisible here, Waits.clickable in the test)."
  - Don't hold `sendKeys` open to catch the request. That is a hidden wait.
  - **Test:** a debounced field with an open menu gets the note, login fields don't, and the step takes no longer.

- [ ] **11. Tell the agent to group independent calls in one turn.** Not in the analysis.
  - **Problem:** every turn sends the whole conversation again. Caching makes that cheaper, not free. Calls made in the same turn share one re-read.
  - **Change:** one sentence in the server instructions (`spring.ai.mcp.server.instructions` in `application.properties`): make calls that don't depend on each other in the same turn, such as reading several elements or typing into the fields of a simple form. Don't group a step with one that needs its result, or with one that may change the page under it.
  - **Check first** that typing calls grouped in one turn run in the order given in the clients we support. The server runs one call at a time, but takes them in the order they arrive. If the order isn't certain, limit the advice to reads.
  - **Check after:** count turns as well as calls in the benchmark. The number of calls won't drop.

- [ ] **12. Outline a popup in the result of the click that opened it.** *(T#23)* Not in the analysis. **Build only if** the agent still asks for an outline after each popup once items 1 and 2 are done.
  - **Problem:** a click that opens a popup is usually followed by a `getPageOutline` call for it.
  - **Change:** when a dialog is open after a click and wasn't before, add a short outline of that dialog only. Set a size limit, and say how many controls were left out.
  - Report what is there when the click returns; **don't wait** for the popup. If it opens later or is still loading, say nothing or say it may be incomplete (item 7).
  - **Risk:** it adds text to a `click` result, against item 4. The popup in this run took ~3,000 characters for 48 controls, wasted if the agent outlines it again anyway.
  - Run no page script while a JavaScript alert is open.
  - **Test:** a click that opens a dialog, a click inside a dialog that was already open, a dialog over the size limit, and a click that opens an alert.

- [ ] **16. Wait for network idle by default, with a timeout the agent can tune.** Not in the analysis. Decided 21 Dec.
  - **Problem:** waiting and reporting after each action is on only if the agent asks for it. An agent that forgets acts too early, and never learns which steps of the test need a wait.
  - **Change the default:** a new session starts with `networkIdleMillis=500` and `animationIdleMillis=300`. Passing 0 gives plain Selenium. Decide whether `connectToBrowser` sessions get it too.
  - **Never wait silently.** Each action result says how long it waited, what the step set off, and which wait the test needs.
  - **Tell the agent the test must wait there too,** in the server instructions and the `openBrowser` result: "The browser waited here. Your test won't unless you add the wait. Call `getWaitReport` and `getWaitCodeSnippets` before writing it." Without those waits, steps pass here and fail in the test.
  - **Tunable timeout.** Some steps of the test app take 15-20 s, and login took about 14 s, but the limit is 10 s.
    - `setAutoWait` already takes `networkTimeoutSeconds` for the session. Add it to `openBrowser`, and check the 15% `core` limit.
    - Consider a default of 30 s. It is a maximum, so quick steps don't get slower; only pages that never go idle do.
    - When the limit is hit, name the requests still running and say what to do: `waitForNetworkIdle` with a longer `timeoutSeconds` for one slow step, `setAutoWait` for the whole session.
    - The generated `Waits` call must allow at least as long as the step took here. Check that it does.
  - **Pages that never go idle:** after the same URL causes a second timeout, suggest a ready `ignoreUrls` value. Don't ignore it automatically.
  - **Known gap:** a request that starts after the idle window, such as a debounced search, is still missed (item 8).
  - **Cost:** at least 0.5-0.8 s more per action.
  - **Update** AGENTS.md (it names `AutoWaitSettings.NONE` as the default in two places), the README, the server instructions and the CHANGELOG, as a breaking change.
  - **Test:** the default of a new session, 0 turning it off, a request slower than 10 s, the timeout message, and a page that polls.

## P3: correctness, no token effect

- [ ] **9. Safer Java for "wait until the field is filled".**
  - **Problem:** `FieldNotes.condition` suggests `attributeToBeNotEmpty(driver.findElement(...), "value")` (`FieldNotes.java:122`). It finds the element once, so a redraw during the wait throws `StaleElementReferenceException`. The agent wrote its own version instead.
  - **Change:** suggest `d -> !d.findElement(<by>).getDomProperty("value").isEmpty()`, which is also shorter.
  - **Test:** `FieldNotesTest` for the text, and `ChromeFieldsIntegrationTest` with a field replaced before it is filled.

- [ ] **10. Outline: keep the children of a zero-size wrapper.**
  - **Problem:** `walk()` counts an interactive wrapper with no size as hidden and stops (`PageOutliner.java:223`), losing visible children that overflow it. Reproduced locally; no sign that it affected this run.
  - **Change:** for a wrapper, keep walking its children after counting it as hidden.
  - **Test:** the local case, and a `display:none` wrapper whose children stay out.

- [ ] **14. Suggest `data-automation-id` locators.** Seen on the test app on 21 Dec.
  - **Problem:** some menu links have one (`data-automation-id="Transaction"`), but the suggested `By` is an XPath on the text. `LocatorSuggester` knows only `data-testid`.
  - **Change:** treat common test attributes such as `data-automation-id`, `data-test`, `data-cy` and `data-qa` like `data-testid`: suggest them when unique, and never cut them in `getPageElements`.
  - **Test:** each attribute is suggested when unique, and passed over when repeated.

- [ ] **15. Keep passwords out of the network log.** Seen on 21 Dec.
  - **Problem:** the log in `.selenium-mcp/network/` holds the login request's body, with the password in plain text. Only credential headers are masked. Git ignores the folder, but the files stay on disk and can be shared by mistake.
  - **Change:** mask the values of password-like fields (password, passwd, pwd, secret, token) as `***` in JSON and form bodies, for requests and responses, under the existing `--selenium.mcp.network-log-mask-secrets` option. Check what `getNetworkEntry` returns too.
  - **Test:** a JSON login, a form login, a nested field, and a body that isn't JSON or form data and must stay as it is.

## Decision needed: should `core` be the default?

Without `--toolsets`, a client is sent all tools: ~104,000 characters, against ~15,000 for `core`. For a client that loads the whole list up front, that is about 22,000 tokens per chat, more than every item above saves together. The benchmark already uses `core`, so its numbers don't show this.

- **For:** by far the largest saving for users who never set the option. Every tool stays reachable through the gateway.
- **Against:** it changes what existing users get, and calls to other tools take extra steps. AGENTS.md currently requires `all` as the default.
- **Cheaper first step:** make `--toolsets core` the recommended setup in the README's install examples and leave the default alone.

## P4: measure again, after items 1–5

- [ ] **Run the generated tests**, several times each. They compile, but none has been run in three rounds. Each run leaves a batch behind.
- [ ] **Repeat the benchmark:**
  - Run each MCP at least three times on the same day, alternating which goes first, on the test app and one other app. The fixes were designed from the test app's flow.
  - Run outside this repository, so AGENTS.md isn't in the agent's context.
  - **Record `/context` and `/cost`.** No run has done so yet, so there is still no real token figure.
  - Record the commit, since a local jar reports only `2.0-SNAPSHOT`, and the browser version and viewport.
  - Compare steps 1–7 separately from the wait report and close.
- [ ] **Check in that run:**
  - The targets above are met.
  - `input#status`-style locators are back in the test.
  - The test's login timeout comes from a measured wait. The only explicit wait in this run passed at once, so that fix is still unconfirmed.
  - The duplicate-match note helps when a click hits the wrong element. It is shipped and tested, but no benchmark run is known to have triggered it.

## Working well: don't lose these while cutting tokens

- Toasts with their locator, and the controls they cover (T#35).
- Fields the app filled in (T#28, T#30, T#33).
- Requests that start after a step returned (T#49, T#55).
- Timeout advice that names the slow request (T#7).
- Popup outlines (T#23): ~3,000 characters for 48 controls, against ~13,500 for the same popup in the previous run.
- `By` locators and `[java]` lines, "clickable" meaning not covered, URL changes, passwords never echoed.

## Considered and rejected

- **Holding `sendKeys` open, longer default waits or retries.** These are hidden waits.
- **Failing on ambiguous locators.** A Selenium test wouldn't fail there.
- **JavaScript clicks through a covering toast.** They hide a failure the test will have.
- **Accessibility snapshots, refs and `fill_form`.** They don't translate to Selenium, and the snapshot missed the icon buttons.
- **Moving `getPageOutline` out of `core`.** Output fell by almost a third in the run that first used it.
- **`visibleOnly` without a locator** in `getPageElements`. `getPageOutline` answers that with less output.
- **Returning early when the first check sees no activity.** The idle window is what catches a request that starts shortly after the action.
