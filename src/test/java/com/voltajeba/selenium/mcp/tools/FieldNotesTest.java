package com.voltajeba.selenium.mcp.tools;

import com.voltajeba.selenium.mcp.webdriver.AutoWaiter;
import com.voltajeba.selenium.mcp.webdriver.FieldObserver.Change;
import com.voltajeba.selenium.mcp.webdriver.FieldObserver.Changes;
import com.voltajeba.selenium.mcp.webdriver.FieldObserver.StepFields;
import com.voltajeba.selenium.mcp.webdriver.Tools;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FieldNotesTest {

    private static final AutoWaiter.Step STATUS = new AutoWaiter.Step(4, "click By.id: status", 1000);
    private static final Change FILLED = new Change("By.id(\"batchNo\")", true, false, "C104312");
    private static final Change CHANGED = new Change("By.id(\"amount\")", false, false, "1,000.00");
    private static final Change CLEARED = new Change("By.id(\"search\")", false, true, "");

    @Test
    void aStepThatChangedNothingElseSaysNothing() {
        assertEquals("", FieldNotes.of(new StepFields(5, STATUS, Changes.NONE, Changes.NONE)));
    }

    @Test
    void aFilledFieldGetsAWaitThatDoesNotHardCodeItsValue() {
        String note = FieldNotes.of(during(FILLED));

        assertTrue(note.startsWith("\n[fields] During this step the page itself filled in By.id(\"batchNo\") (was empty, "
                + "now \"C104312\")."), note);
        assertTrue(note.contains("new WebDriverWait(driver, Duration.ofSeconds(10)).until(ExpectedConditions"
                + ".attributeToBeNotEmpty(driver.findElement(By.id(\"batchNo\")), \"value\"));"), note);
        assertEquals(note.indexOf("C104312"), note.lastIndexOf("C104312"), note);
    }

    @Test
    void aChangedFieldIsComparedWithItsValueBeforeTheStep() {
        String note = FieldNotes.of(during(CHANGED));

        assertTrue(note.contains("String before = driver.findElement(By.id(\"amount\")).getDomProperty(\"value\");"), note);
        assertTrue(note.contains("until(d -> !before.equals(d.findElement(By.id(\"amount\")).getDomProperty(\"value\")));"), note);
    }

    @Test
    void theAdviceIsForTheFilledFieldFirst() {
        String note = FieldNotes.of(during(CLEARED, CHANGED, FILLED));

        assertTrue(note.contains("cleared By.id(\"search\"); changed By.id(\"amount\") (now \"1,000.00\"); filled in"), note);
        assertTrue(note.contains("attributeToBeNotEmpty"), note);
        assertFalse(note.contains("String before"), note);
        assertTrue(FieldNotes.of(during(CLEARED)).contains("attributeToBe(By.id(\"search\"), \"value\", \"\")"));
    }

    @Test
    void aChangeAfterThePreviousStepIsPutDownToThatStep() {
        String note = FieldNotes.of(new StepFields(5, STATUS, new Changes(List.of(FILLED), 2), Changes.NONE));

        assertTrue(note.contains("After step 4 (click By.id: status) returned, the page itself filled in"), note);
        assertTrue(note.contains("changed 2 more field(s) - that step's effect, not this one's."), note);
    }

    @Test
    void aFieldWithNoLocatorOrAHiddenValueSaysSo() {
        String note = FieldNotes.of(during(new Change("input.generated", true, false, null)));

        assertTrue(note.contains("filled in input.generated (was empty, value not shown)"), note);
        assertTrue(note.contains("driver.findElement(<locator>)"), note);
    }

    @Test
    void onlyTheLastStepsChangesAreReported() {
        Tools tools = mock(Tools.class);
        when(tools.getLastFieldChanges()).thenReturn(during(FILLED));
        when(tools.getCurrentStep()).thenReturn(new AutoWaiter.Step(5, "click By.id: next", 2000));
        assertTrue(FieldNotes.forLastStep(tools).contains("batchNo"));

        when(tools.getCurrentStep()).thenReturn(new AutoWaiter.Step(6, "click By.id: next", 2000));
        assertEquals("", FieldNotes.forLastStep(tools));
    }

    private static StepFields during(Change... changes) {
        return new StepFields(5, STATUS, Changes.NONE, new Changes(List.of(changes), 0));
    }
}
