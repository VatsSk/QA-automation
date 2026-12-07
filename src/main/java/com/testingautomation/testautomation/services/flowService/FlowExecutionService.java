package com.testingautomation.testautomation.services.flowService;

import com.testingautomation.testautomation.dto.FlowExecutionContext;
import com.testingautomation.testautomation.dto.FlowStepEvent;
import com.testingautomation.testautomation.entities.flow.Flow;
import com.testingautomation.testautomation.entities.flow.FlowStep;
import com.testingautomation.testautomation.enums.flow.ActionType;
import com.testingautomation.testautomation.enums.flow.ExecutionStatus;
import com.testingautomation.testautomation.enums.flow.VerificationType;
import com.testingautomation.testautomation.globalException.GlobalExceptionHandler;
import com.testingautomation.testautomation.services.VerificationService;
import com.testingautomation.testautomation.services.screenShotsService.ScreenshotService;
import com.testingautomation.testautomation.utils.TextExtractor;
import org.openqa.selenium.By;
import org.openqa.selenium.InvalidSelectorException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;

@Service
public class FlowExecutionService {

    private static final Logger logger = LoggerFactory.getLogger(FlowExecutionService.class);

    @Autowired
    private ActionHandlerService actionHandlerService;

    @Autowired
    private FlowVariableService flowVariableService;

    @Autowired
    private com.testingautomation.testautomation.repositories.flowRepos.FlowRepository flowRepository;

    @Autowired
    private ScreenshotService screenshotService;

    @Autowired
    private WebDriverRegistry webDriverRegistry;

    @Autowired
    private VerificationService verificationService;

    @Autowired
    private FlowSseService flowSseService;

    public void executeStep(com.testingautomation.testautomation.dto.FlowExecutionContext context, FlowStep step, Flow flow) {
        WebDriver driver = context.getDriver();
        // Backward compatibility for old flows (version < 2) that relied on hardcoded delays
        logger.info("Running flow for version {}", flow.getVersion());
        if (flow.getVersion() == null) {
            logger.info("Running flow for version inside if block {}", flow.getVersion());
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new GlobalExceptionHandler.FlowExecutionException(step.getStepOrder(), step.getName(), step.getActionType(), "Interrupted", "Flow execution interrupted during legacy step wait", e);
            }
        }
        String stepTabRef = step.getTabRef();
        ActionType initialActionType = step.getActionType();

        // ── Variable resolution ─────────────────────────────────────────────────────
        // Validate variable references and build an execution copy of the step.
        // Selector/locator fields are intentionally excluded.
        // The original step object is NOT modified so saved flow definitions remain unchanged.
        Map<String, String> runtimeVars = context.getRuntimeVariables();
//        if (runtimeVars != null && !runtimeVars.isEmpty() && flow.getVariables() != null) {
//            flowVariableService.validateStepReferences(
//                    Arrays.asList(step.getValue(), step.getExpectedValue(),
//                            step.getUrl(), step.getMessage()),
//                    flow.getVariables(), step.getName(), step.getStepOrder(), flow.getId()
//            );
//        }
        FlowStep stepToExecute = copyForExecution(step, runtimeVars);

        if (stepTabRef != null && !stepTabRef.equals(context.getCurrentTabRef()) &&
            initialActionType != ActionType.SWITCH_TO_NEW_TAB &&
            initialActionType != ActionType.SWITCH_TO_PARENT_TAB &&
            initialActionType != ActionType.CLOSE_TAB &&
            initialActionType != ActionType.TAB_LOAD_TIMEOUT &&
            initialActionType != ActionType.SWITCH_TAB) {
            switchToTab(context, stepTabRef, step, flow);
        }

        ActionType actionType = step.getActionType();
        if (actionType == null) {
            logger.warn("ActionType is null for step [{}]", step.getName());
            step.setExecutionStatus(ExecutionStatus.FAILED);
            step.setExecutionMessage("ActionType is null");
            return;
        }

        if (actionType == ActionType.INFO) {
            logger.info("Skipping INFO step [{}] during execution", step.getName());
            return;
        }

        logger.info("Executing step [{}] of ActionType [{}] with Locator [{}]", step.getName(), actionType, step.getSelector());
        step.setExecutionStartedAt(Instant.now());
        step.setExecutionStatus(ExecutionStatus.RUNNING);
        sendStepEvent(flowSseService::sendStepStarted, flow, step);

        int retries = step.getRetryCount() != null ? step.getRetryCount() : 1;
        int attempts = 0;
        boolean success = false;
        String color = resolveStepColor(actionType);

        int waitTime = Boolean.TRUE.equals(step.getOverrideWait()) && step.getWait() != null
                ? step.getWait()
                : (flow.getDefaultWait() != null ? flow.getDefaultWait() : 5000);

