package com.voltajeba.selenium.mcp.tools;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import com.voltajeba.selenium.mcp.webdriver.LocatorSuggester.Suggestion;
import com.voltajeba.selenium.mcp.webdriver.MatchInspector.Match;
import com.voltajeba.selenium.mcp.webdriver.MatchInspector.Matches;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchNotesTest {

    private static final Match HIDDEN = new Match(false, true, false, null, false, null);
    private static final Match CLICKABLE = new Match(true, true, true, null, false, null);
    private static final Match BEHIND_COVERED = new Match(true, true, false, "div#batch.modal.fade.show", false, "behind");
    private static final Match IN_MODAL = new Match(true, true, true, null, false, "in");

    private static final Suggestion IN_DIALOG =
            new Suggestion("By.cssSelector(\"#batch #jobCode\")", "css", "#batch #jobCode", 1, 0);

    /** Run 2's S#30: By.id("jobCode") hits the search field behind the popup. */
    private static final Matches JOB_CODE = new Matches(By.id("jobCode"), null, false, 2, 0,
            "div#batch.modal.fade.show",
                List.of(BEHIND_COVERED, IN_MODAL), IN_DIALOG);

    @Test
    void aFailureListsEveryMatchAndHowToReachTheOneInTheDialog() {
        String note = MatchNotes.failureNote(JOB_CODE, "id", "jobCode");

        assertEquals("\n[matches] id=jobCode matches 2 elements (an id should be unique); this step used #0. "
                + "#0: covered by div#batch.modal.fade.show, behind the open dialog div#batch.modal.fade.show; "
                + "#1: clickable, inside the open dialog. "
                + "In the test, By.id: jobCode finds #0. To reach #1, use "
                + "By.cssSelector(\"#batch #jobCode\"), which matches only it; in this session, pass index=1.", note);
    }

    @Test
    void theFirstVisibleTargetCanAlsoBeReachedWithVisibleOnly() {
        Matches closeButtons = new Matches(By.id("close-button"), null, false, 2, 0, null,
                List.of(HIDDEN, CLICKABLE), null);

        String note = MatchNotes.failureNote(closeButtons, "id", "close-button");

        assertTrue(note.contains("#0: hidden; #1: clickable."), note);
        assertTrue(note.endsWith("To reach #1, use a locator that matches only it; in this session, pass index=1 "
                + "or visibleOnly=true."), note);
    }

    @Test
    void aDuplicateIdIsNotedOnSuccessEvenWhenTheRightOneWasUsed() {
        Matches fine = new Matches(By.id("save"), null, false, 2, 0, null, List.of(CLICKABLE, HIDDEN), null);

        String note = MatchNotes.successNote(fine, "id", "save");

        assertTrue(note.startsWith("\n[matches] id=save matches 2 elements (an id should be unique)"), note);
        assertTrue(note.endsWith("In the test, By.id: save finds #0, the one this step used, but a locator that "
                + "matches only it is safer."), note);
    }

    @Test
    void aUniqueLocatorForTheMatchUsedIsNamed() {
        Matches fine = new Matches(By.id("save"), null, false, 2, 0, null, List.of(CLICKABLE, HIDDEN),
                new Suggestion("By.cssSelector(\"button#save\")", "css", "button#save", 1, 0));

        String note = MatchNotes.successNote(fine, "id", "save");

        assertTrue(note.endsWith("the one this step used, but By.cssSelector(\"button#save\"), which matches only it, "
                + "is safer."), note);
    }

    @Test
    void otherLocatorsAreNotedOnSuccessOnlyWhenTheMatchUsedWasHiddenOrCovered() {
        Matches rows = new Matches(By.cssSelector("tr"), null, false, 3, 0, null,
                List.of(CLICKABLE, CLICKABLE, CLICKABLE), null);
        assertEquals("", MatchNotes.successNote(rows, "css", "tr"));

        Matches hiddenFirst = new Matches(By.cssSelector(".close"), null, false, 2, 0, null,
                List.of(HIDDEN, CLICKABLE), null);
        assertTrue(MatchNotes.successNote(hiddenFirst, "css", ".close").contains("#0: hidden"));

        Matches coveredFirst = new Matches(By.name("jobCode"), null, false, 2, 0, "div#batch.modal.fade.show",
                List.of(BEHIND_COVERED, IN_MODAL), IN_DIALOG);
        assertTrue(MatchNotes.successNote(coveredFirst, "name", "jobCode")
                .contains("use By.cssSelector(\"#batch #jobCode\"), which matches only it"));
    }

    @Test
    void anExplicitIndexChoseItsMatchSoSuccessAddsNothing() {
        Matches chosen = new Matches(By.id("jobCode"), 1, false, 2, 1, "div#batch.modal.fade.show",
                List.of(BEHIND_COVERED, IN_MODAL), IN_DIALOG);
        assertEquals("", MatchNotes.successNote(chosen, "id", "jobCode"));
    }

    @Test
    void visibleOnlyAloneIsStillNotedForAnIdSinceTheTestNeedsAUniqueLocator() {
        Matches viaVisible = new Matches(By.id("close-button"), null, true, 2, 1, null, List.of(HIDDEN, CLICKABLE), null);

        String note = MatchNotes.successNote(viaVisible, "id", "close-button");

        assertTrue(note.contains("this step used #1"), note);
        assertTrue(note.endsWith("To reach #1 as this step did, the test needs to use a locator that matches only it."),
                note);
    }

    @Test
    void aSingleMatchAddsNothing() {
        Matches one = new Matches(By.id("save"), null, false, 1, 0, null, List.of(), null);
        assertEquals("", MatchNotes.successNote(one, "id", "save"));
        assertEquals("", MatchNotes.failureNote(one, "id", "save"));
    }

    @Test
    void anIndexPastTheMatchesSaysNoneWasUsed() {
        Matches outOfRange = new Matches(By.id("jobCode"), 4, false, 2, -1, null, List.of(HIDDEN, CLICKABLE), null);

        assertTrue(MatchNotes.failureNote(outOfRange, "id", "jobCode")
                .contains("matches 2 elements (an id should be unique); there is no match at index=4."));
    }

    @Test
    void longListsAreCutWithACountOfWhatIsLeft() {
        Matches many = new Matches(By.cssSelector("li"), null, false, 8, 0, null,
                Collections.nCopies(8, HIDDEN).stream().toList(), null);
        List<Match> mixed = new java.util.ArrayList<>(many.matches());
        mixed.set(6, CLICKABLE);
        Matches cut = new Matches(many.locator(), null, false, 8, 0, null, mixed, null);

        String note = MatchNotes.failureNote(cut, "css", "li");

        assertTrue(note.contains("#4: hidden; and 3 more (1 clickable)."), note);
        assertFalse(note.contains("#5:"), note);
        assertTrue(note.contains("To reach #6"), note);
    }

    @Test
    void theTargetPrefersTheDialogThenClickableThenVisible() {
        assertEquals(1, JOB_CODE.likelyTarget());
        Match covered = new Match(true, true, false, "div.toast", false, null);
        assertEquals(1, new Matches(By.id("x"), null, false, 2, 0, null,
                List.of(HIDDEN, covered), null).likelyTarget());
        assertEquals(-1, new Matches(By.id("x"), null, false, 2, 0, null,
                List.of(HIDDEN, HIDDEN), null).likelyTarget());
    }
}
