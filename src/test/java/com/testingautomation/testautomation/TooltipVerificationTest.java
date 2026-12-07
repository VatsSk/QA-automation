package com.testingautomation.testautomation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.testingautomation.testautomation.entities.flow.FlowStep;
import com.testingautomation.testautomation.enums.flow.ActionType;
import com.testingautomation.testautomation.enums.flow.VerificationType;
import com.testingautomation.testautomation.globalException.GlobalExceptionHandler;
import com.testingautomation.testautomation.services.VerificationService;
import com.testingautomation.testautomation.services.flowService.ActionHandlerService;
import com.testingautomation.testautomation.services.flowService.FlowSseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Interactive;
import org.openqa.selenium.interactions.Sequence;

import java.time.Duration;
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class TooltipVerificationTest {

    private VerificationService verificationService;
    private FlowSseService flowSseService;
    private ActionHandlerService actionHandlerService;

    interface InteractiveWebDriver extends WebDriver, JavascriptExecutor, Interactive {}

    @BeforeEach
    void setUp() {
        verificationService = mock(VerificationService.class);
        flowSseService = mock(FlowSseService.class);
        actionHandlerService = new ActionHandlerService(verificationService, flowSseService);
    }

    @Test
    void customTooltip_hoversTriggeringElementAndReadsVisibleTooltipText() {
        InteractiveWebDriver driver = mock(InteractiveWebDriver.class);
        WebElement triggerEl = mock(WebElement.class);
        WebElement tooltipEl = mock(WebElement.class);

        when(verificationService.findBestElement(eq(driver), eq("#add-form-info-icon"), any(Duration.class)))
                .thenReturn(triggerEl);
        when(verificationService.findBestElement(eq(driver), eq("#add-form-info-msg"), any(Duration.class)))
                .thenReturn(tooltipEl);
        when(tooltipEl.isDisplayed()).thenReturn(true);
        when(tooltipEl.getText()).thenReturn("  Field executives on this team have access to all forms...  ");

        FlowStep step = new FlowStep();
        step.setStepOrder(1);
        step.setName("Verify Tooltip");
        step.setActionType(ActionType.VERIFY);
        step.setVerificationType(VerificationType.TOOLTIP);
        step.setSelector("#add-form-info-msg");
        step.setTriggeringElement("#add-form-info-icon");
        step.setExpectedValue("Field executives on this team have access to all forms...");

        assertDoesNotThrow(() -> actionHandlerService.handleVerify(driver, null, step, 3000));

        verify(driver, atLeastOnce()).perform(any(Collection.class));
        verify(verificationService).findBestElement(eq(driver), eq("#add-form-info-icon"), any(Duration.class));
        verify(verificationService).findBestElement(eq(driver), eq("#add-form-info-msg"), any(Duration.class));
    }

    @Test
    void customTooltip_throwsWhenTextDoesNotMatchExpectedValue() {
        InteractiveWebDriver driver = mock(InteractiveWebDriver.class);
        WebElement triggerEl = mock(WebElement.class);
        WebElement tooltipEl = mock(WebElement.class);

        when(verificationService.findBestElement(eq(driver), eq("#info-icon"), any(Duration.class)))
                .thenReturn(triggerEl);
        when(verificationService.findBestElement(eq(driver), eq("#info-msg"), any(Duration.class)))
                .thenReturn(tooltipEl);
        when(tooltipEl.isDisplayed()).thenReturn(true);
        when(tooltipEl.getText()).thenReturn("Actual tooltip text");

        FlowStep step = new FlowStep();
        step.setStepOrder(2);
        step.setName("Verify Tooltip Mismatch");
        step.setActionType(ActionType.VERIFY);
        step.setVerificationType(VerificationType.TOOLTIP);
        step.setSelector("#info-msg");
        step.setTriggeringElement("#info-icon");
        step.setExpectedValue("Expected tooltip text");

        GlobalExceptionHandler.FlowExecutionException ex = assertThrows(
                GlobalExceptionHandler.FlowExecutionException.class,
                () -> actionHandlerService.handleVerify(driver, null, step, 3000)
        );
        assertTrue(ex.getMessage().contains("Expected tooltip text"));
        assertTrue(ex.getMessage().contains("Actual tooltip text"));
    }

    @Test
    void nativeTooltipFallback_readsDataBsOriginalTitleWhenNoTriggeringElement() {
        InteractiveWebDriver driver = mock(InteractiveWebDriver.class);
        WebElement targetEl = mock(WebElement.class);

        when(targetEl.getAttribute("title")).thenReturn("");
        when(targetEl.getAttribute("data-original-title")).thenReturn(null);
        when(targetEl.getAttribute("data-bs-original-title")).thenReturn("Bootstrap 5 tooltip");

        FlowStep step = new FlowStep();
        step.setStepOrder(3);
        step.setName("Verify Native Tooltip");
        step.setActionType(ActionType.VERIFY);
        step.setVerificationType(VerificationType.TOOLTIP);
        step.setSelector("#btn-help");
        step.setExpectedValue("Bootstrap 5 tooltip");

        assertDoesNotThrow(() -> actionHandlerService.handleVerify(driver, targetEl, step, 3000));
        verify(driver, never()).perform(any(Collection.class));
    }

    @Test
    void flowStep_persistsAndSerializesTriggeringElement() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String json = """
                {
                  "actionType": "VERIFY",
                  "verificationType": "TOOLTIP",
                  "selector": "#add-form-info-msg",
                  "triggeringElement": "#add-form-info-icon",
                  "expectedValue": "Hello tooltip",
                  "textSource": "text"
                }
                """;

        FlowStep step = mapper.readValue(json, FlowStep.class);
        assertEquals(ActionType.VERIFY, step.getActionType());
        assertEquals(VerificationType.TOOLTIP, step.getVerificationType());
        assertEquals("#add-form-info-icon", step.getTriggeringElement());

        String serialized = mapper.writeValueAsString(step);
        assertTrue(serialized.contains("\"triggeringElement\":\"#add-form-info-icon\""));
    }
}
