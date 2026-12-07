package com.testingautomation.testautomation.services.flowService;

import com.testingautomation.testautomation.dto.FlowExecutionContext;
import com.testingautomation.testautomation.entities.flow.FlowStep;
import com.testingautomation.testautomation.entities.flow.Flow;
import com.testingautomation.testautomation.enums.flow.VerificationType;
import com.testingautomation.testautomation.globalException.GlobalExceptionHandler;
import com.testingautomation.testautomation.services.VerificationService;
import lombok.AllArgsConstructor;
import org.openqa.selenium.*;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.Wait;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.File;
import java.time.Duration;
import java.util.Map;

@Service
@AllArgsConstructor
public class ActionHandlerService {

    private static final Logger logger = LoggerFactory.getLogger(ActionHandlerService.class);

    @Autowired
    private final VerificationService verificationService;

    @Autowired
    private final FlowSseService flowSseService;
    public void handleNavigate(WebDriver driver, FlowStep step) {
        String url = step.getValue();
        if (url == null || url.isEmpty()) {
            logger.warn("Cannot perform NAVIGATE action: URL is missing in step [{}]", step.getName());
            return;
        }
        logger.info("Navigating to URL: {}", url);
        try{
            driver.get(url);
        }catch(Exception e){
            throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"Navigation error!","Unable to Navigate on "+step.getValue(),e);
        }
    }

    public void handleType(WebDriver driver, WebElement element, FlowStep step) {
        if (element == null) return;
        logger.info("Typing value [{}] into element", step.getValue());
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(10));
        try {
            // Scroll into view
            try {
                ((JavascriptExecutor) driver).executeScript(
                        "arguments[0].scrollIntoView({block:'center',inline:'center'});",
                        element);
                // Wait until clickable to avoid ElementNotInteractableException
                wait.until(ExpectedConditions.elementToBeClickable(element));
            } catch (Exception ignored) {
                logger.warn("Element might not be clickable, proceeding with type attempt anyway");
            }

            try {
                element.clear();
                if (step.getValue() != null) {
                    element.sendKeys(step.getValue());
                }
            } catch (ElementNotInteractableException e) {
                logger.warn("Element not interactable natively, falling back to JavaScript Type");
                ((JavascriptExecutor) driver).executeScript("arguments[0].value = '';", element);
                if (step.getValue() != null) {
                    ((JavascriptExecutor) driver).executeScript("arguments[0].value = arguments[1];", element, step.getValue());
                    ((JavascriptExecutor) driver).executeScript("arguments[0].dispatchEvent(new Event('input', { bubbles: true })); arguments[0].dispatchEvent(new Event('change', { bubbles: true }));", element);
                }
            }
        } catch (Exception e) {
            throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"Type error!","Unable to Type on element with "+step.getSelector()+" selector",e);
        }
    }

    public void handleClick(WebDriver driver, WebElement element, FlowStep step) {
        if (element == null) return;

        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(10));

        try {
            // Scroll into view (handles nested scrollable containers)
            smartScrollIntoView(driver, element);

            // Wait until clickable
            wait.until(ExpectedConditions.elementToBeClickable(element));

            // Native Selenium click (preferred)
            element.click();

            logger.info("Clicked [{}]", step.getSelector());
            return;

        } catch (ElementClickInterceptedException e) {

            logger.warn("Click intercepted, trying Actions click.");

        } catch (ElementNotInteractableException e) {

            logger.warn("Element not interactable, trying Actions click.");

        } catch (StaleElementReferenceException e) {

            logger.warn("Element became stale, re-locating and retrying click: {}", step.getSelector());
            try {
                WebElement freshElement = driver.findElement(By.xpath(step.getSelector()));
                wait.until(ExpectedConditions.elementToBeClickable(freshElement));
                freshElement.click();
                logger.info("Clicked after stale recovery [{}]", step.getSelector());
                return;
            } catch (Exception retryEx) {
                throw new GlobalExceptionHandler.FlowExecutionException(
                        step.getStepOrder(), step.getName(), step.getActionType(),
                        "Click error!", "Element became stale: " + step.getSelector(), retryEx);
            }
        }

        // Fallback 1 - Actions API
        try {
            new Actions(driver)
                    .moveToElement(element)
                    .pause(Duration.ofMillis(100))
                    .click()
                    .perform();

            logger.info("Clicked using Actions [{}]", step.getSelector());
            return;

        } catch (Exception ignored) {
        }

        // Fallback 2 - JavaScript click
        try {
            ((JavascriptExecutor) driver)
                    .executeScript("arguments[0].click();", element);

            logger.info("Clicked using JavaScript [{}]", step.getSelector());
            return;

        } catch (Exception ignored) {
        }

        // Fallback 3 - Full mouse event sequence
        try {
            ((JavascriptExecutor) driver).executeScript("""
            const el = arguments[0];
            ['pointerover','mouseover','mousemove',
             'pointerdown','mousedown',
             'pointerup','mouseup','click']
            .forEach(type => {
                const C = type.startsWith('pointer') ? PointerEvent : MouseEvent;
                el.dispatchEvent(new C(type,{
                    bubbles:true,
                    cancelable:true,
                    view:window
                }));
            });
        """, element);

            logger.info("Clicked using mouse event sequence [{}]", step.getSelector());
            return;

        } catch (Exception e) {

            throw new GlobalExceptionHandler.FlowExecutionException(
                    step.getStepOrder(),
                    step.getName(),
                    step.getActionType(),
                    "Click error!",
                    "Unable to click " + step.getSelector(),
                    e);
        }
    }
    public void handleCheckbox(WebElement element, FlowStep step) {
        if (element == null) return;
        boolean targetState = Boolean.parseBoolean(step.getValue());
        boolean currentState = element.isSelected();
        logger.info("Checkbox target state: [{}], current state: [{}]", targetState, currentState);
        logger.info("Displayed : {}", element.isDisplayed());
        logger.info("Enabled   : {}", element.isEnabled());
        logger.info("Selected  : {}", element.isSelected());
        logger.info("Location  : {}", element.getLocation());
        logger.info("Size      : {}", element.getSize());
        try{
            element.click();
        }catch(Exception e){
            throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"CheckBox error!","Unable to click (checkbox) on "+step.getSelector(),e);
        }
    }

    public void handleRadio(WebElement element, FlowStep step) {
        if (element == null) return;
        logger.info("Selecting radio button");
        if (!element.isSelected()) {
            element.click();
        }
    }

    public void handleSelect(WebElement element, FlowStep step) {
        if (element == null) return;
        logger.info("Selecting option with text/value [{}]", step.getValue());
        Select select = new Select(element);
        try {
            select.selectByVisibleText(step.getValue());
        } catch (Exception e) {
            logger.warn("Could not select by visible text, attempting by value.");
            select.selectByValue(step.getValue());
        }
    }

    public void handleDate(WebElement element, FlowStep step) {
        if (element == null) return;
        // Typically dating inputs can just be typed into using sendKeys in Selenium
        logger.info("Setting date value to [{}]", step.getValue());
        element.clear();
        element.sendKeys(step.getValue());
        // Alternatively, use JS if it's a readonly datepicker
        // ((JavascriptExecutor) driver).executeScript("arguments[0].value = arguments[1];", element, step.getValue());
    }

    public void handleFileUpload(WebElement element, FlowStep step) {
        if (element == null) return;
        logger.info("Uploading file from path [{}]", step.getValue());
        // The value should be the absolute path to the file
        File file = new File(step.getValue());
        if (!file.exists()) {
            logger.error("File does not exist at path: {}", step.getValue());
            return;
        }
        element.sendKeys(file.getAbsolutePath());
    }

    public void handleHover(WebDriver driver, WebElement element, FlowStep step) {
        if (element == null) return;
        logger.info("Hovering over element");
        try{
            Actions actions = new Actions(driver);
            actions.moveToElement(element).perform();
        }catch(Exception e){
            throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"Hover error!","Unable to hover on "+step.getSelector(),e);
        }

    }

    public void handleWait(FlowStep step) {
        int waitTime = step.getValue() != null && !step.getValue().trim().isEmpty() ? Integer.parseInt(step.getValue()) : 1000;
        logger.info("Hard waiting for {} milliseconds", waitTime);
        try {
            Thread.sleep(waitTime);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public void handleTabLoadTimeout(FlowStep step) {
        int waitTime = 5000; // default 5 seconds
        if (step.getValue() != null && !step.getValue().trim().isEmpty()) {
            try {
                waitTime = Integer.parseInt(step.getValue());
            } catch (NumberFormatException ignored) {}
        }
        logger.info("Waiting {} ms for tab to load...", waitTime);
        try {
            Thread.sleep(waitTime);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public void handleScroll(WebDriver driver, WebElement element, FlowStep step) {
        logger.info("Scrolling to element");
        if (element != null) {
            smartScrollIntoView(driver, element);
        } else if (step.getValue() != null) {
            // Scroll by pixel value, e.g. "0, 500"
            ((JavascriptExecutor) driver).executeScript("window.scrollBy(" + step.getValue() + ");");
        }
    }

    public void handlePressKey(WebElement element, FlowStep step) {
        if (element == null) return;
        logger.info("Pressing key [{}]", step.getValue());
        String keyName = step.getValue().toUpperCase();
        try {
            Keys key = Keys.valueOf(keyName);
            element.sendKeys(key);
        } catch (IllegalArgumentException e) {
            logger.warn("Unknown key [{}], sending as standard text", keyName);
            element.sendKeys(step.getValue());
        }
    }

    public void handleDragDrop(WebDriver driver, WebElement sourceElement, FlowStep step) {
        if (sourceElement == null) return;
        // value should contain the target locator for the drop
        String targetLocator = step.getValue();
        if (targetLocator == null || targetLocator.isEmpty()) {
            logger.warn("Target locator value is empty for DragDrop step [{}]", step.getName());
            return;
        }
        
        logger.info("Dragging element to target [{}]", targetLocator);
        try {
            WebElement targetElement = driver.findElement(By.cssSelector(targetLocator));
            Actions actions = new Actions(driver);
            actions.dragAndDrop(sourceElement, targetElement).perform();
        } catch (Exception e) {
            logger.error("Failed to perform DragDrop to target {}: {}", targetLocator, e.getMessage());
        }
    }

    public void handleSwitchToNewTab(WebDriver driver, FlowStep step, com.testingautomation.testautomation.dto.FlowExecutionContext context) {
        String targetRef = step.getToTabRef() != null ? step.getToTabRef() : (step.getTabRef() != null ? step.getTabRef() : "tab_0");
        logger.info("Switching to new tab [{}]", targetRef);

        long timeoutMs = step.getPageReadyTimeoutMs() != null ? step.getPageReadyTimeoutMs() : 30000;
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofMillis(timeoutMs));

        try {
            wait.until(d -> d.getWindowHandles().size() > context.getTabRefToHandle().size());

            String newHandle = null;
            for (String handle : driver.getWindowHandles()) {
                if (!context.getTabRefToHandle().containsValue(handle)) {
                    newHandle = handle;
                    break;
                }
            }

            if (newHandle != null) {
                driver.switchTo().window(newHandle);
                context.getTabRefToHandle().put(targetRef, newHandle);
                context.getWindowStack().push(newHandle);
                context.setCurrentTabRef(targetRef);

                // wait for page ready
                wait.until(d -> ((JavascriptExecutor) d).executeScript("return document.readyState").equals("complete"));
            }
        } catch (TimeoutException e) {
            try {
                flowSseService.sendTabStuck(context.getFlowId(), step, context.getDriver().getCurrentUrl());
            } catch (Exception ignored) {}
            if (!Boolean.TRUE.equals(step.getContinueOnFailure())) {
                throw new GlobalExceptionHandler.FlowExecutionException(
                        step.getStepOrder(), step.getName(), step.getActionType(),
                        "New tab did not open or load in time", "Timeout waiting for new tab", e
                );
            }
        }
    }

    public void handleSwitchToParentTab(WebDriver driver, FlowStep step, com.testingautomation.testautomation.dto.FlowExecutionContext context) {
        logger.info("Switching to parent tab [{}]", step.getSourceTabRef());
        String targetRef = step.getSourceTabRef() != null ? step.getSourceTabRef() : "tab_0";
        String handle = context.getTabRefToHandle().get(targetRef);

        if (handle != null) {
            driver.switchTo().window(handle);
            context.setCurrentTabRef(targetRef);
        } else {
            throw new GlobalExceptionHandler.FlowExecutionException(
                    step.getStepOrder(), step.getName(), step.getActionType(),
                    "Parent tab not found", "Could not find handle for tab " + targetRef, null
            );
        }
    }

    public void handleSwitchTab(WebDriver driver, FlowStep step, com.testingautomation.testautomation.dto.FlowExecutionContext context) {
        String targetRef = step.getToTabRef() != null ? step.getToTabRef() : (step.getTabRef() != null ? step.getTabRef() : "tab_0");
        logger.info("Switching tab to [{}]", targetRef);
        String handle = context.getTabRefToHandle().get(targetRef);

        if (handle != null) {
            driver.switchTo().window(handle);
            context.setCurrentTabRef(targetRef);
        } else {
            throw new GlobalExceptionHandler.FlowExecutionException(
                    step.getStepOrder(), step.getName(), step.getActionType(),
                    "Target tab not found", "Could not find handle for tab " + targetRef, null
            );
        }
    }

    public void handleCloseTab(WebDriver driver, FlowStep step, FlowExecutionContext context) {
        logger.info("Closing tab [{}]", step.getTabRef());
        String tabToClose = step.getTabRef() != null ? step.getTabRef() : context.getCurrentTabRef();
        String handle = context.getTabRefToHandle().get(tabToClose);

        if (handle != null) {
            String currentHandle = driver.getWindowHandle();
            if (!currentHandle.equals(handle)) {
                driver.switchTo().window(handle);
            }
            driver.close();
            context.getTabRefToHandle().remove(tabToClose);
            context.getWindowStack().remove(handle);

            if (!context.getWindowStack().isEmpty()) {
                String topHandle = context.getWindowStack().peek();
                driver.switchTo().window(topHandle);
                // Find tabRef for topHandle
                for (java.util.Map.Entry<String, String> entry : context.getTabRefToHandle().entrySet()) {
                    if (entry.getValue().equals(topHandle)) {
                        context.setCurrentTabRef(entry.getKey());
                        break;
                    }
                }
            }
        }
    }

    public void handleVerify(WebDriver driver, WebElement element, FlowStep step,int waitTime) {
//        if(element!=null){
//            handleHover(driver,element,step);
//        }
        if (element != null) {
            smartScrollIntoView(driver, element);
        }
        VerificationType vType = step.getVerificationType();
        if (vType == null) {
            logger.warn("VerificationType is null for step [{}], defaulting to VISIBLE check", step.getName());
            vType = VerificationType.VISIBLE;
        }

        String expected = step.getExpectedValue();
        logger.info("Running verification [{}] on step [{}], expected value: [{}]", vType, step.getName(), expected);

        switch (vType) {

            // ── Element state ────────────────────────────────────────────────────────
            case VISIBLE: {
                logger.info("Verifying visibility of element [{}]", step.getName());
                logger.info("Element : {}",element);
                if (!verificationService.isActuallyVisible(driver, element)) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"VISIBLE verification failed","VISIBLE verification failed: element is not visible. Selector: " + step.getSelector(),null);
                }
                logger.info("VISIBLE verification passed.");
                break;
            }

            case NOT_VISIBLE: {
                // element may already be null (not found), or present but hidden — both are acceptable
                boolean notVisible = !verificationService.isActuallyVisible(driver, element);
                if (!notVisible) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"NOT_VISIBLE verification failed","NOT_VISIBLE verification failed: element is visible. Selector: " + step.getSelector(),null);
                }
                logger.info("NOT_VISIBLE verification passed.");
                break;
            }

            case EXISTS: {
                // Presence in the DOM is sufficient — it need not be displayed
                java.util.List<WebElement> existsMatches = driver.findElements(By.cssSelector(step.getSelector()));
                if (existsMatches.isEmpty()) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"EXISTS verification failed","EXISTS verification failed: no element found in DOM. Selector: " + step.getSelector(),null);
                }
                logger.info("EXISTS verification passed. Found {} element(s).", existsMatches.size());
                break;
            }

            case NOT_EXISTS: {
                java.util.List<WebElement> notExistsMatches = driver.findElements(By.cssSelector(step.getSelector()));
                if (!notExistsMatches.isEmpty()) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"NOT_EXISTS verification failed","NOT_EXISTS verification failed: element(s) found in DOM. Selector: " + step.getSelector(),null);
                }
                logger.info("NOT_EXISTS verification passed.");
                break;
            }

            case ENABLED: {
                if (element == null || !element.isEnabled()) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"ENABLED verification failed","ENABLED verification failed: element is not enabled. Selector: " + step.getSelector(),null);
                }
                logger.info("ENABLED verification passed.");
                break;
            }

            case DISABLED: {
                if (element == null || element.isEnabled()) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"DISABLED verification failed","DISABLED verification failed: element is enabled (expected disabled). Selector: " + step.getSelector(),null);
                }
                logger.info("DISABLED verification passed.");
                break;
            }

            case CHECKED: {
                if (element == null || !element.isSelected()) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"CHECKED verification failed","CHECKED verification failed: element is not checked/selected. Selector: " + step.getSelector(),null);
                }
                logger.info("CHECKED verification passed.");
                break;
            }

            case UNCHECKED: {
                if (element == null || element.isSelected()) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"UNCHECKED verification failed","UNCHECKED verification failed: element is checked/selected (expected unchecked). Selector: " + step.getSelector(),null);
                }
                logger.info("UNCHECKED verification passed.");
                break;
            }

            // ── Text / Value content ─────────────────────────────────────────────────
            case TEXT: {
                logger.info("Element before {}",element);
                if (element == null) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"TEXT verification failed","TEXT verification failed: element is null. Selector: " + step.getSelector(),null);
                }
                String rawActual = null;
                String textSource = step.getTextSource() != null ? step.getTextSource().toLowerCase() : "";
                logger.info("TextSource:  {}",textSource);
                rawActual = element.getText();
                if(rawActual == null || rawActual.isEmpty()){
                    switch (textSource) {
                        case "value":
                            rawActual = element.getAttribute("value");
                            break;
                        case "placeholder":
                            rawActual = element.getAttribute("placeholder");
                            break;
                        case "text":
                            rawActual = element.getText();
                            if (rawActual == null || rawActual.isEmpty()) {
                                rawActual = (String) ((JavascriptExecutor) driver)
                                        .executeScript("return arguments[0].textContent;", element);
                            }
                            break;
                        default:
                            rawActual = element.getText();
                            if (rawActual == null || rawActual.isEmpty()) {
                                rawActual = (String) ((JavascriptExecutor) driver)
                                        .executeScript("return arguments[0].textContent;", element);
                            }
                            if (rawActual == null || rawActual.isEmpty()) {
                                rawActual = element.getAttribute("value");
                            }
                            if(rawActual == null || rawActual.isEmpty()){
                                rawActual = element.getAttribute("placeholder");
                            }
                            break;
                    }
                }


