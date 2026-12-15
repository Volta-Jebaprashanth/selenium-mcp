# TODO: Selenium MCP improvements

Found by running the same flow with selenium-mcp and Playwright MCP: create a batch in SWMS (Labor → Supervisor → Current Batches) and search for it. On that flow, selenium-mcp was better at producing reliable test material. Playwright was cheaper and less error-prone to explore with. These items close that gap without adding hidden waits or retries.

**Before starting, read [AGENTS.md](AGENTS.md).** Its scope and hard constraints apply to every item here:

- The server is for writing Selenium Java tests. It is not a general browser agent.
- It must not add hidden waits, retries or JavaScript clicks.
- It must not write to stdout.
- Selenium logic goes in `webdriver/`. MCP wrappers go in `tools/`.
- Every new tool goes in a toolset in `tools/Toolsets`.

## How the run was done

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

## How the two compared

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

## P1: these cost real time in this run

- [ ] **Explain failures caused by duplicate matches.**
  When a single-element tool fails and its locator matches more than one element, say so in the failure message:
  *"Locator matches 2 elements; #0 is hidden or behind a modal, #1 is visible and clickable — use `index=1` or `visibleOnly=true`, or scope to `.modal`."*
  - Run evidence:
    - `click id=jobCode` failed with "covered by `.card-header`". The real cause was that the first match was the search panel's field behind the popup.
    - `waitForClickable id=close-button` spent 15s on a hidden first match while a visible match existed.
  - Where: `FilteredBy` / `tools.locator(...)`, or the `tools/` failure strings, so every tool gets it.
  - The behaviour stays plain Selenium; only the message changes.

- [ ] **Shorten long attribute values in `getPageElements`.**
  `PageSourceInspector` puts `src` in `NOTABLE_ATTRS` and outputs it whole, so one call returned about 6 KB of base64 for two icons.
  - Replace `data:` URIs with `data:image/png;base64,…(4.1 KB)`.
  - Cap other attribute values at about 200 characters with the existing `truncate`.

- [ ] **Add a `find` tool that searches by text.**
  It takes visible text such as "Supervisor" and returns each match with a ready-to-use locator and how many elements that locator matches:
  - `By.xpath("//a[normalize-space()='Supervisor']")`: unique
  - `By.id("jobCode")`: 2 matches, so not unique

  It should be in the `core` toolset. Most calls in the Selenium run went to hand-writing XPath to find menu items.

## P2: make exploring as easy as in Playwright

- [ ] **Mark elements inside an open modal or dialog.**
  Detect `.modal.show`, `[role=dialog]` and `<dialog open>`. Mark each element in `getPageElements` as `inModal: true` or `behindModal: true`.
- [ ] **Make `visibleOnly` easier to reach.**
  Either default it to true in `getPageElements`, or list hidden matches after the visible ones.
- [ ] **Show a Java line for every step.**
  Add the Selenium Java for each action to its result, for example `driver.findElement(By.id("addNew-button")).click(); Waits.afterAction(driver);`. The server already knows the `By` and the wait.
- [ ] **Add an outline view of the page.**
  A short indented view of the visible, interactive elements, each with its best locator.
  - Include `role=presentation` images that have an `id`, `title` or `alt`. Playwright's snapshot drops them, which hid the plus, save and close icons on this app.
  - Give each element a locator, not a ref, so whatever the agent explores with can go straight into the test.

## P3: polish

- [ ] **Name a temporary covering element in `isClickable` / `waitForClickable` failures.**
  For example: "blocked by toast `.Toastify__toast`, likely transient". Then the agent knows to use `waitForInvisible` on it.
- [ ] **Explain `waitForClickable` timeouts.**
  On timeout, report the element's state on the last try: hidden, disabled, or covered (and by which element).
- [ ] **Reduce what the gateway costs.**
  Finding the non-`core` tools took one extra `listTools` call per session. Keep `core` small, but put the find/locator tool in it.
