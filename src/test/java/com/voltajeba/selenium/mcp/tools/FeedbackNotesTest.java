package com.voltajeba.selenium.mcp.tools;

import com.voltajeba.selenium.mcp.webdriver.AutoWaiter;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver.Kind;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver.Message;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver.StepFeedback;
import com.voltajeba.selenium.mcp.webdriver.Tools;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FeedbackNotesTest {

    private static final AutoWaiter.Step SAVE = new AutoWaiter.Step(4, "click By.id: save", 1000);

    private static Message toast(long afterMillis, long shownMillis) {
        return new Message(Kind.MESSAGE, "div.Toastify__toast", ".Toastify__toast", "Saved Successfully", "Saved Successfully",
                afterMillis, shownMillis);
    }

    private static Message spinner(long afterMillis, long shownMillis) {
        return new Message(Kind.LOADING, "div.spinner-border", ".spinner-border", "Loading...", "Loading...",
                afterMillis, shownMillis);
    }

    @Test
    void nothingShownSaysNothing() {
        assertEquals("", FeedbackNotes.of(new StepFeedback(5, SAVE, List.of(), List.of(), 0, true), false));
    }

    @Test
    void aMessageDuringTheStepGetsItsWaitAndTheLastingResultAdvice() {
        String note = FeedbackNotes.of(new StepFeedback(5, SAVE, List.of(), List.of(toast(420, 300)), 0, true), false);

        assertTrue(note.startsWith("\n[feedback] During this step the page showed div.Toastify__toast "
                + "\"Saved Successfully\" (420ms in, gone after 300ms)."), note);
        assertTrue(note.contains("new WebDriverWait(driver, Duration.ofSeconds(5)).until(ExpectedConditions"
                + ".textToBePresentInElementLocated(By.cssSelector(\".Toastify__toast\"), \"Saved Successfully\"));"), note);
        assertTrue(note.contains("It is transient (shown only 300ms), so make a lasting result"), note);
        assertFalse(note.contains("not this one's"), note);
    }

    @Test
    void aMessageAfterThePreviousStepIsAttributedToIt() {
        String note = FeedbackNotes.of(new StepFeedback(5, SAVE, List.of(toast(380, -1)), List.of(), 0, true), false);

        assertTrue(note.contains("After step 4 (click By.id: save) returned, the page showed div.Toastify__toast "
                + "\"Saved Successfully\" (380ms after, still shown) - that step's feedback, not this one's."), note);
        assertTrue(note.contains("It is transient, so"), note);
    }

    @Test
    void beforeAnyStepThereIsNoPreviousStepToBlame() {
        String note = FeedbackNotes.of(new StepFeedback(1, AutoWaiter.Step.NONE, List.of(toast(0, -1)), List.of(), 0, true), false);

        assertTrue(note.contains("Before this step, the page showed"), note);
        assertFalse(note.contains("not this one's"), note);
    }

    @Test
    void aMessageOnTopOfAControlSaysWhichAndHowToClickIt() {
        String note = FeedbackNotes.of(new StepFeedback(5, SAVE, List.of(), List.of(covering(0, "By.id(\"close\")")),
                0, true), false);

        assertTrue(note.contains("div.Toastify__toast covers By.id(\"close\"). "), note);
        assertTrue(note.contains("before clicking it: Waits.clickable(driver, By.id(\"close\"));"), note);
        assertTrue(note.contains("textToBePresentInElementLocated"), "it is still worth checking: " + note);
    }

    @Test
    void severalCoveredControlsOrOneWithoutALocatorLeaveTheLocatorOpen() {
        Message several = covering(2, "By.id(\"close\")", "By.id(\"next\")");
        assertEquals("By.id(\"close\"), By.id(\"next\") and 2 more control(s)", FeedbackNotes.coveredControls(several));
        assertTrue(FeedbackNotes.coverAdvice(several).endsWith(
                "before clicking one of them: Waits.clickable(driver, <locator>);"));

        assertEquals("Waits.clickable(driver, <locator>)", FeedbackNotes.clickableWait(covering(0, "div.icon")));
    }

    private static Message covering(int more, String... controls) {
        return new Message(Kind.MESSAGE, "div.Toastify__toast", ".Toastify__toast", "Saved Successfully",
                "Saved Successfully", 420, -1, List.of(controls), more);
    }

    @Test
    void longListsAreCutShort() {
        List<Message> many = List.of(toast(1, -1), toast(2, -1), toast(3, -1), toast(4, -1), toast(5, -1));

        String note = FeedbackNotes.of(new StepFeedback(5, SAVE, List.of(), many, 2, true), false);

        assertTrue(note.contains("; and 2 more."), note);
        assertTrue(note.contains("2 more message(s) not listed."), note);
    }

    @Test
    void aMessageWithoutTextIsWaitedForByVisibilityAndQuotesAreEscaped() {
        Message quoted = new Message(Kind.MESSAGE, "div", "[role='alert']", "", "", 100, -1);
        assertTrue(FeedbackNotes.advice(quoted).contains(
                "ExpectedConditions.visibilityOfElementLocated(By.cssSelector(\"[role='alert']\"))"));

        Message withQuotes = new Message(Kind.MESSAGE, "div", ".toast", "Batch \"c42\" saved", "Batch \"c42\" saved", 100, -1);
        assertTrue(FeedbackNotes.advice(withQuotes).contains("\"Batch \\\"c42\\\" saved\""));
    }

    @Test
    void aLoadingIndicatorIsNeverWaitedForToAppear() {
        String note = FeedbackNotes.of(new StepFeedback(5, SAVE, List.of(), List.of(spinner(20, 6500)), 0, true), false);

        assertTrue(note.contains("div.spinner-border \"Loading...\" (20ms in, gone after 6.5s)"), note);
        assertFalse(note.contains("textToBePresent"), note);
        assertTrue(note.contains("don't wait for it to appear"), note);
        assertTrue(note.contains("new WebDriverWait(driver, Duration.ofSeconds(13)).until(ExpectedConditions"
                + ".invisibilityOfElementLocated(By.cssSelector(\".spinner-border\")));"), note);
        assertEquals(10, FeedbackNotes.loadingTimeoutSeconds(spinner(20, -1)));
    }

    @Test
    void aToastAfterALoadingIndicatorGetsTheAdvice() {
        List<Message> during = List.of(spinner(10, 50), spinner(80, 50), spinner(150, 50), toast(420, -1));

        String note = FeedbackNotes.of(new StepFeedback(5, SAVE, List.of(), during, 0, true), false);

        assertTrue(note.contains("page showed div.Toastify__toast \"Saved Successfully\""), "listed first: " + note);
        assertTrue(note.contains("textToBePresentInElementLocated(By.cssSelector(\".Toastify__toast\")"), note);

        String earlier = FeedbackNotes.of(
                new StepFeedback(5, SAVE, List.of(toast(420, -1)), List.of(spinner(10, 50)), 0, true), true);
        assertTrue(earlier.contains("textToBePresentInElementLocated(By.cssSelector(\".Toastify__toast\")"), earlier);
        assertFalse(earlier.contains("Loading..."), earlier);
    }

    @Test
    void onceExplainedALoadingIndicatorIsReportedOnlyWhenItShowsThePageWasBusy() {
        assertEquals("", FeedbackNotes.of(
                new StepFeedback(5, SAVE, List.of(), List.of(spinner(20, 300)), 0, true), true));

        String late = FeedbackNotes.of(new StepFeedback(5, SAVE, List.of(spinner(900, 300)), List.of(), 0, true), true);
        assertTrue(late.contains("After step 4 (click By.id: save) returned, the page showed div.spinner-border"), late);
        assertFalse(late.contains("WebDriverWait"), late);

        String still = FeedbackNotes.of(new StepFeedback(5, SAVE, List.of(), List.of(spinner(20, -1)), 0, true), true);
        assertTrue(still.contains("\"Loading...\" (20ms in, still shown)"), still);
        assertFalse(still.contains("WebDriverWait"), still);
    }

    @Test
    void theLoadingAdviceIsGivenOncePerSession() {
        BrowserSessions sessions = new BrowserSessions(5);
        Tools first = withSpinner();
        Tools second = withSpinner();

        assertTrue(FeedbackNotes.forLastStep(sessions, first).contains("invisibilityOfElementLocated"));
        assertEquals("", FeedbackNotes.forLastStep(sessions, first));
        assertTrue(FeedbackNotes.forLastStep(sessions, second).contains("invisibilityOfElementLocated"));
    }

    private static Tools withSpinner() {
        Tools tools = mock(Tools.class);
        when(tools.getCurrentStep()).thenReturn(new AutoWaiter.Step(5, "click By.id: next", 2000));
        when(tools.consumeStepFeedback())
                .thenReturn(new StepFeedback(5, SAVE, List.of(), List.of(spinner(20, 300)), 0, true));
        return tools;
    }

    @Test
    void theTimeoutIsTwiceTheTimeToAppearAndAtLeastFiveSeconds() {
        assertEquals(5, FeedbackNotes.timeoutSeconds(toast(400, -1)));
        assertEquals(8, FeedbackNotes.timeoutSeconds(toast(3700, -1)));
    }
}
