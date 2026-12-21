# Handover: selenium-mcp
## 0. Run info
- MCP + version: selenium-mcp 2.0-SNAPSHOT (from `getStatus`)
- Model: Claude Opus 5.5 (`claude-opus-5-5`)
- Date: 2026-12-21
- Browser: Chrome 158.0.8127.108, headed (`headless` not set), window 1920x1080, `networkIdleMillis=500`, `animationIdleMillis=300`, no implicit wait
- Start epoch 1797844152; browser closed 1797844361 (209 s); end epoch 1797844478, after this file was written. Total wall-clock: 326 s
- Final outcome: **PASS** for flow steps 1-7: batch `C100001` was created, searched for, and was the only row in the grid (status F, job code JOB01). Step 8: the Java test is written but was **not compiled or run**, because the rules allowed only browser tools and `date`.
- /context and /cost numbers: USER TO FILL
- Test data left behind: batch `C100001` was not deleted.

## 1. Step summary table
Seconds run from one step's `date` to the next, so they include model time and the tool's own waits.

| Step | Result (pass/fail) | Seconds | Browser tool calls | Failed calls | Inspection calls before first action | Notes |
|---|---|---|---|---|---|---|
| Setup | n/a | 5 | 0 | 0 | 0 | Loading tool schemas |
| 1 Open app | pass | 23 | 4 | 0 | 0 | Includes `getStatus` and `openBrowser` |
| 2 Log in | pass | 44 | 10 | 0 | 0 | Login request outlasted the 10 s network-idle limit; 7 calls spent working out the state afterwards |
| 3 Labor > Supervisor > Current Batches | pass | 17 | 7 | 0 | 1 | Outline never listed the side menu |
| 4 Plus icon | pass | 10 | 3 | 0 | 0 | `By.id("addNew-button")` came from the step 3 outline |
| 5 Fill and save | pass | 37 | 13 | 0 | 0 | Unnamed dropdown buttons needed label-based XPath |
| 6 Close and search | pass | 43 | 15 | 0 | 0 | Most expensive step: typeahead field missing from the outline, delayed filter |
| 7 Verify batch | pass | 5 | 2 | 0 | 2 (assertion only) | One row, exact batch number |
| 8 Write test | written, not run | 142 | 5 | 0 | n/a | Wait report, snippets, 2 locator checks, close. Seconds include writing this file |