//                 Normalize: collapse all whitespace sequences (spaces, newlines, tabs) → single space, then trim.
                rawActual   = rawActual   != null ? rawActual.replaceAll("\\s+", " ").trim() : "";
                expected = expected    != null ? expected.replaceAll("\\s+", " ").trim() : "";

                logger.info("TEXT verification. Expected: [{}], Actual: [{}]", expected, rawActual);

                if (!rawActual.trim().equals(expected.trim())) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"TEXT verification failed",String.format("TEXT verification failed: expected [%s] but found [%s]. Selector: %s", expected, rawActual, step.getSelector()),null);
                }
                logger.info("TEXT verification passed. Value: [{}]", rawActual);
                break;
            }

            case CONTAINS: {
                if (element == null) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"CONTAINS verification failed","CONTAINS verification failed: element is null. Selector: " + step.getSelector(),null);
                }
                String rawActual = getElementTextForVerification(driver, element, step);
                rawActual = rawActual != null ? rawActual.replaceAll("\\s+", " ").trim() : "";
                expected = expected != null ? expected.replaceAll("\\s+", " ").trim() : "";

                logger.info("CONTAINS verification. Expected: [{}], Actual: [{}]", expected, rawActual);

                if (!rawActual.contains(expected)) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"CONTAINS verification failed",String.format("CONTAINS verification failed: expected [%s] to be contained in [%s]. Selector: %s", expected, rawActual, step.getSelector()),null);
                }
                logger.info("CONTAINS verification passed. Value: [{}]", rawActual);
                break;
            }

            case NOT_EQUALS: {
                if (element == null) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"NOT_EQUALS verification failed","NOT_EQUALS verification failed: element is null. Selector: " + step.getSelector(),null);
                }
                String rawActual = getElementTextForVerification(driver, element, step);
                rawActual = rawActual != null ? rawActual.replaceAll("\\s+", " ").trim() : "";
                expected = expected != null ? expected.replaceAll("\\s+", " ").trim() : "";

                logger.info("NOT_EQUALS verification. Expected: [{}], Actual: [{}]", expected, rawActual);

                if (rawActual.equals(expected)) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"NOT_EQUALS verification failed",String.format("NOT_EQUALS verification failed: text was exactly equal to [%s]. Selector: %s", expected, step.getSelector()),null);
                }
                logger.info("NOT_EQUALS verification passed. Value: [{}]", rawActual);
                break;
            }

            case TOOLTIP: {
                handleTooltipVerification(driver, element, step, waitTime, expected);
                break;
            }

            case VALUE: {
                if (element == null) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"VALUE verification failed","VALUE verification failed: element is null. Selector: " + step.getSelector(),null);
                }
                String actualValue = element.getAttribute("value");
                if (actualValue == null) actualValue = "";
                String expectedValue = expected != null ? expected.trim() : "";
                if (!actualValue.trim().equals(expectedValue)) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"VALUE verification failed",String.format("VALUE verification failed: expected [%s] but found [%s]. Selector: %s",
                            expectedValue, actualValue.trim(), step.getSelector()),null);

                }
                logger.info("VALUE verification passed. Value: [{}]", actualValue);
                break;
            }

            case SELECTED_VALUE: {
                if (element == null) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"SELECTED_VALUE verification failed","SELECTED_VALUE verification failed: element is null. Selector: " + step.getSelector(),null);
                }
                org.openqa.selenium.support.ui.Select select = new org.openqa.selenium.support.ui.Select(element);
                WebElement selectedOption = select.getFirstSelectedOption();
                String actualText = selectedOption != null ? selectedOption.getText() : "";
                if (actualText == null) actualText = "";
                String expectedValue = expected != null ? expected.trim() : "";

                if (!actualText.trim().equals(expectedValue)) {
                    String actualValAttr = selectedOption != null ? selectedOption.getAttribute("value") : "";
                    if (actualValAttr == null) actualValAttr = "";
                    if (!actualValAttr.trim().equals(expectedValue)) {
                        throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"SELECTED_VALUE verification failed",String.format("SELECTED_VALUE verification failed: expected [%s] but found text [%s] and value [%s]. Selector: %s",
                                expectedValue, actualText.trim(), actualValAttr.trim(), step.getSelector()),null);
                    }
                }
                logger.info("SELECTED_VALUE verification passed. Value: [{}]", expectedValue);
                break;
            }

            // ── Attribute ────────────────────────────────────────────────────────────
            case ATTRIBUTE: {
                if (element == null) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"ATTRIBUTE verification failed","ATTRIBUTE verification failed: element is null. Selector: " + step.getSelector(),null);
                }
                String attrName = step.getAttribute();
                if (attrName == null || attrName.trim().isEmpty()) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"ATTRIBUTE verification failed","ATTRIBUTE verification failed: attribute name is not specified in step [" + step.getName() + "]",null);
                }
                String actualAttr = element.getAttribute(attrName);
                if (actualAttr == null) actualAttr = "";
                String expectedAttr = expected != null ? expected.trim() : "";
                if (!actualAttr.trim().equals(expectedAttr)) {
                    throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(),step.getName(),step.getActionType(),"ATTRIBUTE verification failed", String.format("ATTRIBUTE [%s] verification failed: expected [%s] but found [%s]. Selector: %s",
                            attrName, expectedAttr, actualAttr.trim(), step.getSelector()),null);
                }
                logger.info("ATTRIBUTE [{}] verification passed. Value: [{}]", attrName, actualAttr);
                break;
            }

            // ── Image src ────────────────────────────────────────────────────────────
            case IMAGE: {
                if (element == null) {
                    throw new RuntimeException("IMAGE verification failed: element is null. Selector: " + step.getSelector());
                }
                String attrToCheck = (step.getAttribute() != null && !step.getAttribute().trim().isEmpty())
                        ? step.getAttribute().trim() : "src";
                String actualSrc = element.getAttribute(attrToCheck);
                if (actualSrc == null) actualSrc = "";
                String expectedSrc = expected != null ? expected.trim() : "";
                // If expected is empty we only verify the attribute is non-empty (image loaded)
                if (expectedSrc.isEmpty()) {
                    if (actualSrc.isEmpty()) {
                        throw new RuntimeException(
                                String.format("IMAGE verification failed: attribute [%s] is empty on element. Selector: %s",
                                        attrToCheck, step.getSelector())
                        );
                    }
                } else if (!actualSrc.contains(expectedSrc)) {
                    throw new RuntimeException(
                            String.format("IMAGE verification failed: expected [%s] attribute to contain [%s] but found [%s]. Selector: %s",
                                    attrToCheck, expectedSrc, actualSrc, step.getSelector())
                    );
                }
                logger.info("IMAGE verification passed. [{}]=[{}]", attrToCheck, actualSrc);
                break;
            }

            // ── Page-level ───────────────────────────────────────────────────────────
            case URL: {
                String actualUrl = driver.getCurrentUrl();
                String expectedUrl = expected != null ? expected.trim() : "";
                if (!actualUrl.contains(expectedUrl)) {
                    throw new RuntimeException(
                            String.format("URL verification failed: expected URL to contain [%s] but current URL is [%s]",
                                    expectedUrl, actualUrl)
                    );
                }
                logger.info("URL verification passed. Current URL: [{}]", actualUrl);
                break;
            }

            case TITLE: {
                String actualTitle = driver.getTitle();
                String expectedTitle = expected != null ? expected.trim() : "";
                if (!actualTitle.contains(expectedTitle)) {
                    throw new RuntimeException(
                            String.format("TITLE verification failed: expected title to contain [%s] but found [%s]",
                                    expectedTitle, actualTitle)
                    );
                }
                logger.info("TITLE verification passed. Title: [{}]", actualTitle);
                break;
            }

            // ── Count ────────────────────────────────────────────────────────────────
            case COUNT: {
                java.util.List<WebElement> countMatches = driver.findElements(By.cssSelector(step.getSelector()));
                int actualCount = countMatches.size();
                int expectedCount;
                try {
                    expectedCount = Integer.parseInt(expected != null ? expected.trim() : "0");
                } catch (NumberFormatException e) {
                    throw new RuntimeException("COUNT verification failed: expected value [" + expected + "] is not a valid integer.");
                }
                if (actualCount != expectedCount) {
                    throw new RuntimeException(
                            String.format("COUNT verification failed: expected [%d] element(s) but found [%d]. Selector: %s",
                                    expectedCount, actualCount, step.getSelector())
                    );
                }
                logger.info("COUNT verification passed. Found [{}] element(s).", actualCount);
                break;
            }

            case PAGE_READY: {
                logger.info("Verifying page ready state");
                WebDriverWait wait = new WebDriverWait(driver, Duration.ofMillis(waitTime));
                try {
                    wait.until(d -> ((JavascriptExecutor) d).executeScript("return document.readyState").equals("complete"));
                    logger.info("PAGE_READY verification passed.");
                } catch (TimeoutException e) {
                    throw new GlobalExceptionHandler.FlowExecutionException(
                            step.getStepOrder(), step.getName(), step.getActionType(),
                            "PAGE_READY verification failed", "Page did not reach ready state in time", e
                    );
                }
                break;
            }

            // ── AI (future / not yet implemented) ───────────────────────────────────
            case AI: {
                logger.warn("AI verification type is not yet implemented for step [{}]. Skipping.", step.getName());
                break;
            }

            default:
                logger.warn("Unhandled VerificationType [{}] in step [{}]. Skipping.", vType, step.getName());
        }
    }

    public void handleUrlChange(FlowStep step, Flow flow) {
        long waitTime = resolveUrlChangeWait(step, flow);
        flow.setVersion(1);
        if (waitTime < 0) {
            throw new GlobalExceptionHandler.FlowExecutionException(
                    step.getStepOrder(),
                    step.getName(),
                    step.getActionType(),
                    "Validation Error",
                    "URL_CHANGE wait must be greater than or equal to 0 milliseconds.",
                    null
            );
        }

        logger.info("Handling URL_CHANGE by waiting for {} milliseconds", waitTime);

        if (waitTime == 0) {
            return;
        }

        try {
            Thread.sleep(waitTime);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GlobalExceptionHandler.FlowExecutionException(
                    step.getStepOrder(),
                    step.getName(),
                    step.getActionType(),
                    "Execution interrupted",
                    "Execution interrupted while waiting for URL_CHANGE",
                    e
            );
        }
    }

    private long resolveUrlChangeWait(FlowStep step, Flow flow) {
        if (step.getWait() != null) {
            return step.getWait();
        }
        if (flow != null && flow.getUrlChangeWait() != null) {
            return flow.getUrlChangeWait();
        }
        return 2000L;
    }

    private String getElementTextForVerification(WebDriver driver, WebElement element, FlowStep step) {
        String rawActual = element.getText();
        String textSource = step.getTextSource() != null ? step.getTextSource().toLowerCase() : "";

        if (rawActual == null || rawActual.isEmpty()) {
            switch (textSource) {
                case "value":
                    rawActual = element.getAttribute("value");
                    break;
                case "placeholder":
                    rawActual = element.getAttribute("placeholder");
                    break;
                case "text":
                    rawActual = element.getText();
                    if (rawActual == null || rawActual.isEmpty()) {
                        rawActual = (String) ((JavascriptExecutor) driver).executeScript("return arguments[0].textContent;", element);
                    }
                    break;
                default:
                    rawActual = element.getText();
                    if (rawActual == null || rawActual.isEmpty()) {
                        rawActual = (String) ((JavascriptExecutor) driver).executeScript("return arguments[0].textContent;", element);
                    }
                    if (rawActual == null || rawActual.isEmpty()) {
                        rawActual = element.getAttribute("value");
                    }
                    if (rawActual == null || rawActual.isEmpty()) {
                        rawActual = element.getAttribute("placeholder");
                    }
                    break;
            }
        }
        return rawActual;
    }

    /**
     * Scrolls an element into view by handling both the main window and any
     * nested scrollable ancestor containers (divs/tables with overflow: auto/scroll).
     *
     * Plain scrollIntoView(true) only adjusts the nearest scrollable ancestor at the
     * viewport level — it does NOT scroll inner containers (e.g. a table body with a
     * fixed height and overflow:auto). This method walks up the full ancestor chain
     * and individually scrolls every scrollable parent so the element becomes visible.
     */
    private void smartScrollIntoView(WebDriver driver, WebElement element) {
        // Step 1: Native scrollIntoView centers the element in the viewport (handles simple cases)
        try {
            ((JavascriptExecutor) driver).executeScript(
                    "arguments[0].scrollIntoView({behavior: 'instant', block: 'center', inline: 'nearest'});",
                    element
            );
        } catch (Exception ignored) {}

        // Step 2: Walk up every ancestor and scroll each scrollable container
        try {
            ((JavascriptExecutor) driver).executeScript("""
                var el = arguments[0];
                var parent = el.parentElement;
                while (parent && parent !== document.body && parent !== document.documentElement) {
                    var style = window.getComputedStyle(parent);
                    var overflow = style.overflow + ' ' + style.overflowY + ' ' + style.overflowX;
                    if (/auto|scroll/.test(overflow)) {
                        var rect = el.getBoundingClientRect();
                        var parentRect = parent.getBoundingClientRect();
                        // Center the element within the scrollable container
                        parent.scrollTop  += rect.top  - parentRect.top  - (parentRect.height / 2) + (rect.height / 2);
                        parent.scrollLeft += rect.left - parentRect.left - (parentRect.width  / 2) + (rect.width  / 2);
                    }
                    parent = parent.parentElement;
                }
            """, element);
        } catch (Exception e) {
            logger.warn("smartScrollIntoView ancestor walk failed: {}", e.getMessage());
        }
    }

    private void handleTooltipVerification(WebDriver driver, WebElement element, FlowStep step, int waitTime, String expected) {
        String triggerSelector = extractTriggeringSelector(step.getTriggeringElement());
        String tooltipSelector = step.getSelector() != null ? step.getSelector().trim() : "";

        if (triggerSelector != null && !triggerSelector.isEmpty()) {
            WebElement triggerEl;
            try {
                triggerEl = verificationService.findBestElement(driver, triggerSelector, Duration.ofMillis(waitTime));
            } catch (Exception e) {
                throw new GlobalExceptionHandler.FlowExecutionException(
                        step.getStepOrder(), step.getName(), step.getActionType(),
                        "TOOLTIP verification failed",
                        "TOOLTIP verification failed: unable to find triggeringElement [" + triggerSelector + "]", e);
            }
            smartScrollIntoView(driver, triggerEl);
            try {
                new Actions(driver).moveToElement(triggerEl).perform();
            } catch (Exception e) {
                throw new GlobalExceptionHandler.FlowExecutionException(
                        step.getStepOrder(), step.getName(), step.getActionType(),
                        "TOOLTIP verification failed",
                        "TOOLTIP verification failed: unable to hover triggeringElement [" + triggerSelector + "]", e);
            }
        }

        if (tooltipSelector.isEmpty()) {
            throw new GlobalExceptionHandler.FlowExecutionException(
                    step.getStepOrder(), step.getName(), step.getActionType(),
                    "TOOLTIP verification failed",
                    "TOOLTIP verification failed: selector is empty.", null);
        }

        boolean isCustomTooltip = triggerSelector != null && !triggerSelector.isEmpty() && !triggerSelector.equals(tooltipSelector);
        WebElement tooltipEl;
        if (isCustomTooltip) {
            try {
                tooltipEl = verificationService.findBestElement(driver, tooltipSelector, Duration.ofMillis(waitTime));
                new WebDriverWait(driver, Duration.ofMillis(Math.max(waitTime, 500)))
                        .until(ExpectedConditions.visibilityOf(tooltipEl));
            } catch (Exception e) {
                throw new GlobalExceptionHandler.FlowExecutionException(
                        step.getStepOrder(), step.getName(), step.getActionType(),
                        "TOOLTIP verification failed",
                        "TOOLTIP verification failed: tooltip element not visible. Selector: " + tooltipSelector, e);
            }
        } else {
            try {
                tooltipEl = element != null
                        ? element
                        : verificationService.findBestElement(driver, tooltipSelector, Duration.ofMillis(waitTime));
            } catch (Exception e) {
                throw new GlobalExceptionHandler.FlowExecutionException(
                        step.getStepOrder(), step.getName(), step.getActionType(),
                        "TOOLTIP verification failed",
                        "TOOLTIP verification failed: element not found. Selector: " + tooltipSelector, e);
            }
        }

        if (tooltipEl == null) {
            throw new GlobalExceptionHandler.FlowExecutionException(
                    step.getStepOrder(), step.getName(), step.getActionType(),
                    "TOOLTIP verification failed",
                    "TOOLTIP verification failed: element is null. Selector: " + tooltipSelector, null);
        }

        String actualTooltip;
        if (isCustomTooltip) {
            actualTooltip = readElementText(tooltipEl);
            if (actualTooltip.isEmpty()) {
                actualTooltip = readTooltipAttribute(tooltipEl);
            }
        } else {
            actualTooltip = readTooltipAttribute(tooltipEl);
            if (actualTooltip.isEmpty()) {
                actualTooltip = readElementText(tooltipEl);
            }
        }

        String expectedTitle = expected != null ? expected.trim() : "";
        logger.info("TOOLTIP verification. Expected: [{}], Actual: [{}]", expectedTitle, actualTooltip);

        if (!actualTooltip.equals(expectedTitle)) {
            throw new GlobalExceptionHandler.FlowExecutionException(
                    step.getStepOrder(), step.getName(), step.getActionType(),
                    "TOOLTIP verification failed",
                    String.format("TOOLTIP verification failed: expected [%s] but found [%s]. Selector: %s",
                            expectedTitle, actualTooltip, tooltipSelector), null);
        }
        logger.info("TOOLTIP verification passed. Value: [{}]", actualTooltip);
    }

    private String extractTriggeringSelector(Object triggeringElement) {
        if (triggeringElement instanceof String s) {
            return s.trim();
        }
        if (triggeringElement instanceof Map<?, ?> map) {
            Object sel = map.get("selector");
            if (sel instanceof String s) {
                return s.trim();
            }
        }
        return null;
    }

    private String readElementText(WebElement el) {
        String txt = el.getText();
        if (txt == null || txt.trim().isEmpty()) {
            txt = el.getAttribute("innerText");
        }
        if (txt == null || txt.trim().isEmpty()) {
            txt = el.getAttribute("textContent");
        }
        return txt != null ? txt.trim() : "";
    }

    private String readTooltipAttribute(WebElement el) {
        String[] tooltipAttrs = {"title", "data-original-title", "data-bs-original-title", "data-tooltip", "aria-label"};
        String found = findFirstNonEmptyAttribute(el, tooltipAttrs);
        if (!found.isEmpty()) {
            return found;
        }
        try {
            WebElement parent = el.findElement(By.xpath(".."));
            if (parent != null) {
                return findFirstNonEmptyAttribute(parent, tooltipAttrs);
            }
        } catch (Exception ignored) {
            // ignore if parent doesn't exist
        }
        return "";
    }

    private String findFirstNonEmptyAttribute(WebElement el, String[] attrs) {
        for (String attr : attrs) {
            String val = el.getAttribute(attr);
            if (val != null && !val.trim().isEmpty()) {
                return val.trim();
            }
        }
        return "";
    }
}

