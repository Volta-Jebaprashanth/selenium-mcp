# TODO

Fixes found by exploring a real app (an SWMS Labor → Current Batches create-and-search flow) with selenium-mcp: about 25 tool calls and 19 recorded actions. They're listed in priority order. Each one names the problem, what it cost in that session, and where in the code to fix it.

## 1. Name the requests still in flight when the network wait times out

**Problem:** After the login click, the network wait used its full 10s timeout and reported `1 request(s) in flight - consider ignoreUrls`, without saying which URL that was. The agent can't set `ignoreUrls` without knowing it. The step also returned while the page was still on the login screen, so the agent had to add `waitForInvisible` itself.

**Fix:**
- Track the URLs of pending requests, not just a count, and include them (shortened, at most 3) in the timeout message and the wait report. Example: `network never went idle: GET /api/notifications/poll still in flight - add "notifications/poll" to ignoreUrls`.
- Where: `AutoWaiter` (`Status.pending`, around line 213/291), `wait-tracker.js` (pending set), `WaitRecord`, `AutoWaitMessages` (lines ~103 and ~177).
- Keep it page-script based (no CDP), per AGENTS.md, so the generated `Waits` helper can make the same check.

## 2. Shorten `data:` URIs in `getPageElements` output

**Problem:** `src` is one of the attributes the output includes, and inline icons came back as full base64 `data:image/png;base64,...` strings (several KB each for the save, close and add icons). Most of that response was base64 nobody can use.

**Fix:** In `PageSourceInspector`'s element-description script (`NOTABLE_ATTRS`, ~line 94), replace `data:` values with `data:<mime>;base64,…(<n> bytes)`. Consider a general cap on attribute values too (e.g. 200 chars, with a `…` marker), and add a unit test for both.

## 3. Add `visibleOnly` to `getPageElements`

**Problem:** A broad query returned 278 matches, nearly all hidden dropdown menu items, and the agent had to write a narrower XPath to get past them. The action tools already accept `visibleOnly`, but `getPageElements` doesn't.

**Fix:** Add an optional `visibleOnly` parameter to `PageSourceTools.getPageElements` and pass it through to `Tools.getPageElements(...)`, filtering the same way `ElementMatch` does. Report `totalMatches` as the count after filtering, and add `hiddenSkipped` alongside it.

## 4. Stop over-flagging animation waits

**Problem:** The wait report said 17 of 19 steps need a wait, including `sendKeys` into the username and password fields ("set off 1-2 animation(s)"). Those are almost certainly CSS focus/hover transitions. A generated test would get an `animationsIdle` call after nearly every step, which makes it slower and harder to read without making it more reliable.

**Fix (in `wait-tracker.js` only, per AGENTS.md):**
- Ignore short transitions (e.g. `duration < 150ms`) and transitions only of decorative properties (`box-shadow`, `outline`, `border-color`, `background-color`, `color`) on the element that has focus or hover.
- In the report, mark steps that only set off animations (no requests, nothing covered) as optional, separate from waits that are required.
- Check that `WaitCodeGenerator`'s embedded tracker still carries over to the Java 11 helper.

## 5. Let the `text` locator match `title`, `alt` and `aria-label`

**Problem:** The "Add New" plus icon is an `<img>` with `title="Add New"` and `alt="Add Button"` but no text, and the agent needed a hand-written XPath to find it.

**Fix:** Either add a new `label` strategy in `Locators.toBy()` that matches `aria-label`, `title`, `alt`, or the text of an associated `<label for>`, or document clearly that `text` only matches visible text. Prefer the new strategy so existing `text` locators behave the same. Add it to the strategy lists in the tool descriptions and the README.

## 6. Optional: a faster wait setting for repeat runs

**Problem:** Every step pays at least ~0.8s (500ms network idle + 300ms animation idle), even when nothing changed. That's about 15s across this flow, before counting the 10s login timeout.

**Fix (low priority):** If a step's first status check finds no requests started and no animations, return right away instead of waiting out the full idle windows. Make sure the recorded `WaitRecord` is the same either way, so the wait report doesn't depend on timing.

## Worked well — keep it working

- `getPageElements` `clickable`/`coveredBy` flags: they told apart duplicate ids (`jobCode` in the search panel vs the popup).
- Click retry while covered, which reported `ElementClickInterceptedException` and `Waits.clickable` (the success toast over the popup's close button).
- The wait report's mapping from each step to a `Waits.*` call.
