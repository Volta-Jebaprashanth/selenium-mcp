package com.voltajeba.selenium.mcp.webdriver;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.Select;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Operates {@code <select>} dropdowns on a single {@link WebDriver} instance via
 * Selenium's {@link Select} support class. The {@link By} methods that change a selection return the
 * {@code <select>} they changed.
 */
public class SelectHelper {

    private final WebDriver driver;
    private final Locators locators;

    public SelectHelper(WebDriver driver, Locators locators) {
        this.driver = driver;
        this.locators = locators;
    }

    public WebElement selectByVisibleText(By locator, String text) {
        return change(locator, select -> select.selectByVisibleText(text));
    }

    public void selectByVisibleText(String locatorType, String locatorValue, String text) {
        selectByVisibleText(locators.toBy(locatorType, locatorValue), text);
    }

    public WebElement selectByValue(By locator, String value) {
        return change(locator, select -> select.selectByValue(value));
    }

    public void selectByValue(String locatorType, String locatorValue, String value) {
        selectByValue(locators.toBy(locatorType, locatorValue), value);
    }

    public WebElement selectByIndex(By locator, int index) {
        return change(locator, select -> select.selectByIndex(index));
    }

    public void selectByIndex(String locatorType, String locatorValue, int index) {
        selectByIndex(locators.toBy(locatorType, locatorValue), index);
    }

    public WebElement deselectAll(By locator) {
        return change(locator, Select::deselectAll);
    }

    public void deselectAll(String locatorType, String locatorValue) {
        deselectAll(locators.toBy(locatorType, locatorValue));
    }

    public List<String> getSelectedOptionsText(By locator) {
        return select(locator).getAllSelectedOptions().stream()
                .map(option -> option.getText())
                .collect(Collectors.toList());
    }

    public List<String> getSelectedOptionsText(String locatorType, String locatorValue) {
        return getSelectedOptionsText(locators.toBy(locatorType, locatorValue));
    }

    public boolean isMultiple(By locator) {
        return select(locator).isMultiple();
    }

    public boolean isMultiple(String locatorType, String locatorValue) {
        return isMultiple(locators.toBy(locatorType, locatorValue));
    }

    private WebElement change(By locator, Consumer<Select> body) {
        WebElement element = driver.findElement(locator);
        body.accept(new Select(element));
        return element;
    }

    private Select select(By locator) {
        return new Select(driver.findElement(locator));
    }
}
