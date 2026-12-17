package com.voltajeba.selenium.mcp.webdriver;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.openqa.selenium.By;
import org.openqa.selenium.SearchContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class LocatorsTest {

    private final Locators locators = new Locators();

    @Test
    void everyStrategyAndAliasResolves() {
        assertEquals(By.id("q"), locators.toBy("id", "q"));
        assertEquals(By.name("q"), locators.toBy("name", "q"));
        assertEquals(By.cssSelector("a.b"), locators.toBy("css", "a.b"));
        assertEquals(By.cssSelector("a.b"), locators.toBy("cssSelector", "a.b"));
        assertEquals(By.xpath("//a"), locators.toBy("xpath", "//a"));
        assertEquals(By.className("btn"), locators.toBy("className", "btn"));
        assertEquals(By.className("btn"), locators.toBy("class", "btn"));
        assertEquals(By.linkText("Home"), locators.toBy("linkText", "Home"));
        assertEquals(By.partialLinkText("Ho"), locators.toBy("partialLinkText", "Ho"));
        assertEquals(By.tagName("a"), locators.toBy("tagName", "a"));
        assertEquals(By.tagName("a"), locators.toBy("tag", "a"));
    }

    @Test
    void pasteableStrategiesHaveJavaSource() {
        assertEquals("By.id(\"q\")", Locators.javaSource("id", "q"));
        assertEquals("By.cssSelector(\"img[title='Add']\")", Locators.javaSource(" CSS ", "img[title='Add']"));
        assertEquals("By.xpath(\"//a[@title=\\\"x\\\"]\")", Locators.javaSource("xpath", "//a[@title=\"x\"]"));
        assertEquals("By.className(\"btn\")", Locators.javaSource("class", "btn"));
        assertEquals("By.partialLinkText(\"a\\\\b\\n\")", Locators.javaSource("partialLinkText", "a\\b\n"));
        assertEquals("By.tagName(\"td\")", Locators.javaSource("tag", "td"));
        // their XPath is hundreds of characters long, so these have none
        assertEquals(null, Locators.javaSource("text", "Save"));
        assertEquals(null, Locators.javaSource("partialText", "Save"));
        assertEquals(null, Locators.javaSource("label", "Save"));
        assertEquals(null, Locators.javaSource("ref", "e12"));
    }

    @Test
    void strategyNamesIgnoreCaseAndSurroundingSpace() {
        assertEquals(By.cssSelector("a"), locators.toBy("  CSSSelector ", "a"));
        assertEquals(By.xpath("//a"), locators.toBy("XPath", "//a"));
    }

    @Test
    void anUnknownStrategyIsRejectedByName() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> locators.toBy("ref", "e12"));

        assertEquals("Unsupported locator type: ref", e.getMessage());
    }

    @Test
    void textStrategiesDescribeThemselvesByTheirText() {
        assertEquals("By.text: Create Put", locators.toBy("text", "Create Put").toString());
        assertEquals("By.partialText: Create", locators.toBy("partialText", "Create").toString());
        assertEquals("By.label: Add New", locators.toBy("Label", "Add New").toString());
    }

    @Test
    void blankTextIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> locators.toBy("text", "  "));
        assertThrows(IllegalArgumentException.class, () -> locators.toBy("label", " "));
    }

    /** What a page does with it is covered by ChromeIntegrationTest; here, that it stays XPath 1.0 and quotes safely. */
    @Test
    void labelMatchesTheLabelElementAndTheFourAttributes() {
        SearchContext context = mock(SearchContext.class);
        locators.byLabel("  Don't\n  save ").findElements(context);

        ArgumentCaptor<By> sent = ArgumentCaptor.forClass(By.class);
        verify(context).findElements(sent.capture());
        String literal = "\"Don't save\"";
        assertEquals(By.xpath("//*[@id=//label[normalize-space()=" + literal + "]/@for]"
                + " | //label[normalize-space()=" + literal + "]//*[self::input or self::select or self::textarea]"
                + " | //*[normalize-space(@aria-label)=" + literal + " or normalize-space(@title)=" + literal
                + " or normalize-space(@alt)=" + literal + " or normalize-space(@placeholder)=" + literal + "]"),
                sent.getValue());
    }

    @Test
    void xpathLiteralsQuoteWhicheverWayTheValueAllows() {
        assertEquals("'Save'", Locators.xpathLiteral("Save"));
        assertEquals("\"Don't save\"", Locators.xpathLiteral("Don't save"));
        assertEquals("'Say \"hi\"'", Locators.xpathLiteral("Say \"hi\""));
        assertEquals("concat('It', \"'\", 's \"x\"')", Locators.xpathLiteral("It's \"x\""));
    }

    @Test
    void indexOrVisibleOnlyNarrowTheLocatorAndNeitherLeavesItPlain() {
        assertEquals(By.id("q"), locators.toBy("id", "q", null, false));
        assertInstanceOf(FilteredBy.class, locators.toBy("id", "q", 1, false));
        assertInstanceOf(FilteredBy.class, locators.toBy("id", "q", null, true));
    }
}
