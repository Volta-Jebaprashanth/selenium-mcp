package com.voltajeba.selenium.mcp.tools;

import com.voltajeba.selenium.mcp.webdriver.AutoWaiter;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver.Message;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver.StepFeedback;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeedbackNotesTest {

    private static final AutoWaiter.Step SAVE = new AutoWaiter.Step(4, "click By.id: save", 1000);

    private static Message toast(long afterMillis, long shownMillis) {
        return new Message("div.Toastify__toast", ".Toastify__toast", "Saved Successfully", "Saved Successfully",
                afterMillis, shownMillis);
    }

    @Test
    void nothingShownSaysNothing() {
        assertEquals("", FeedbackNotes.of(new StepFeedback(5, SAVE, List.of(), List.of(), 0, true)));
    }

    @Test
    void aMessageDuringTheStepGetsItsWaitAndTheLastingResultAdvice() {
        String note = FeedbackNotes.of(new StepFeedback(5, SAVE, List.of(), List.of(toast(420, 300)), 0, true));

        assertTrue(note.startsWith("\n[feedback] During this step the page showed div.Toastify__toast "
                + "\"Saved Successfully\" (420ms in, gone after 300ms)."), note);
        assertTrue(note.contains("new WebDriverWait(driver, Duration.ofSeconds(5)).until(ExpectedConditions"
                + ".textToBePresentInElementLocated(By.cssSelector(\".Toastify__toast\"), \"Saved Successfully\"));"), note);
        assertTrue(note.contains("It is transient (shown only 300ms), so make a lasting result"), note);
        assertFalse(note.contains("not this one's"), note);
    }

    @Test
    void aMessageAfterThePreviousStepIsAttributedToIt() {
        String note = FeedbackNotes.of(new StepFeedback(5, SAVE, List.of(toast(380, -1)), List.of(), 0, true));

        assertTrue(note.contains("After step 4 (click By.id: save) returned, the page showed div.Toastify__toast "
                + "\"Saved Successfully\" (380ms after, still shown) - that step's feedback, not this one's."), note);
        assertTrue(note.contains("It is transient, so"), note);
    }

    @Test
    void beforeAnyStepThereIsNoPreviousStepToBlame() {
        String note = FeedbackNotes.of(new StepFeedback(1, AutoWaiter.Step.NONE, List.of(toast(0, -1)), List.of(), 0, true));

        assertTrue(note.contains("Before this step, the page showed"), note);
        assertFalse(note.contains("not this one's"), note);
    }

    @Test
    void longListsAreCutShort() {
        List<Message> many = List.of(toast(1, -1), toast(2, -1), toast(3, -1), toast(4, -1), toast(5, -1));

        String note = FeedbackNotes.of(new StepFeedback(5, SAVE, List.of(), many, 2, true));

        assertTrue(note.contains("; and 2 more."), note);
        assertTrue(note.contains("2 more message(s) not listed."), note);
    }

    @Test
    void aMessageWithoutTextIsWaitedForByVisibilityAndQuotesAreEscaped() {
        Message quoted = new Message("div", "[role='alert']", "", "", 100, -1);
        assertTrue(FeedbackNotes.advice(quoted).contains(
                "ExpectedConditions.visibilityOfElementLocated(By.cssSelector(\"[role='alert']\"))"));

        Message withQuotes = new Message("div", ".toast", "Batch \"c42\" saved", "Batch \"c42\" saved", 100, -1);
        assertTrue(FeedbackNotes.advice(withQuotes).contains("\"Batch \\\"c42\\\" saved\""));
    }

    @Test
    void theTimeoutIsTwiceTheTimeToAppearAndAtLeastFiveSeconds() {
        assertEquals(5, FeedbackNotes.timeoutSeconds(toast(400, -1)));
        assertEquals(8, FeedbackNotes.timeoutSeconds(toast(3700, -1)));
    }
}
