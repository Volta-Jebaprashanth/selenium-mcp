package com.voltajeba.selenium.mcp.tools;

import com.voltajeba.selenium.mcp.webdriver.AutoWaiter.UrlChange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UrlNotesTest {

    @Test
    void aHashRouteIsWaitedForByItsFragment() {
        String note = UrlNotes.of(change("https://swms.test/index.html#/login",
                "https://swms.test/index.html#/swms/appinfo"));

        assertEquals("\n[url] URL changed to https://swms.test/index.html#/swms/appinfo. To wait for it, or check it, "
                + "in the test: new WebDriverWait(driver, Duration.ofSeconds(10))"
                + ".until(ExpectedConditions.urlContains(\"#/swms/appinfo\"));", note);
    }

    @Test
    void aPathRouteIsWaitedForByItsPath() {
        String note = UrlNotes.of(change("https://app.test/login", "https://app.test/dashboard"));

        assertTrue(note.contains("ExpectedConditions.urlContains(\"/dashboard\")"), note);
    }

    @Test
    void anotherOriginIncludesItsHostButNeverCredentials() {
        String note = UrlNotes.of(change("https://app.test/", "https://user:secret@sso.test:8443/login"));

        assertTrue(note.contains("URL changed to https://sso.test:8443/login."), note);
        assertTrue(note.contains("urlContains(\"sso.test:8443/login\")"), note);
        assertFalse(note.contains("secret"), note);
    }

    @Test
    void theQueryStringIsNeverShown() {
        String note = UrlNotes.of(change("https://app.test/search", "https://app.test/results?q=batch&token=abc#top?x=1"));

        assertTrue(note.contains("URL changed to https://app.test/results#top (query string not shown)."), note);
        assertFalse(note.contains("token"), note);
        assertFalse(note.contains("batch"), note);

        String onlyQuery = UrlNotes.of(change("https://app.test/search?q=a", "https://app.test/search?q=b"));
        assertTrue(onlyQuery.startsWith("\n[url] Only the query string changed"), onlyQuery);
        assertFalse(onlyQuery.contains("q=b"), onlyQuery);
    }

    @Test
    void aRouteTheOldUrlAlreadyContainedIsWaitedForExactly() {
        String note = UrlNotes.of(change("https://app.test/#/batch/edit", "https://app.test/#/batch"));

        assertTrue(note.contains("ExpectedConditions.urlToBe(\"https://app.test/#/batch\")"), note);
    }

    @Test
    void aRouteTheOldUrlAlreadyContainedGetsNoWaitWhenItHasAQuery() {
        String note = UrlNotes.of(change("https://app.test/a/b", "https://app.test/a?x=1"));

        assertTrue(note.startsWith("\n[url] URL changed to https://app.test/a (query string not shown)."), note);
        assertFalse(note.contains("ExpectedConditions"), note);
    }

    @Test
    void aMoveToTheRootIsWaitedForExactly() {
        String note = UrlNotes.of(change("https://app.test/login", "https://app.test/"));

        assertTrue(note.contains("urlToBe(\"https://app.test/\")"), note);
    }

    @Test
    void aUrlWithNoHostGetsNoWait() {
        String note = UrlNotes.of(change("https://app.test/", "about:blank"));

        assertEquals("\n[url] URL changed to about:blank.", note);
    }

    @Test
    void aNavigateThatLandsWhereItWasSentSaysNothing() {
        assertEquals("", UrlNotes.of(new UrlChange(1, "navigate https://app.test", "about:blank", "https://app.test/")));
        assertEquals("", UrlNotes.of(new UrlChange(1, "navigate https://app.test/x?a=1", "about:blank",
                "https://app.test/x?a=1")));
    }

    @Test
    void aNavigateThatIsRedirectedSaysWhere() {
        String note = UrlNotes.of(new UrlChange(1, "navigate https://app.test/admin", "about:blank",
                "https://app.test/login?next=%2Fadmin"));

        assertTrue(note.startsWith("\n[url] The page ended up on https://app.test/login (query string not shown), "
                + "not the URL navigated to (a redirect)."), note);
        assertTrue(note.contains("urlContains(\"/login\")"), note);
    }

    @Test
    void urlsAreSplitWithoutUri() {
        UrlNotes.Url url = UrlNotes.Url.parse("http://localhost:4200/app|x?y#/r?z");

        assertEquals("http://localhost:4200", url.origin());
        assertEquals("/app|x", url.path());
        assertEquals("#/r", url.fragment());
        assertTrue(url.hadQuery());
        assertEquals("localhost:4200", url.host());
        assertNull(UrlNotes.Url.parse("data:text/html,<p>hi</p>").origin());
    }

    private static UrlChange change(String from, String to) {
        return new UrlChange(3, "click By.id: go", from, to);
    }
}