## 2. Totals
- Total browser tool calls: **59**. Calls that returned an error: **0**.
- Calls that succeeded but did not give what I wanted: **9** (#8, #10, #11, #12, #14, #17, #45, #47, #49).
- Retries: 0 repeated actions. 3 repeated outlines after login (#10, #12, #14).
- Calls by tool name: getPageElements 16, click 14, getPageOutline 10, takeScreenshot 7, sendKeys 4, getStatus 1, openBrowser 1, navigate 1, waitForInvisible 1, pressKey 1, getWaitReport 1, getWaitCodeSnippets 1, closeBrowser 1.
- Inspection/read calls: 33 (16 getPageElements, 10 outlines, 7 screenshots). Action calls: 20 (navigate, 14 clicks, 4 sendKeys, 1 key). Other: 6 (3 session/status, 1 explicit wait, 2 wait-code guidance).
- Sum of tool-output characters: about **52,000**, plus 7 viewport screenshots returned as images. All character counts here are estimates by eye, not measured.
- 5 largest outputs:

| Tool | Step | Chars (approx.) | Contents |
|---|---|---|---|
| getWaitReport (#55) | 8 | 6,300 | 15 of 20 actions that need a wait, long URLs and XPaths repeated |
| getPageElements (#18) | 3 | 3,500 | 17 side-menu links as JSON |
| getPageOutline (#23) | 4 | 3,000 | 48 controls in the Batch popup |
| getPageElements (#26) | 5 | 2,950 | One dropdown button with its 26 ancestors |
| getWaitCodeSnippets (#56) | 8 | 2,900 | Wait rules, setup line, path of the generated `Waits.java` |

- Tools exposed at start: 26 (core toolset). Discovery overhead: 1 ToolSearch call by the client, loading 22 schemas. `listTools`, `describeTool` and `callTool` were not needed.

## 3. Full tool-call log
"Partly" means that the call returned normally but did not give what I needed.

| # | Step | Tool | Args (short) | Output chars | OK? | Note |
|---|---|---|---|---|---|---|
| 1 | 1 | getStatus | - | 55 | yes | Version |
| 2 | 1 | openBrowser | chrome, 1920x1080, network 500, animation 300 | 640 | yes | |
| 3 | 1 | navigate | app URL | 420 | yes | 1 animation reported |
| 4 | 1 | getPageOutline | - | 260 | yes | 4 elements, all login locators |
| 5 | 2 | sendKeys | id=username, `<test-user>` | 125 | yes | |
| 6 | 2 | sendKeys | id=password, ****** | 125 | yes | |
| 7 | 2 | click | id=LoginSignIn | 1,230 | yes | Network wait hit its 10 s limit with `/auth/login` in flight; clearly reported |
| 8 | 2 | getPageOutline | - | 300 | partly | Still the login page, button disabled |
| 9 | 2 | waitForInvisible | id=LoginSignIn, 60 s | 200 | yes | Already gone on first check |
| 10 | 2 | getPageOutline | - | 270 | partly | 2 logos only, "covered by div.modal.fade" |
| 11 | 2 | getPageElements | css=div.modal.fade, descendants | 70 | partly | 0 matches: loading modal had gone |
| 12 | 2 | getPageOutline | - | 190 | partly | Still only 2 logos |
| 13 | 2 | takeScreenshot | viewport | image | yes | Showed the full side menu |
| 14 | 2 | getPageOutline | - | 190 | partly | Menu visible on screen, still not listed |
| 15 | 3 | getPageElements | text=Labor, ancestors | 900 | yes | Unique `<a>` |
| 16 | 3 | click | text=Labor | 1,560 | yes | Also reported the late URL change and spinner from login |
| 17 | 3 | getPageOutline | - | 190 | partly | Submenu not listed either |
| 18 | 3 | getPageElements | css=.app-menu-container a | 3,500 | yes | Workaround for #17 |
| 19 | 3 | click | xpath Supervisor link | 330 | yes | |
| 20 | 3 | click | xpath Current Batches link | 620 | yes | 11 requests, 4.2 s, URL change reported |
| 21 | 3 | getPageOutline | - | 1,450 | yes | Plus icon and SEARCH found; 9 buttons share one id, no labels |
| 22 | 4 | click | id=addNew-button | 300 | yes | |
| 23 | 4 | getPageOutline | - | 3,000 | yes | Scoped itself to the popup; 5 unnamed dropdown buttons |
| 24 | 4 | takeScreenshot | viewport | image | yes | Needed to match labels to dropdowns |
| 25 | 5 | sendKeys | id=batchPrefix, "c" | 130 | yes | |
| 26 | 5 | getPageElements | css=.modal.show button.app-job-code-filter, ancestors, siblings, limit 1 | 2,950 | yes | DOM structure for label XPath |
| 27 | 5 | getPageElements | xpath: BATCH STATUS / JOB CODE labels | 1,000 | yes | |
| 28 | 5 | click | xpath: Batch Status dropdown | 1,100 | yes | Reported `batchNo` filled in with C100001 |
| 29 | 5 | getPageElements | css=.modal.show .dropdown-menu.show, descendants | 1,250 | yes | A, C, F, M |
| 30 | 5 | click | xpath: F - FUTURE | 1,100 | yes | Reported `status` = F |
| 31 | 5 | click | xpath: Job Code dropdown | 400 | yes | |
| 32 | 5 | getPageOutline | open menu, limit 15 | 2,350 | yes | 15 of 148 options |
| 33 | 5 | click | xpath: JOB01-SAMPLE JOB | 1,200 | yes | Reported `jobCode` = JOB01 |
| 34 | 5 | takeScreenshot | viewport | image | yes | Check before save |
| 35 | 5 | click | id=save-button | 1,050 | yes | Caught "Saved Successfully" and that it covers the close button |
| 36 | 5 | takeScreenshot | viewport | image | yes | |
| 37 | 5 | getPageElements | id=batchNo | 330 | yes | C100001, now disabled |
| 38 | 6 | click | css=.modal.show #close-button | 310 | yes | No covered-click retry reported |
| 39 | 6 | takeScreenshot | viewport | image | yes | Search labels |
| 40 | 6 | getPageElements | css=form.av-valid, ancestors | 1,550 | yes | |
| 41 | 6 | click | xpath: Batch Number dropdown | 700 | yes | |
| 42 | 6 | getPageOutline | css=#app-labor-search-card .data-block, limit 12 | 1,650 | yes | Options listed, text input not |
| 43 | 6 | getPageElements | first .data-block, depth 4 | 650 | yes | Cut off just above the input |
| 44 | 6 | getPageElements | css=#app-labor-search-card input | 2,650 | yes | Found `input#batchNumber` |
| 45 | 6 | getPageElements | xpath: option starting C100001 | 70 | partly | 0 matches: not among the first 100 options |
| 46 | 6 | sendKeys | css=input#batchNumber, C100001 | 150 | yes | No hint of the delayed request yet |
| 47 | 6 | getPageElements | open menu buttons, limit 5 | 1,350 | partly | Too early: old 100 options |
| 48 | 6 | takeScreenshot | viewport | image | yes | List unfiltered and over SEARCH |
| 49 | 6 | pressKey | ESCAPE | 290 | partly | Menu stayed open; output revealed a spinner 2.2 s after #46 |
| 50 | 6 | getPageElements | input, open menu, SEARCH | 1,050 | yes | Menu now holds only C100001 |
| 51 | 6 | click | xpath: option C100001 | 560 | yes | |
| 52 | 6 | click | css=button.app-generate-ndm-button | 300 | yes | |
| 53 | 7 | getPageElements | css=table.condensed-table tbody tr, descendants | 1,900 | yes | 1 row: C100001, F, JOB01 |
| 54 | 7 | takeScreenshot | viewport | image | yes | Visual confirmation |
| 55 | 8 | getWaitReport | - | 6,300 | yes | 15 of 20 actions need a wait |
| 56 | 8 | getWaitCodeSnippets | - | 2,900 | yes | Wrote `.selenium-mcp/Waits.java` |
| 57 | 8 | getPageElements | xpath: button containing input#batchNumber | 370 | yes | 1 match |
| 58 | 8 | getPageElements | xpath: cells 3 and 5 of the batch row | 480 | yes | F, JOB01 |
| 59 | 8 | closeBrowser | - | 170 | yes | |

## 4. Locators
`MODAL` = `//div[contains(@class,'modal') and contains(@class,'show')]`; `MENU` = `//div[contains(@class,'dropdown-menu') and contains(@class,'show')]`.

| Element | Locator used in session | Locator for the Java test | Strategy (id/css/xpath/text/role/ref) | Unique? | Stability 1-5 + why |
|---|---|---|---|---|---|
| User field | id=username | `By.id("username")` | id | yes | 5: meaningful id |
| Password field | id=password | `By.id("password")` | id | yes | 5: meaningful id |
| Login button | id=LoginSignIn | `By.id("LoginSignIn")` | id | yes | 5: meaningful id |
| Labor | text=Labor | `//a[normalize-space()='Labor']` | text, then xpath | yes | 4: depends on menu wording |
| Supervisor | `//a[normalize-space()='Supervisor']` | same | xpath | yes | 4: depends on menu wording |
| Current Batches | `//a[normalize-space()='Current Batches']` | same | xpath | Not counted; the click reached the right page | 4: depends on menu wording |
| Plus icon | id=addNew-button | `By.id("addNew-button")` | id | yes | 5: meaningful id |
| Batch prefix | id=batchPrefix | `By.id("batchPrefix")` | id | yes | 5: meaningful id |
| Batch number in popup | id=batchNo | `By.id("batchNo")` | id | yes | 5: meaningful id |
| Batch Status dropdown | `MODAL//p[normalize-space()='BATCH STATUS']/parent::div/following-sibling::div[1]//button[contains(@class,'app-job-code-filter')]` | same | xpath by label | Built to be; not counted | 3: depends on label and grid layout; better than index 0 of 5 |
| F option | `MENU//button[normalize-space()='F - FUTURE']` | same | xpath | yes, one in the open menu | 4: limited to the open menu |
| Status value | reported by tool | `By.id("status")` | id | Suggested by tool; not counted | 4: id |
| Job Code dropdown | same as status with 'JOB CODE' | same | xpath by label | Built to be; not counted | 3: as status |
| Job code option | `MENU//button[normalize-space()='JOB01-SAMPLE JOB']` | same | xpath | yes in the options seen | 3: depends on test data |
| Job code value | reported by tool | `.modal.show input#jobCode` | css | Suggested by tool; not counted | 4: search card has the same id, so it needs the popup scope |
| Save icon | id=save-button | `By.id("save-button")` | id | yes | 5: meaningful id |
| Saved message | reported by tool | `By.cssSelector("[role='alert']")` | css (role) | Suggested by tool; not checked | 3: transient |
| Close icon | `.modal.show #close-button` | same | css | yes | 4: id is repeated, so the popup scope matters |
| Batch Number dropdown | xpath by label in `#app-labor-search-card` | `//div[@id='app-labor-search-card']//button[.//input[@id='batchNumber']]` | xpath | yes (#57) | 4: anchored on two ids; the button's own id repeats 9 times |
| Batch Number input | `input#batchNumber` | same | css | yes | 4: options reuse the id, so keep the `input` tag |
| Batch option | `//div[@id='app-labor-search-card']` + `MENU//button[normalize-space()='C100001']` | same, with the number as a parameter | xpath | yes | 4: exact text |
| SEARCH | `button.app-generate-ndm-button` | same | css | yes | 3: class name is about something else |
| Grid rows | `table.condensed-table tbody tr` | same | css | 1 row after search | 3: depends on classes |
| Batch row | cells checked in #58 | `//table[contains(@class,'condensed-table')]/tbody/tr[td[2]//button[normalize-space()='<batch>']]` | xpath | yes (#58) | 4: exact batch number, but fixed column positions |

The MCP's locators were directly usable in Selenium: outlines and element dumps give `By...` expressions, and each action echoes its Java line. No translation from refs or roles was needed. My own effort went into the three unnamed dropdowns (#26, #27, #40, #43, #44, #57). There the suggested locators were index-based or matched several elements.

## 5. Synchronization / waits
The MCP waited on its own after each action, as configured in `openBrowser` (network idle 500 ms, animation idle 300 ms). It reported this whenever an action set something off.

| Step | Wait needed? | How I found out | Wait in the Java test |
|---|---|---|---|
| 1 Open | Animation | Tool | `Waits.animationsIdle` |
| 2 Login | Yes: request over 10 s, then URL change, "Loading..." spinner and temporary modal | Tool (#7, #10, #16) | URL contains `#/app/appinfo` (60 s), spinner invisible, `Waits.networkIdle`, `Waits.clickable(Labor, 60 s)` |
| 3 Menu | Submenu animations; 11 requests on page open | Tool (#16, #19, #20) | `Waits.clickable` + `animationsIdle` per menu level; URL + `afterAction` for the page |
| 4 Popup open | 3 requests, 4 animations | Tool (#22) | `afterAction`, then visibility of `batchPrefix` |
| 5 Prefix | Batch number is generated once focus leaves the prefix field | Tool (#28) | `batchNo` value not empty |
| 5 Status, job code | Requests after each choice | Tool (#30, #33) | `afterAction`, then value equals F / the job code |
| 5 Save | 3 requests, message | Tool (#35) | Message text, then `batchNo` disabled |
| 6 Close popup | Message covers the close button; grid reloads | Tool (#35, #38) | `Waits.clickable(close, 20 s)`, popup invisible, `afterAction` |
| 6 Type batch number | Delayed filter request, about 1.2 s after typing; spinner at 2.2 s | Premature read (#47), then tool (#49, #55) | `Waits.clickable` on the exact option |
| 6 Search | 1 request, grid refresh | Tool (#52) | Exactly 1 grid row, and it is the batch's row |

## 6. Hard spots
- **State after login (#7-#14, 8 calls).** The 10 s wait expired, then a loading modal covered the page, then the outline showed 2 logos on a page with a full side menu. A screenshot settled it.
- **Menu navigation (#15-#20, 6 calls).** The outline never listed the menu links, even after Labor was expanded. `getPageElements` on the menu container listed all 17. The clicks worked first time.
- **Status and job code dropdowns (#26-#33, 8 calls).** Custom button menus with five identical, unnamed buttons. The outline gave only index-based locators, so I built label-based XPath from the DOM structure. All selections worked first time.
- **Batch Number search (#40-#51, 12 calls).** The field is a text input inside a button. The outline listed the button only, so I found the input by querying the card. The default list has 100 options, without the new batch. Typing filters it after a delay, which `sendKeys` did not mention, so I read the list too early and pressed ESCAPE, which did nothing useful.
- **Plus icon (1 call), popup (1 outline).** No trouble. The outline limited itself to the popup.
- **Message over the close button.** Reported by the tool. It did not interfere in the session, because other calls came between save and close, but a fast test could hit it.
- No iframes or stale elements were met.

## 7. Feedback quality
- Page understanding: **3/5**. One outline each covered the login page and the 48-control popup, but outlines missed the side menu and the text inputs inside dropdowns. I took 7 screenshots.
- Error messages: **4/5**. No call errored, so only warnings can be judged. The login timeout message (#7) named the request and said which waits to avoid.
- Output size / noise: **3/5**. Outlines are compact. The wait report (about 6,300 chars) and ancestor dumps (about 2,950 for one button) are heavy, and wait lines repeat boilerplate.
- Translatability to Selenium Java: **5/5**. Real `By` locators, a Java line per action, and specific waits, including the generated batch number and the covering message.
- Confidence the generated test passes first time without edits: **3/5**. Every locator but the message's was used, checked or reported in the session. But the code was not compiled or run, I did not read `Waits.java`, and login time varies.

## 8. Generated Selenium Java test
Uses `getWaitReport` for where to wait and the `Waits` helper from `getWaitCodeSnippets`. Copy `.selenium-mcp/Waits.java` into the same package. JUnit 5, Java 11+.

`LoginPage.java`
```java
package com.example.app;

import java.time.Duration;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

public class LoginPage {

    private static final Duration LOGIN_TIMEOUT = Duration.ofSeconds(60);
    private static final By USERNAME = By.id("username");
    private static final By PASSWORD = By.id("password");
    private static final By LOGIN = By.id("LoginSignIn");
    private static final By SPINNER = By.cssSelector(".spinner-border");

    private final WebDriver driver;

    public LoginPage(WebDriver driver) {
        this.driver = driver;
    }

    public LoginPage open(String url) {
        driver.get(url);
        Waits.animationsIdle(driver);
        Waits.clickable(driver, USERNAME);
        return this;
    }

    public SideMenu loginAs(String user, String password) {
        driver.findElement(USERNAME).sendKeys(user);
        driver.findElement(PASSWORD).sendKeys(password);
        Waits.clickable(driver, LOGIN);
        driver.findElement(LOGIN).click();

        // The login request took more than 10 s, so wait for its outcome, not for network idle.
        WebDriverWait wait = new WebDriverWait(driver, LOGIN_TIMEOUT);
        wait.until(ExpectedConditions.urlContains("#/app/appinfo"));
        wait.until(ExpectedConditions.invisibilityOfElementLocated(SPINNER));
        Waits.networkIdle(driver);
        return new SideMenu(driver);
    }
}
```

`SideMenu.java`
```java
package com.example.app;

import java.time.Duration;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

public class SideMenu {

    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    private final WebDriver driver;

    public SideMenu(WebDriver driver) {
        this.driver = driver;
    }

    public CurrentBatchesPage openCurrentBatches() {
        expand("Labor");
        expand("Supervisor");
        clickLink("Current Batches");
        new WebDriverWait(driver, TIMEOUT).until(
                ExpectedConditions.urlContains("#/app/labor/supervisor/currentbatches"));
        Waits.afterAction(driver);
        return new CurrentBatchesPage(driver);
    }

    private void expand(String text) {
        clickLink(text);
        Waits.animationsIdle(driver);
    }

    private void clickLink(String text) {
        By link = By.xpath("//a[normalize-space()='" + text + "']");
        Waits.clickable(driver, link, TIMEOUT);
        driver.findElement(link).click();
    }
}
```

`CurrentBatchesPage.java`
```java
package com.example.app;

import java.time.Duration;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

public class CurrentBatchesPage {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final By ADD = By.id("addNew-button");
    private static final By BATCH_NUMBER_DROPDOWN = By.xpath(
            "//div[@id='app-labor-search-card']//button[.//input[@id='batchNumber']]");
    private static final By BATCH_NUMBER_INPUT = By.cssSelector("input#batchNumber");
    private static final By SEARCH = By.cssSelector("button.app-generate-ndm-button");
    private static final By ROWS = By.cssSelector("table.condensed-table tbody tr");

    private final WebDriver driver;
    private final WebDriverWait wait;

    public CurrentBatchesPage(WebDriver driver) {
        this.driver = driver;
        this.wait = new WebDriverWait(driver, TIMEOUT);
    }

    public BatchDialog openNewBatch() {
        Waits.clickable(driver, ADD, TIMEOUT);
        driver.findElement(ADD).click();
        Waits.afterAction(driver);
        return new BatchDialog(driver);
    }

    public CurrentBatchesPage searchByBatchNumber(String batchNumber) {
        Waits.clickable(driver, BATCH_NUMBER_DROPDOWN, TIMEOUT);
        driver.findElement(BATCH_NUMBER_DROPDOWN).click();
        Waits.animationsIdle(driver);
        driver.findElement(BATCH_NUMBER_INPUT).sendKeys(batchNumber);

        // The list is filtered by a delayed request, so wait for the option itself.
        By option = By.xpath("//div[@id='app-labor-search-card']"
                + "//div[contains(@class,'dropdown-menu') and contains(@class,'show')]"
                + "//button[normalize-space()='" + batchNumber + "']");
        Waits.clickable(driver, option, TIMEOUT);
        driver.findElement(option).click();
        Waits.networkIdle(driver);

        Waits.clickable(driver, SEARCH, TIMEOUT);
        driver.findElement(SEARCH).click();
        Waits.afterAction(driver);
        return this;
    }

    /** Waits until the grid holds only the given batch, and returns its row. */
    public WebElement waitForOnlyRow(String batchNumber) {
        wait.until(ExpectedConditions.numberOfElementsToBe(ROWS, 1));
        return wait.until(ExpectedConditions.visibilityOfElementLocated(By.xpath(
                "//table[contains(@class,'condensed-table')]/tbody"
                        + "/tr[td[2]//button[normalize-space()='" + batchNumber + "']]")));
    }

    public static String statusOf(WebElement row) {
        return row.findElement(By.xpath("./td[3]")).getText().trim();
    }

    public static String jobCodeOf(WebElement row) {
        return row.findElement(By.xpath("./td[5]")).getText().trim();
    }
}
```

`BatchDialog.java`
```java
package com.example.app;

import java.time.Duration;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

public class BatchDialog {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String MODAL =
            "//div[contains(@class,'modal') and contains(@class,'show')]";
    private static final By OPEN_MODAL = By.cssSelector(".modal.show");
    private static final By PREFIX = By.id("batchPrefix");
    private static final By BATCH_NO = By.id("batchNo");
    private static final By STATUS_VALUE = By.id("status");
    private static final By JOB_CODE_VALUE = By.cssSelector(".modal.show input#jobCode");
    private static final By SAVE = By.id("save-button");
    private static final By CLOSE = By.cssSelector(".modal.show #close-button");
    private static final By MESSAGE = By.cssSelector("[role='alert']");

    private final WebDriver driver;
    private final WebDriverWait wait;

    public BatchDialog(WebDriver driver) {
        this.driver = driver;
        this.wait = new WebDriverWait(driver, TIMEOUT);
        wait.until(ExpectedConditions.visibilityOfElementLocated(PREFIX));
    }

    public BatchDialog enterPrefix(String prefix) {
        driver.findElement(PREFIX).sendKeys(prefix);
        return this;
    }

    public BatchDialog selectStatus(String option, String expectedValue) {
        openDropdown("BATCH STATUS");
        // Leaving the prefix field makes the app generate the batch number.
        wait.until(d -> !valueOf(BATCH_NO).isEmpty());
        Waits.networkIdle(driver);
        chooseOption(option);
        wait.until(d -> expectedValue.equals(valueOf(STATUS_VALUE)));
        return this;
    }

    public BatchDialog selectJobCode(String option, String expectedValue) {
        openDropdown("JOB CODE");
        chooseOption(option);
        wait.until(d -> expectedValue.equals(valueOf(JOB_CODE_VALUE)));
        return this;
    }

    /** Saves the batch and returns its generated number. */
    public String save() {
        Waits.clickable(driver, SAVE, TIMEOUT);
        driver.findElement(SAVE).click();
        wait.until(ExpectedConditions.textToBePresentInElementLocated(
                MESSAGE, "Saved Successfully"));
        // Lasting result: the batch number is editable before the save and locked after it.
        wait.until(d -> !d.findElement(BATCH_NO).isEnabled());
        Waits.afterAction(driver);
        return valueOf(BATCH_NO);
    }

    public CurrentBatchesPage close() {
        // The saved message lies on top of the close icon for a few seconds.
        Waits.clickable(driver, CLOSE, TIMEOUT);
        driver.findElement(CLOSE).click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(OPEN_MODAL));
        Waits.afterAction(driver);
        return new CurrentBatchesPage(driver);
    }

    private void openDropdown(String label) {
        By dropdown = By.xpath(MODAL + "//p[normalize-space()='" + label + "']"
                + "/parent::div/following-sibling::div[1]"
                + "//button[contains(@class,'app-job-code-filter')]");
        Waits.clickable(driver, dropdown, TIMEOUT);
        driver.findElement(dropdown).click();
    }

    private void chooseOption(String text) {
        By option = By.xpath("//div[contains(@class,'dropdown-menu') and contains(@class,'show')]"
                + "//button[normalize-space()='" + text + "']");
        Waits.clickable(driver, option, TIMEOUT);
        driver.findElement(option).click();
        Waits.afterAction(driver);
    }

    private String valueOf(By locator) {
        String value = driver.findElement(locator).getDomProperty("value");
        return value == null ? "" : value.trim();
    }
}
```

`CreateBatchTest.java`
```java
package com.example.app;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;

class CreateBatchTest {

    private static final String URL =
            "https://app.example.com/#/";

    private WebDriver driver;

    @BeforeEach
    void setUp() {
        ChromeOptions options = new ChromeOptions();
        options.addArguments("--window-size=1920,1080");
        driver = new ChromeDriver(options);
        Waits.install(driver);
    }

    @AfterEach
    void tearDown() {
        if (driver != null) {
            driver.quit();
        }
    }

    @Test
    void createdBatchIsFoundBySearch() {
        CurrentBatchesPage batches = new LoginPage(driver)
                .open(URL)
                .loginAs(requiredEnv("APP_USER"), requiredEnv("APP_PASSWORD"))
                .openCurrentBatches();

        BatchDialog dialog = batches.openNewBatch()
                .enterPrefix("c")
                .selectStatus("F - FUTURE", "F")
                .selectJobCode("JOB01-SAMPLE JOB", "JOB01");
        String batchNumber = dialog.save();
        assertTrue(batchNumber.startsWith("C"), "Unexpected batch number: " + batchNumber);

        WebElement row = dialog.close()
                .searchByBatchNumber(batchNumber)
                .waitForOnlyRow(batchNumber);

        assertAll(
                () -> assertEquals("F", CurrentBatchesPage.statusOf(row)),
                () -> assertEquals("JOB01", CurrentBatchesPage.jobCodeOf(row)));
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isEmpty()) {
            throw new IllegalStateException("Set the environment variable " + name);
        }
        return value;
    }
}
```

Assumptions and guesses:
1. Not compiled or run. The `Waits` calls follow the signatures shown in tool output; I did not open `Waits.java`. It may need a `package` line.
2. JUnit 5, the package name and the environment variables `APP_USER` / `APP_PASSWORD` are my choices. The flow's credentials are `<test-user>` / `******`.
3. `[role='alert']` for the saved message comes from the tool's suggestion. I did not check it separately.
4. The 60 s and 20 s timeouts are judgement calls. Login took between 10 s and about 25 s here.
5. `Waits.networkIdle` after login assumes the page's requests settle within the helper's 10 s. The Datadog monitoring requests seen in the wait report could upset that; `setAutoWait` with `ignoreUrls` would exclude them, but I did not use it.
6. Job code JOB01 must exist in the environment, and labels must stay in English and upper case.
7. The test finds the new batch through the filter list. One run showed it appearing there right after saving.
8. There is no clean-up, so each run leaves one batch. The row menu has a Delete item (`<batch>Delete`), which I did not try.

## 9. Wishlist
1. **`getPageOutline` should list the side-menu links.** It returned 2 logos while 17 visible, clickable `<a class="nav-link">` elements were on the page. Log #12, #14, #17; cost about 4 extra calls and a screenshot.
2. **`getPageOutline` should list text inputs nested in a button,** or show them on the button's line, such as `button (contains input By.cssSelector("input#batchNumber"))`. That would also replace "9 matches, index=3" with a usable locator. Log #21, #42; found only in #44.
3. **`getPageOutline` should show the nearby label for unnamed controls** (for example "BATCH STATUS") and suggest a label-based locator. Log #23; cost #24, #26 and #27.
4. **`sendKeys` should watch briefly for a delayed request, or warn that one may follow,** when typing into a field with an open menu. The typeahead request started 1.2 s after it returned and was only reported on a later action. Log #46, #47, #49.
5. **`getWaitReport` should be shorter.** Print each host once, leave out monitoring traffic such as Datadog, and name steps briefly instead of repeating full XPaths. Log #55, about 6,300 characters.
