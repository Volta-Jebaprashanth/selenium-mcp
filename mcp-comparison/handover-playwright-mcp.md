# Handover: playwright-mcp

## 0. Run info
- **MCP + version:** playwright-mcp (`mcp__playwright__*`). The server reported no version in any tool output, and I made no call to find it.
- **Model:** Claude Opus 5.5 (`claude-opus-5-5`), in Claude Code (VS Code extension)
- **Date:** 2026-12-16
- **Browser/headless:** The server didn't report the browser or the headless mode. Snapshots and console logs were written to `.playwright-mcp/` in the workspace.
- **Start epoch:** 1797412772. **End epoch:** 1797412974. **Total wall-clock:** 202 s
- **Final outcome:** PASS. Batch **C872315** (prefix C, status F, job code CLDOXG) was created and saved ("Saved Successfully" toast). Searching by batch number returned exactly 1 row with the matching number, status and job code.
- **/context and /cost:** USER TO FILL

## 1. Step summary table
| Step | Result (pass/fail) | Seconds | Browser tool calls | Failed calls | Inspection calls before first action | Notes |
|---|---|---|---|---|---|---|
| 1 Open app | pass | 45 | 2 (#1–2) | 0 | 0 | `navigate` saved the snapshot to a .yml file rather than returning it, so a second `snapshot` call was needed to see the login form |
| 2 Log in | pass | 11 | 2 (#3–4) | 0 | 0 | `fill_form` + `click` by ref. The URL changed to `#/swms/appinfo`, but the result gave no other sign that login succeeded |
| 3 Menu navigation | pass | 14 | 6 (#5–10) | 0 | 1 | `find` → `click` for each of the 3 levels. `find` was cheap and precise |
| 4 Plus icon | pass | 16 | 5 (#11–15) | 1 (#12) | 4 | The plus icon is **missing from the accessibility snapshot** (it's an `<img>` with no alt). Found it with `evaluate` over the DOM: `img#addNew-button[title="Add New"]` |
| 5 Fill + save | pass | 47 | 14 (#16–29) | 1 (#23) | 3 | No Save control in the dialog snapshot either (`img#save-button`). Duplicate `id="jobCode"` caused a strict-mode error. One oversized `evaluate` output (~17.5k chars, my query) |
| 6 Close + search | pass | 24 | 6 (#30–35) | 1 (#33) | 0 | Duplicate `id="batchNumber"` on 100 dropdown items caused a strict-mode error. Fixed with `input#batchNumber` |
| 7 Verify | pass | 39 | 2 (#36–37) | 0 | n/a (all inspection) | Table snapshot showed 1 row: C872315 / F / 0 / CLDOXG / 12/16/26 |
| Pre-step-1 | n/a | 6 | 0 | 0 | n/a | 1 `ToolSearch` to load 13 of the deferred Playwright tool schemas |

Seconds are measured between `date` calls, so they include my reasoning time.

## 2. Totals
- **Total browser tool calls:** 37. **Failed calls:** 3 (#12, #23, #33). **Retries:** 3 (#13 replaced #12, #24 retried #23, #34 retried #33). Two calls didn't get what I wanted but didn't error: #11 (no match) and #31 (left it unclear whether the dialog was still open).
- **Calls by tool name:** click 13, find 8, snapshot 6, evaluate 5, type 3, navigate 1, fill_form 1. Never used: wait_for, select_option, press_key, screenshot, hover, close.
- **Inspection/read vs action:** 19 inspection (snapshot 6 + find 8 + evaluate 5) vs 18 action (click 13, type 3, fill_form 1, navigate 1)
- **Tool-output characters:** about 54,000 in total
- **5 largest outputs:**
  1. #18 `evaluate`, step 5, ~17,500 chars: every `img/svg/button` in the dialog, mostly 200+ hidden dropdown-item buttons. My query was too broad. It did show the `id="jobCode"` duplication and `#save-button`/`#close-button`.
  2. #17 `snapshot` (target = dialog), step 5, ~7,500 chars: the whole batch form, including a large KVI section that wasn't needed
  3. #13 `snapshot` (full page), step 4, ~5,800 chars: nav menu, search panel, empty grid. It didn't include the plus icon.
  4. #16 `find` (regex prefix/status/job code/save), step 5, ~3,000 chars: matches from both the background search panel and the dialog
  5. #36 `snapshot` (target = table), step 7, ~2,300 chars: grid header + the 1 result row
- **Tools exposed at start:** 0 loaded. All 25 `mcp__playwright__*` tools were deferred. **Discovery overhead:** 1 `ToolSearch` call (13 schemas, ~9k chars), not counted in the browser calls. Actions don't return snapshots inline (they go to a file), so every action was followed by a `find` or a targeted `snapshot`. That pattern accounts for about 8 extra calls.

## 3. Full tool-call log
| # | Step | Tool | Args (short) | Output chars | OK? | Note |
|---|---|---|---|---|---|---|
| 1 | 1 | browser_navigate | app URL | ~520 | ✅ | Snapshot only as a file link (`.playwright-mcp/page-*.yml`) |
| 2 | 1 | browser_snapshot | full page | ~480 | ✅ | Login form: textbox "UserID" e15, "Password" e18, button "Login" e21 |
| 3 | 2 | browser_fill_form | e15=<test-user>, e18=****** | ~200 | ✅ | Echoed `getByRole('textbox',{name:'Password'}).fill('…')` with the **plain-text password** in the output |
| 4 | 2 | browser_click | e21 Login | ~480 | ✅ | URL → `#/swms/appinfo` |
| 5 | 3 | browser_find | text "Labor" | ~500 | ✅ | listitem e55 |
| 6 | 3 | browser_click | e55 | ~470 | ✅ | Expanded submenu (no snapshot inline) |
| 7 | 3 | browser_find | text "Supervisor" | ~520 | ✅ | listitem e224 |
| 8 | 3 | browser_click | e224 | ~470 | ✅ | |
| 9 | 3 | browser_find | text "Current Batches" | ~600 | ✅ | listitem e237 |
| 10 | 3 | browser_click | e237 | ~500 | ✅ | URL → `#/swms/labor/supervisor/currentbatches` |
| 11 | 4 | browser_find | regex `/add\|plus\|create\|new/i` | ~60 | ⚠️ | No matches. The icon has no accessible name |
| 12 | 4 | browser_snapshot | target "main" | ~50 | ❌ | `"main" does not match any elements` (no `<main>` landmark) |
| 13 | 4 | browser_snapshot | full page | ~5,800 | ✅ | No plus icon. Only the `img [aria-hidden]` back chevron in the header |
| 14 | 4 | browser_evaluate | icons inside e258 | ~1,300 | ✅ | Found `IMG#addNew-button title=Add New`, `#refresh-button`, `#close-button`, `.loader-icon` spinner |
| 15 | 4 | browser_click | `#addNew-button` | ~450 | ✅ | Dialog opened (didn't know until #16) |
| 16 | 5 | browser_find | regex prefix/status/job code/save | ~3,000 | ⚠️ | Found the dialog fields. Save not found; the matches were mixed with the background search panel |
| 17 | 5 | browser_snapshot | target e383 (dialog) | ~7,500 | ✅ | All textboxes unnamed. No Save button in the a11y tree |
| 18 | 5 | browser_evaluate | dialog img/svg/button + inputs | ~17,500 | ✅ | Too broad (my fault). Got ids: batchPrefix, status, batchNo, jobCode, save-button, close-button; dropdown items reuse `id="jobCode"` |
| 19 | 5 | browser_type | `#batchPrefix` = "c" | ~100 | ✅ | |
| 20 | 5 | browser_click | `input#status` | ~450 | ✅ | Opens the custom dropdown |
| 21 | 5 | browser_snapshot | target e469 | ~1,000 | ✅ | menu: A-ACTIVE, C-COMPLETED, F-FUTURE, M-MERGED (menuitems) |
| 22 | 5 | browser_click | e786 "F - FUTURE" | ~460 | ✅ | |
| 23 | 5 | browser_click | `input#jobCode` | ~550 | ❌ | Strict mode: 2 inputs with `id=jobCode` (search panel + dialog). Error listed both with classes, so it was easy to act on |
| 24 | 5 | browser_click | `input#jobCode.swms-labor-batch-input` | ~470 | ✅ | Retry of #23 |
| 25 | 5 | browser_find | regex `/menuitem/`, max 2 | ~1,100 | ✅ | 148 matches. First items: CLDNOR-EYNYXR, CLDOXG-COOLER LOADER, … |
| 26 | 5 | browser_click | e795 "CLDOXG-COOLER LOADER" | ~470 | ✅ | |
| 27 | 5 | browser_evaluate | read input values | ~400 | ✅ | batchPrefix=**C** (upper-cased by the app), status=F, **batchNo=C872315** (generated before Save), jobCode=CLDOXG |
| 28 | 5 | browser_click | `#save-button` | ~520 | ✅ | No result info in the response except "new console entries" |
| 29 | 5 | browser_find | regex success/saved/error/C872315 | ~900 | ✅ | `alert` "Saved Successfully"; dialog re-rendered (new refs) showing BATCH C872315 |
| 30 | 6 | browser_click | `[role=dialog] #close-button` | ~470 | ✅ | |
| 31 | 6 | browser_find | regex dialog/BATCH NUMBER, max 2 | ~900 | ⚠️ | Inconclusive: 3 matches, 2 shown; couldn't tell if the dialog was gone |
| 32 | 6 | browser_evaluate | count dialogs + search input ids | ~800 | ✅ | dialogs=0; search inputs `#batchNumber`, `#jobCode`, …; SEARCH button has no id |
| 33 | 6 | browser_type | `#batchNumber` | ~1,600 | ❌ | Strict mode: 101 elements with `id=batchNumber` (input + 100 dropdown menuitem buttons) |
| 34 | 6 | browser_type | `input#batchNumber` = C872315 | ~100 | ✅ | Retry of #33 |
| 35 | 6 | browser_click | e340 SEARCH | ~470 | ✅ | |
| 36 | 7 | browser_snapshot | target e346 (table) | ~2,300 | ✅ | 1 row: C872315, F, 0, CLDOXG, 12/16/26 |
| 37 | 7 | browser_evaluate | row structure | ~900 | ✅ | Real `TABLE.condensed-table > TBODY > TR > TD`; 1 row in tbody; batch number is inside a nested `button.swms-po-button-status-button` |

## 4. Locators
| Element | Locator used in session | Locator for the Java test | Strategy | Unique? | Stability 1-5 + why |
|---|---|---|---|---|---|
| UserID input | ref e15 (role textbox "UserID") | `//input[@placeholder='UserID' or @aria-label='UserID']` | xpath | assumed | 3. **Guess**: I didn't inspect the DOM, so I don't know where the accessible name comes from |
| Password input | ref e18 | `input[type='password']` | css | assumed | 3. Guess, same reason |
| Login button | ref e21 (role button "Login") | `//button[normalize-space()='Login']` | xpath/text | yes (only button in form) | 4 |
| Labor / Supervisor / Current Batches menu items | refs e55/e224/e237 (listitem by text) | `//li[normalize-space()='Labor']` etc. | xpath/text | yes in session (submenus are sibling lists, so the `li` text is only its own label) | 3. Text-based. Assumes `role=listitem` is a real `<li>` |
| Plus (Add New) icon | `#addNew-button` | `By.id("addNew-button")` | id | yes | 5. Semantic id |
| Batch prefix | `#batchPrefix` | `By.id("batchPrefix")` | id | yes | 5 |
| Batch status input | `input#status` | `[role='dialog'] input#status` | css | yes in dialog (I didn't check whether the search panel has `#status`, so I scoped it to the dialog) | 4 |
| Status option F | ref e786 (menuitem "F - FUTURE") | `//*[@role='dialog']//*[@role='menuitem'][normalize-space()='F - FUTURE']` | xpath/text | yes | 3. Assumes the accessible name is the element text (not a title attribute) |
| Job code input | `input#jobCode.swms-labor-batch-input` | `[role='dialog'] input#jobCode` | css | yes when scoped (page has 2 inputs + many buttons with `id=jobCode`) | 3. **Duplicate ids** on the page; scoping needed |
| Job code option | ref e795 (menuitem "CLDOXG-COOLER LOADER") | `//*[@role='dialog']//*[@role='menuitem'][starts-with(normalize-space(),'CLDOXG')]` | xpath/text | yes | 3. Test data dependency on job code CLDOXG existing |
| Generated batch number | evaluate `input#batchNo` value | `[role='dialog'] input#batchNo` (read `value`) | css | yes | 5 |
| Save icon | `#save-button` | `[role='dialog'] #save-button` | css | yes | 5 |
| Saved toast | find → `alert` "Saved Successfully" | `//*[@role='alert'][contains(normalize-space(),'Saved Successfully')]` | xpath | yes | 4 |
| Close icon | `[role=dialog] #close-button` | `[role='dialog'] #close-button` | css | yes when scoped (page header has a hidden `#close-button` too) | 4 |
| Batch number search input | `input#batchNumber` | `input#batchNumber` | css | yes with tag (100 dropdown buttons also have `id=batchNumber`) | 3. `By.id` would match the first in document order, which may be the input but relies on DOM order |
| SEARCH button | ref e340 | `//button[normalize-space()='SEARCH']` | xpath/text | yes in session | 4. No id |
| Result row | ref e2203 (row) | `//table[contains(@class,'condensed-table')]/tbody/tr[.//button[contains(@class,'swms-po-button-status-button') and normalize-space()='C872315']]` | xpath | yes | 4 |
| Row cells (status, job code) | snapshot cells | `./td[3]`, `./td[5]` relative to the row | xpath | yes | 3. Column-position based; confirmed TD order via #37 |
| Loading spinner | `.loader-icon` (seen in #14, hidden) | `.loader-icon` | css | assumed | 2. **Never seen visible.** The wait is a guess |

**Were locators directly usable in Selenium?** Partly. The **refs (e15, e786…) are not usable at all** outside the session. The generated Playwright code (`getByRole('menuitem', {name: 'F - FUTURE'})`, `getByRole('listitem').filter({hasText:'Labor'})`) had to be translated by hand into XPath on role/text, and I had to guess whether the name came from text, aria-label or placeholder. Every stable id (`addNew-button`, `save-button`, `batchPrefix`, `batchNo`, `batchNumber`) came from **my own `evaluate` DOM queries**, not from the snapshot. The snapshot shows no ids or classes, and it **omits the icon buttons entirely**. Effort: 4 evaluate calls (#14, #18, #32, #37), ~20k chars. The strict-mode errors (#23, #33) helped, because they revealed the duplicate ids a Selenium `By.id` would hit.

## 5. Synchronization / waits
The MCP **never told me** whether it waited. Playwright clicks auto-wait for actionability, but no result said whether a wait happened or how long it took. Every step passed the first time, without `browser_wait_for`. I can't say from this session which steps needed a wait, so every wait below is defensive, from **guess** or general knowledge of the UI pattern.

| Step | Needed a wait? | How I found out | Explicit wait in the Java test |
|---|---|---|---|
| 1 Open | Unknown | Guess | `visibilityOfElementLocated(userId)` |
| 2 Login | Likely (route change) | URL changed in #4's result | `urlContains("/swms/appinfo")`, then menu item visible |
| 3 Menu | Unknown (submenu expand, maybe animated) | Guess | `elementToBeClickable` for each submenu item; `urlContains("currentbatches")` |
| 4 Plus icon | Unknown | Guess | `elementToBeClickable(addNew)` + `visibilityOfElementLocated([role=dialog])` |
| 5 Dropdowns | Menu open | Snapshot #21 showed `menu` after click | `elementToBeClickable(menuitem)` |
| 5 Batch no. generated | **Probably an XHR** (value appeared after the prefix was entered, before Save) | Saw it only in #27; when it filled in is unknown | `attributeToBeNotEmpty(batchNo, "value")` |
| 5 Save | XHR + toast | Toast found in #29 | `visibilityOfElementLocated(savedToast)` |
| 6 Close | Popup close | #32 showed dialogs=0 | `invisibilityOfElementLocated([role=dialog])` |
| 6/7 Search | Grid refresh (XHR) | Guess. A `.loader-icon` spinner exists in the DOM (#14) | `invisibilityOfElementLocated(.loader-icon)` + `visibilityOfElementLocated(resultRow)` |

**Wait reports / code snippets:** playwright-mcp has no wait-report or wait-snippet tool, so I used none.

## 6. Hard spots
- **Plus icon (step 4), 5 calls, 1 failed.** The `<img id="addNew-button" title="Add New">` is invisible to the accessibility snapshot, `find` (#11), and a `main` target (#12, no landmark). Solved by DOM `evaluate` (#14).
- **Save / Close icons in the modal (step 5/6).** Same issue: `img#save-button` and `img#close-button` are not in the a11y tree. Found via the broad `evaluate` (#18, 17.5k chars). The output was so large because the query was too broad.
- **Duplicate ids (job code, batch number), 2 failed calls.** The app gives each dropdown menu-item button the same id as its input (`id="jobCode"` ×~100, `id="batchNumber"` ×100), and the search panel and dialog both have `input#jobCode`. Playwright's strict mode failed loudly (#23, #33), and both were fixed in 1 retry each with tag/class/scope qualification. A Selenium `By.id` would *silently* pick the first match, so this matters for the test.
- **Custom dropdowns (status F, job code), 2 + 4 calls.** Not native `<select>`; `select_option` doesn't apply. Click the input → menu of `menuitem`s → click item. Easy once the input was found. The job code list has 148 entries; `find` with `maxResults` kept that cheap.
- **Unnamed form fields.** Every dialog textbox is unnamed in the snapshot; labels are sibling `<p>`s, not `<label for>`. The snapshot was useless for identifying fields, so I relied on DOM ids.
- **Confirming state after actions.** Action results don't include the snapshot (only a file path), so after each action I needed a `find`/`snapshot` to see what happened (e.g. #29 for the save toast, #31–32 for dialog closed).

## 7. Feedback quality
- **Page understanding: 3/5.** `find` was quick and cheap for text items (menu, menuitems). But the snapshot missed every icon button, and form fields were unnamed, so 4 `evaluate` calls were needed.
- **Error messages: 5/5.** The strict-mode errors (#23, #33) listed each matching element with its HTML and a suggested locator, so I fixed each in one retry.
- **Output size / noise: 3/5.** Action results are small (~450 chars) because snapshots go to files. But the snapshots I did need were large (dialog 7.5k, page 5.8k), and the biggest output (#18, 17.5k) was my own query.
- **Translatability to Selenium Java: 2/5.** Refs and `getByRole` code don't map to `By`. The stable ids came only from hand-written JS. It reported no waits and no Selenium exception equivalents.
- **Confidence the generated test passes first time: 3/5.** The flow and the core ids are confirmed. The login locators, menu `li` tag, status menuitem naming, and the spinner wait are unverified guesses (see §8).

## 8. Generated Selenium Java test

```java
// ===== src/test/java/swms/pages/BasePage.java =====
package swms.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.time.Duration;

public abstract class BasePage {
    protected static final Duration TIMEOUT = Duration.ofSeconds(20);
    protected final WebDriver driver;
    protected final WebDriverWait wait;

    protected BasePage(WebDriver driver) {
        this.driver = driver;
        this.wait = new WebDriverWait(driver, TIMEOUT);
    }

    protected WebElement visible(By by) {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(by));
    }

    protected WebElement clickable(By by) {
        return wait.until(ExpectedConditions.elementToBeClickable(by));
    }

    protected void type(By by, String text) {
        WebElement el = visible(by);
        el.clear();
        el.sendKeys(text);
    }
}

// ===== src/test/java/swms/pages/LoginPage.java =====
package swms.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.ExpectedConditions;

public class LoginPage extends BasePage {
    // ASSUMPTION: accessible name "UserID" comes from placeholder or aria-label (not inspected in session)
    private final By userId = By.xpath("//input[@placeholder='UserID' or @aria-label='UserID']");
    private final By password = By.cssSelector("input[type='password']");
    private final By loginButton = By.xpath("//button[normalize-space()='Login']");

    public LoginPage(WebDriver driver) {
        super(driver);
    }

    public LoginPage open(String baseUrl) {
        driver.get(baseUrl);
        visible(userId);
        return this;
    }

    public MainMenu loginAs(String user, String pass) {
        type(userId, user);
        type(password, pass);
        clickable(loginButton).click();
        wait.until(ExpectedConditions.urlContains("/swms/appinfo"));
        return new MainMenu(driver);
    }
}

// ===== src/test/java/swms/pages/MainMenu.java =====
package swms.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.ExpectedConditions;

public class MainMenu extends BasePage {
    public MainMenu(WebDriver driver) {
        super(driver);
    }

    private By menuItem(String label) {
        // Submenus are sibling <ul>s, so the <li> text is just its own label (seen in snapshot)
        return By.xpath("//nav//li[normalize-space()='" + label + "']");
    }

    public CurrentBatchesPage openCurrentBatches() {
        clickable(menuItem("Labor")).click();
        clickable(menuItem("Supervisor")).click();
        clickable(menuItem("Current Batches")).click();
        wait.until(ExpectedConditions.urlContains("/labor/supervisor/currentbatches"));
        return new CurrentBatchesPage(driver);
    }
}

// ===== src/test/java/swms/pages/CurrentBatchesPage.java =====
package swms.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;

import java.util.List;

public class CurrentBatchesPage extends BasePage {
    private final By addNewButton = By.id("addNew-button");
    // Dropdown menu items reuse id="batchNumber" -> qualify with the tag
    private final By batchNumberFilter = By.cssSelector("input#batchNumber");
    private final By searchButton = By.xpath("//button[normalize-space()='SEARCH']");
    // ASSUMPTION: spinner seen in DOM (hidden) but never observed visible during the session
    private final By loader = By.cssSelector(".loader-icon");

    public CurrentBatchesPage(WebDriver driver) {
        super(driver);
        visible(addNewButton);
    }

    public BatchDialog clickAddNew() {
        clickable(addNewButton).click();
        return new BatchDialog(driver);
    }

    public CurrentBatchesPage searchByBatchNumber(String batchNumber) {
        type(batchNumberFilter, batchNumber);
        clickable(searchButton).click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(loader));
        wait.until(ExpectedConditions.visibilityOfElementLocated(resultRow(batchNumber)));
        return this;
    }

    private By resultRow(String batchNumber) {
        return By.xpath("//table[contains(@class,'condensed-table')]/tbody/tr"
                + "[.//button[contains(@class,'swms-po-button-status-button') and normalize-space()='"
                + batchNumber + "']]");
    }

    public List<WebElement> resultRows() {
        return driver.findElements(By.xpath("//table[contains(@class,'condensed-table')]/tbody/tr"));
    }

    public String statusOf(String batchNumber) {
        return visible(resultRow(batchNumber)).findElement(By.xpath("./td[3]")).getText().trim();
    }

    public String jobCodeOf(String batchNumber) {
        return visible(resultRow(batchNumber)).findElement(By.xpath("./td[5]")).getText().trim();
    }
}

// ===== src/test/java/swms/pages/BatchDialog.java =====
package swms.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.ExpectedConditions;

public class BatchDialog extends BasePage {
    private static final String DIALOG = "[role='dialog'] ";
    private final By dialog = By.cssSelector("[role='dialog']");
    private final By batchPrefix = By.id("batchPrefix");
    private final By statusInput = By.cssSelector(DIALOG + "input#status");
    // Search panel also has input#jobCode, and menu items reuse the id -> scope to dialog
    private final By jobCodeInput = By.cssSelector(DIALOG + "input#jobCode");
    private final By batchNo = By.cssSelector(DIALOG + "input#batchNo");
    private final By saveButton = By.cssSelector(DIALOG + "#save-button");
    // Page header also has a (hidden) #close-button -> scope to dialog
    private final By closeButton = By.cssSelector(DIALOG + "#close-button");
    private final By savedToast = By.xpath("//*[@role='alert'][contains(normalize-space(),'Saved Successfully')]");

    public BatchDialog(WebDriver driver) {
        super(driver);
        visible(dialog);
        visible(batchPrefix);
    }

    private By menuItemExact(String text) {
        return By.xpath("//*[@role='dialog']//*[@role='menuitem'][normalize-space()='" + text + "']");
    }

    private By menuItemStartingWith(String prefix) {
        return By.xpath("//*[@role='dialog']//*[@role='menuitem'][starts-with(normalize-space(),'" + prefix + "')]");
    }

    public BatchDialog enterPrefix(String prefix) {
        type(batchPrefix, prefix);
        return this;
    }

    public BatchDialog selectStatus(String optionText) {   // e.g. "F - FUTURE"
        clickable(statusInput).click();
        clickable(menuItemExact(optionText)).click();
        wait.until(ExpectedConditions.attributeToBe(statusInput, "value", optionText.substring(0, 1)));
        return this;
    }

    public BatchDialog selectJobCode(String jobCode) {     // e.g. "CLDOXG"
        clickable(jobCodeInput).click();
        clickable(menuItemStartingWith(jobCode)).click();
        wait.until(ExpectedConditions.attributeToBe(jobCodeInput, "value", jobCode));
        return this;
    }

    /** Batch number is generated by the app (observed before Save, e.g. C872315). */
    public String generatedBatchNumber() {
        wait.until(ExpectedConditions.attributeToBeNotEmpty(visible(batchNo), "value"));
        return driver.findElement(batchNo).getAttribute("value").trim();
    }

    public BatchDialog save() {
        clickable(saveButton).click();
        visible(savedToast);
        return this;
    }

    public CurrentBatchesPage close() {
        clickable(closeButton).click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(dialog));
        return new CurrentBatchesPage(driver);
    }
}

// ===== src/test/java/swms/tests/CreateBatchTest.java =====
package swms.tests;

import io.github.bonigarcia.wdm.WebDriverManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import swms.pages.BatchDialog;
import swms.pages.CurrentBatchesPage;
import swms.pages.LoginPage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreateBatchTest {
    private static final String BASE_URL =
            "https://swms.example.com/#/";
    private WebDriver driver;

    @BeforeEach
    void setUp() {
        WebDriverManager.chromedriver().setup();
        ChromeOptions options = new ChromeOptions();
        options.addArguments("--window-size=1920,1080");
        driver = new ChromeDriver(options);   // no implicit wait: explicit waits only
    }

    @AfterEach
    void tearDown() {
        if (driver != null) {
            driver.quit();
        }
    }

    @Test
    void createFutureBatchAndFindItBySearch() {
        String user = System.getProperty("swms.user", "<test-user>");
        String password = System.getProperty("swms.password"); // pass with -Dswms.password=******

        CurrentBatchesPage batches = new LoginPage(driver)
                .open(BASE_URL)
                .loginAs(user, password)
                .openCurrentBatches();

        BatchDialog dialog = batches.clickAddNew()
                .enterPrefix("c")
                .selectStatus("F - FUTURE")
                .selectJobCode("CLDOXG");

        String batchNumber = dialog.generatedBatchNumber();
        assertTrue(batchNumber.startsWith("C"), "Batch number should start with prefix C: " + batchNumber);

        batches = dialog.save().close();
        batches.searchByBatchNumber(batchNumber);

        assertEquals(1, batches.resultRows().size(), "Exactly one row expected for " + batchNumber);
        assertEquals("F", batches.statusOf(batchNumber));
        assertEquals("CLDOXG", batches.jobCodeOf(batchNumber));
    }
}
```

**Assumptions / guesses in the code:**
1. **Login locators.** I never inspected the login inputs' DOM. The "UserID" name is assumed to come from `placeholder` or `aria-label`, and the password field is assumed to be `type=password`.
2. **Menu items are `<li>` inside `<nav>`.** The snapshot showed role `listitem` under `navigation`, which I assumed are real tags.
3. **Status/job-code menu items carry `role="menuitem"` with visible text** equal to the accessible name. Only confirmed for the batch-number dropdown buttons (via the #33 error HTML), not for these two menus.
4. **`.loader-icon` invisibility wait** is defensive. I never saw the spinner visible, and the MCP didn't report any waiting.
5. **Batch number generated before Save** (seen in #27). The test reads it before saving. I don't know whether it can change on save; the session's dialog still showed C872315 after saving (#29).
6. **Job code CLDOXG exists** in the test site's data (site 194). That's a test-data dependency.
7. `sendKeys` vs Playwright's `fill`. The session used `fill`, which sets the value without keystrokes. I assume `sendKeys("c")` triggers the same batch-number generation.
8. The batch-number cell text also contains hidden "View & Edit / Delete" menu text (#37), so the row is matched on the inner `button.swms-po-button-status-button` text, not on `td[2]` text.
9. "Exactly one row" relies on the search filtering on an exact batch number (true in the session, 1 row).
10. No wait reports or code snippets were used; playwright-mcp offers none.

## 9. Wishlist
1. **Include icon-only clickable elements in the snapshot** (#11–14, #18). `browser_snapshot` should list `<img>`/`<svg>` elements with a click handler or `cursor:pointer`, using `title` as the name (e.g. `img "Add New" [ref=…]`). That would have saved 3 calls and ~19k chars.
2. **Show `id`/`name`/`data-*` attributes in snapshot nodes, at least as an option** (#17, #18, #32). For example, `textbox [id=batchPrefix] [ref=e418]`. All 4 `evaluate` calls existed only to get Selenium-usable ids.
3. **Report waits.** Action results should say whether the action auto-waited and on what (e.g. "click waited 1.2 s for element to be stable/not covered", "network requests in flight after click: POST /batch"). #28 (save) and #35 (search) gave no sign that XHRs or a grid refresh happened, so every wait in §5 is a guess.
4. **Warn about duplicate ids proactively** (#23, #33). Strict-mode errors were good, but a `find`/`snapshot` note like "id=batchNumber is used by 101 elements" would have prevented both failed calls. Selenium `By.id` would pick one silently.
5. **Return a short state diff after each action instead of only a snapshot file link** (#1, #15, #28, #30). For example "dialog opened", "alert: Saved Successfully", "dialog closed". That would have removed the follow-up `snapshot`/`find`/`evaluate` calls (#2, #16, #29, #31, #32). Also **redact typed passwords** in the echoed code (#3 printed the plain-text password).