        WebDriverWait wait = new WebDriverWait(driver, Duration.ofMillis(waitTime));

        while (attempts <= retries && !success) {
            attempts++;
            WebElement element = null;
            try {
                element = resolveElement(driver, wait, stepToExecute, actionType, waitTime);

                boolean takePreScreenshot = (actionType == ActionType.CLICK || actionType == ActionType.VERIFY || actionType == ActionType.SELECT);
                if (takePreScreenshot) {
                    takeScreenshotIfRequired(driver, element, step, flow, attempts, color);
                }

                dispatchAction(driver, context, element, stepToExecute, actionType, waitTime, flow);

                success = true;
                step.setExecutionStatus(ExecutionStatus.PASSED);
                step.setExecutionMessage("Success");
                if (!takePreScreenshot) {
                    takeScreenshotIfRequired(driver, element, step, flow, attempts, color);
                }
                sendStepEvent(flowSseService::sendStepUpdated, flow, step);

            } catch (GlobalExceptionHandler.FlowExecutionException ex) {
                takeScreenshotIfRequired(driver, element, step, flow, attempts, "red");
                if (attempts > retries) {
                    markStepFailed(flow, step, ex.getUserMessage(), ex.getMessage(), attempts);
                    if (!Boolean.TRUE.equals(step.getContinueOnFailure())) {
                        if (pauseIfDebugEnabled(flow, step, context, "Execution paused due to error: " + ex.getMessage())) return;
                        logger.info("flowExecutionException {}", ex.getMessage());
                        throw ex;
                    }
                } else {
                    logger.warn("Step [{}] failed, retrying... Attempt {}/{}", step.getName(), attempts, retries);
                }

            } catch (Exception e) {
                takeScreenshotIfRequired(driver, element, step, flow, attempts, "red");
                if (attempts > retries) {
                    markStepFailed(flow, step, "Unexpected error", e.getMessage(), attempts);
                    if (!Boolean.TRUE.equals(step.getContinueOnFailure())) {
                        if (pauseIfDebugEnabled(flow, step, context, "Execution paused due to unexpected error: " + e.getMessage())) return;
                        logger.info("changing exception into flowExecutionException");
                        throw new GlobalExceptionHandler.FlowExecutionException(
                                step.getStepOrder(), step.getName(), actionType,
                                "Step failed after " + attempts + " attempts. Error: " + e.getMessage(),
                                "Execution failed for step", e);
                    }
                } else {
                    logger.warn("Step [{}] failed, retrying... Attempt {}/{}", step.getName(), attempts, retries);
                }
            }
        }

        step.setExecutionCompletedAt(Instant.now());
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    /**
     * Creates a transient execution copy of a FlowStep with data-bearing fields and dynamic locators resolved.
     * The original step remains untouched so MongoDB does not persist generated values.
     * Standard CSS ID selectors are preserved safely by resolveLocator.
     */
    private FlowStep copyForExecution(FlowStep original, Map<String, String> runtimeVars) {
        FlowStep copy = new FlowStep();
        copy.setId(original.getId());
        copy.setStepOrder(original.getStepOrder());
        copy.setName(original.getName());
        copy.setDescription(original.getDescription());
        copy.setActionType(original.getActionType());
        copy.setVerificationType(original.getVerificationType());
        copy.setAttribute(original.getAttribute());
        copy.setTextSource(original.getTextSource());
        copy.setOverrideWait(original.getOverrideWait());
        copy.setWait(original.getWait());
        copy.setRetryCount(original.getRetryCount());
        copy.setContinueOnFailure(original.getContinueOnFailure());
        copy.setCaptureScreenshot(original.getCaptureScreenshot());
        copy.setIsComp(original.getIsComp());
        copy.setTabRef(original.getTabRef());
        copy.setSourceTabRef(original.getSourceTabRef());
        copy.setFromTabRef(original.getFromTabRef());
        copy.setToTabRef(original.getToTabRef());
        copy.setPageReadyTimeoutMs(original.getPageReadyTimeoutMs());

        // Resolve data-bearing fields and dynamic locators
        if (runtimeVars != null && !runtimeVars.isEmpty()) {
            copy.setSelector(flowVariableService.resolveLocator(original.getSelector(), runtimeVars));
            if (original.getTriggeringElement() instanceof String triggerStr) {
                copy.setTriggeringElement(flowVariableService.resolveLocator(triggerStr, runtimeVars));
            } else {
                copy.setTriggeringElement(original.getTriggeringElement());
            }
            copy.setValue(flowVariableService.resolveValue(original.getValue(), runtimeVars));
            copy.setExpectedValue(flowVariableService.resolveValue(original.getExpectedValue(), runtimeVars));
            copy.setUrl(flowVariableService.resolveValue(original.getUrl(), runtimeVars));
            copy.setMessage(flowVariableService.resolveValue(original.getMessage(), runtimeVars));
        } else {
            copy.setSelector(original.getSelector());
            copy.setTriggeringElement(original.getTriggeringElement());
            copy.setValue(original.getValue());
            copy.setExpectedValue(original.getExpectedValue());
            copy.setUrl(original.getUrl());
            copy.setMessage(original.getMessage());
        }
        return copy;
    }

    /**
     * Resolves the screenshot highlight color based on the action type.
     */
    private String resolveStepColor(ActionType actionType) {
        if (actionType == ActionType.VERIFY) return "#e6b800";
        if (actionType == ActionType.HOVER) return "purple";
        return "green";
    }

    /**
     * Finds the WebElement needed by the step, or returns null for action types
     * that do not require one (NAVIGATE, WAIT, etc.).
     */
    private WebElement resolveElement(WebDriver driver, WebDriverWait wait, FlowStep step,
                                      ActionType actionType, int waitTime) {
        if (actionType == ActionType.VERIFY) {
            // For NOT_VISIBLE and NOT_EXISTS, a missing element is the expected/correct outcome.
            // Return null immediately so the handler can evaluate and PASS the step.
            VerificationType vType = step.getVerificationType();
            if (vType == VerificationType.TOOLTIP && hasTriggeringElement(step)) {
                // Defer locating the tooltip element until after hovering triggeringElement.
                return null;
            }
            try {
                return verificationService.findBestElement(driver, step.getSelector(), Duration.ofMillis(waitTime));
            } catch (Exception ex) {
                if (vType == VerificationType.NOT_VISIBLE || vType == VerificationType.NOT_EXISTS) {
                    logger.info("[resolveElement] Element not found for '{}' verification type '{}' - returning null (expected outcome).",
                            step.getSelector(), vType);
                    return null;
                }
                throw new GlobalExceptionHandler.FlowExecutionException(
                        step.getStepOrder(), step.getName(), actionType,
                        "Unable to find element in Verify",
                        "Unable to find element with " + step.getSelector(), ex);
            }
        }

        if (actionType != ActionType.NAVIGATE && actionType != ActionType.WAIT && actionType != ActionType.SCROLL
            && actionType != ActionType.SWITCH_TO_NEW_TAB && actionType != ActionType.SWITCH_TO_PARENT_TAB
            && actionType != ActionType.CLOSE_TAB && actionType != ActionType.TAB_LOAD_TIMEOUT
            && actionType != ActionType.SWITCH_TAB) {
            if (step.getSelector() != null && !step.getSelector().trim().isEmpty()) {
                try {
                    return wait.until(ExpectedConditions.presenceOfElementLocated(TextExtractor.resolveLocator(step.getSelector())));
                } catch (Exception ex) {
                    throw new GlobalExceptionHandler.FlowExecutionException(
                            step.getStepOrder(), step.getName(), actionType,
                            "Locator is empty but action type requires an element",
                            "unable to find element using locator " + step.getSelector(), null);
                }
            }
        }

        if (actionType == ActionType.SCROLL && step.getSelector() != null && !step.getSelector().trim().isEmpty()) {
            return wait.until(ExpectedConditions.presenceOfElementLocated(By.cssSelector(step.getSelector())));
        }

        return null;
    }

    private boolean hasTriggeringElement(FlowStep step) {
        Object trigger = step.getTriggeringElement();
        if (trigger instanceof String s) {
            return !s.trim().isEmpty();
        }
        if (trigger instanceof Map<?, ?> m) {
            Object sel = m.get("selector");
            return sel instanceof String s && !s.trim().isEmpty();
        }
        return false;
    }

    /**
     * Dispatches the action to the appropriate handler based on the action type.
     */
    private void dispatchAction(WebDriver driver, FlowExecutionContext context, WebElement element, FlowStep step,
                                ActionType actionType, int waitTime, Flow flow) {
        switch (actionType) {
            case NAVIGATE: actionHandlerService.handleNavigate(driver, step); break;
            case WAIT: actionHandlerService.handleWait(step); break;
            case TYPE: actionHandlerService.handleType(driver, element, step); break;
            case CLICK: actionHandlerService.handleClick(driver, element, step); break;
            case CHECKBOX: actionHandlerService.handleCheckbox(element, step); break;
            case RADIO: actionHandlerService.handleRadio(element, step); break;
            case SELECT: actionHandlerService.handleSelect(element, step); break;
            case DATE: actionHandlerService.handleDate(element, step); break;
            case FILE_UPLOAD: actionHandlerService.handleFileUpload(element, step); break;
            case HOVER: actionHandlerService.handleHover(driver, element, step); break;
            case SCROLL: actionHandlerService.handleScroll(driver, element, step); break;
            case PRESS_KEY: actionHandlerService.handlePressKey(element, step); break;
            case DRAG_DROP: actionHandlerService.handleDragDrop(driver, element, step); break;
            case URL_CHANGE: actionHandlerService.handleUrlChange(step, flow); break;
            case VERIFY: actionHandlerService.handleVerify(driver, element, step, waitTime); break;
            case SWITCH_TO_NEW_TAB: actionHandlerService.handleSwitchToNewTab(driver, step, context); break;
            case SWITCH_TO_PARENT_TAB: actionHandlerService.handleSwitchToParentTab(driver, step, context); break;
            case CLOSE_TAB: actionHandlerService.handleCloseTab(driver, step, context); break;
            case TAB_LOAD_TIMEOUT: actionHandlerService.handleTabLoadTimeout(step); break;
            case SWITCH_TAB: actionHandlerService.handleSwitchTab(driver, step, context); break;
            default: logger.info("ActionType [{}] is not yet fully integrated.", actionType);
        }
    }

    /**
     * Marks a step as FAILED, logs the error, and sends an SSE failed event.
     */
    private void markStepFailed(Flow flow, FlowStep step, String userMessage, String logMessage, int attempts) {
        step.setExecutionStatus(ExecutionStatus.FAILED);
        step.setExecutionMessage(userMessage);
        step.setExecutionCompletedAt(Instant.now());
        logger.error("Step [{}] failed after {} attempts. Error: {}", step.getName(), attempts, logMessage);
        sendStepEvent(flowSseService::sendStepFailed, flow, step);
    }

    /**
     * If debug mode is enabled, transitions the step to PAUSED, saves the WebDriver
     * session, and returns true so the caller can return early.
     * Returns false if debug mode is off (normal failure path).
     */
    private boolean pauseIfDebugEnabled(Flow flow, FlowStep step, FlowExecutionContext context, String pauseMessage) {
        if (!Boolean.TRUE.equals(flow.getIsDebugEnabled())) return false;
        step.setExecutionStatus(ExecutionStatus.PAUSED);
        step.setExecutionMessage(pauseMessage);
        sendStepEvent(flowSseService::sendStepFailed, flow, step);
        webDriverRegistry.registerContext(flow.getId(), context);
        return true;
    }

    /**
     * Sends an SSE step event using the given sender function.
     * Centralises creation of FlowStepEvent so it is never duplicated.
     */
    private void sendStepEvent(java.util.function.BiConsumer<String, FlowStepEvent> sender, Flow flow, FlowStep step) {
        sender.accept(flow.getId(), new FlowStepEvent(
                flow.getId(), step.getId(), step.getStepOrder(),
                step.getExecutionStatus(), step.getExecutionMessage(), null
        ));
    }

    private void switchToTab(com.testingautomation.testautomation.dto.FlowExecutionContext context, String tabRef, FlowStep step, Flow flow) {
        String handle = context.getTabRefToHandle().get(tabRef);
        if (handle == null) {
            throw new GlobalExceptionHandler.FlowExecutionException(
                    step.getStepOrder(),
                    step.getName(),
                    step.getActionType(),
                    "Target tab not found: " + tabRef,
                    "Target tab not found",
                    null
            );
        }
        context.getDriver().switchTo().window(handle);
        context.setCurrentTabRef(tabRef);
        flowSseService.sendTabSwitched(flow.getId(), step, tabRef);
    }

    private void takeScreenshotIfRequired(WebDriver driver, FlowStep step, Flow flow, int attempt) {
        if (Boolean.TRUE.equals(step.getCaptureScreenshot())) {
            try {
                String stepId = "" + step.getStepOrder();
                screenshotService.takeScreenshot(driver, stepId, stepId + "_" + attempt + "_screenshot", flow.getFlowBasePath());
            } catch (Exception e) {
                logger.error("Failed to capture screenshot for step [{}]", step.getName(), e);
            }
        }
    }

    private void takeScreenshotIfRequired(WebDriver driver, WebElement element, FlowStep step, Flow flow, int attempt, String color) {
        if (Boolean.TRUE.equals(step.getCaptureScreenshot())) {
            try {
                String stepId = "" + step.getStepOrder();
                screenshotService.takeScreenshot(driver, element, stepId, stepId + "_" + attempt + "_screenshot", flow.getFlowBasePath(), color);
            } catch (Exception e) {
                logger.error("Failed to capture screenshot for step [{}]", step.getName(), e);
            }
        }
    }
}
