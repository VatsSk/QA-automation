package com.testingautomation.testautomation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.testingautomation.testautomation.entities.component.Component;
import com.testingautomation.testautomation.entities.component.FlowInfo;
import com.testingautomation.testautomation.entities.component.FlowItem;
import com.testingautomation.testautomation.entities.flow.Flow;
import com.testingautomation.testautomation.entities.flow.FlowStep;
import com.testingautomation.testautomation.entities.flow.FlowVariableDefinition;
import com.testingautomation.testautomation.enums.flow.FlowItemType;
import com.testingautomation.testautomation.enums.flow.VariableCharset;
import com.testingautomation.testautomation.enums.flow.VariableType;
import com.testingautomation.testautomation.globalException.GlobalExceptionHandler;
import com.testingautomation.testautomation.repositories.flowRepos.ComponentModuleRepository;
import com.testingautomation.testautomation.repositories.flowRepos.ComponentRepository;
import com.testingautomation.testautomation.repositories.flowRepos.FlowInfoRepository;
import com.testingautomation.testautomation.repositories.flowRepos.FlowRepository;
import com.testingautomation.testautomation.services.componentService.ComponentService;
import com.testingautomation.testautomation.services.flowService.ComponentFlowExecutionService;
import com.testingautomation.testautomation.services.flowService.FlowService;
import com.testingautomation.testautomation.services.flowService.FlowVariableService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ComponentVariablePersistenceTest {

    @Mock
    private ComponentModuleRepository componentModuleRepository;

    @Mock
    private ComponentRepository componentRepository;

    @Mock
    private FlowInfoRepository flowInfoRepository;

    @Mock
    private FlowRepository flowRepository;

    @Mock
    private ComponentFlowExecutionService mockComponentFlowExecutionService;

    @Spy
    private FlowVariableService flowVariableService = new FlowVariableService();

    @InjectMocks
    private ComponentService componentService;

    @InjectMocks
    private ComponentFlowExecutionService componentFlowExecutionService;

    @InjectMocks
    private FlowService flowService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private FlowVariableDefinition stringVar(String prefix) {
        return new FlowVariableDefinition(VariableType.STRING, 8, VariableCharset.ALPHANUMERIC, prefix, null);
    }

    @BeforeEach
    void setUp() {
        lenient().when(flowRepository.save(any(Flow.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(flowInfoRepository.save(any(FlowInfo.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(componentRepository.save(any(Component.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("Component and FlowInfo deserialize variables from JSON")
    void jsonDeserialization_preservesVariablesOnComponentAndFlowInfo() throws Exception {
        String json = """
                {
                  "name": "Login",
                  "variables": {
                    "userEmail": {
                      "type": "STRING",
                      "length": 6,
                      "charset": "ALPHANUMERIC",
                      "prefix": "user_",
                      "suffix": "@test.com"
                    }
                  }
                }
                """;

        Component comp = objectMapper.readValue(json, Component.class);
        FlowInfo flowInfo = objectMapper.readValue(json, FlowInfo.class);

        assertEquals(1, comp.getVariables().size());
        assertEquals("user_", comp.getVariables().get("userEmail").getPrefix());
        assertEquals(1, flowInfo.getVariables().size());
        assertEquals("@test.com", flowInfo.getVariables().get("userEmail").getSuffix());
    }

    @Test
    @DisplayName("createComponent validates and persists variables; invalid variable throws BadRequestException")
    void createComponent_validatesAndPersistsVariables() {
        Component comp = new Component();
        comp.setName("Signup");
        comp.setVariables(Map.of("username", stringVar("usr_")));

        Component saved = componentService.createComponent(comp);
        assertEquals(1, saved.getVariables().size());
        assertTrue(saved.getVariables().containsKey("username"));

        Component invalid = new Component();
        invalid.setName("Bad");
        invalid.setVariables(Map.of("1bad", stringVar(null)));
        assertThrows(GlobalExceptionHandler.BadRequestException.class, () -> componentService.createComponent(invalid));
    }

    @Test
    @DisplayName("updateComponent persists updated variables and preserves existing when incoming is null")
    void updateComponent_persistsAndPreservesVariables() {
        Component existing = new Component();
        existing.setId("comp-1");
        existing.setName("Signup");
        existing.setVariables(new HashMap<>(Map.of("existingVar", stringVar("ex_"))));

        when(componentRepository.findById("comp-1")).thenReturn(Optional.of(existing));
        when(flowInfoRepository.findAll()).thenReturn(List.of());

        Component nullVarsUpdate = new Component();
        nullVarsUpdate.setName("Signup");
        nullVarsUpdate.setVariables(null);
        Component preserved = componentService.updateComponent("comp-1", nullVarsUpdate);
        assertTrue(preserved.getVariables().containsKey("existingVar"));

        Component newVarsUpdate = new Component();
        newVarsUpdate.setName("Signup");
        newVarsUpdate.setVariables(Map.of("newVar", stringVar("new_")));
        Component updated = componentService.updateComponent("comp-1", newVarsUpdate);
        assertEquals(1, updated.getVariables().size());
        assertTrue(updated.getVariables().containsKey("newVar"));
    }

    @Test
    @DisplayName("saveFlowInfo validates and persists variables on FlowInfo")
    void saveFlowInfo_persistsVariables() {
        FlowInfo existing = new FlowInfo();
        existing.setId("fi-1");
        existing.setVariables(new HashMap<>(Map.of("oldVar", stringVar("old_"))));
        when(flowInfoRepository.findById("fi-1")).thenReturn(Optional.of(existing));

        FlowInfo incoming = new FlowInfo();
        incoming.setName("Checkout Flow");
        incoming.setVariables(Map.of("orderCode", stringVar("ORD_")));

        FlowInfo saved = componentService.saveFlowInfo("fi-1", incoming);
        assertEquals(1, saved.getVariables().size());
        assertTrue(saved.getVariables().containsKey("orderCode"));
        verify(mockComponentFlowExecutionService).materializeFlow(saved);
    }

    @Test
    @DisplayName("materializeFlow merges Component and FlowInfo variables with FlowInfo overriding case-insensitively")
    void materializeFlow_mergesComponentAndFlowInfoVariables() {
        Component comp = new Component();
        comp.setId("comp-1");
        comp.setName("Auth");
        comp.setSteps(List.of(new FlowStep()));
        comp.setVariables(Map.of(
                "CompOnly", stringVar("comp_"),
                "SharedVar", stringVar("fromComp_")
        ));
        when(componentRepository.findById("comp-1")).thenReturn(Optional.of(comp));
        when(flowRepository.findById("fi-1")).thenReturn(Optional.empty());

        FlowItem item = new FlowItem();
        item.setOrder(1);
        item.setType(FlowItemType.COMPONENT);
        item.setComponentId("comp-1");

        FlowInfo flowInfo = new FlowInfo();
        flowInfo.setId("fi-1");
        flowInfo.setName("Component Flow");
        flowInfo.setFlowItems(new ArrayList<>(List.of(item)));
        flowInfo.setVariables(Map.of(
                "sharedvar", stringVar("fromFlow_"),
                "FlowOnly", stringVar("flow_")
        ));

        Flow materialized = componentFlowExecutionService.materializeFlow(flowInfo);

        assertEquals(3, materialized.getVariables().size());
        assertEquals("comp_", materialized.getVariables().get("CompOnly").getPrefix());
        assertEquals("fromFlow_", materialized.getVariables().get("sharedvar").getPrefix());
        assertFalse(materialized.getVariables().containsKey("SharedVar"));
        assertEquals("flow_", materialized.getVariables().get("FlowOnly").getPrefix());
    }

    @Test
    @DisplayName("saveFlow syncs variables to FlowInfo for component flows")
    void saveFlow_syncsVariablesToFlowInfo() {
        FlowInfo existingInfo = new FlowInfo();
        existingInfo.setId("fi-1");
        existingInfo.setFlowItems(new ArrayList<>());

        Flow existingFlow = new Flow();
        existingFlow.setId("fi-1");
        existingFlow.setPartComp(true);

        when(flowRepository.findById("fi-1")).thenReturn(Optional.of(existingFlow));
        when(flowInfoRepository.findById("fi-1")).thenReturn(Optional.of(existingInfo));

        Flow updatedFlow = new Flow();
        updatedFlow.setId("fi-1");
        updatedFlow.setPartComp(true);
        updatedFlow.setVariables(Map.of("syncedVar", stringVar("sync_")));

        flowService.saveFlow(updatedFlow);

        ArgumentCaptor<FlowInfo> infoCaptor = ArgumentCaptor.forClass(FlowInfo.class);
        verify(flowInfoRepository).save(infoCaptor.capture());
        assertTrue(infoCaptor.getValue().getVariables().containsKey("syncedVar"));
    }

    @Test
    @DisplayName("cloneFlow copies variables for component flows")
    void cloneFlow_copiesVariablesForComponentFlow() {
        Flow original = new Flow();
        original.setId("fi-1");
        original.setName("Comp Flow");
        original.setPartComp(true);

        FlowInfo originalInfo = new FlowInfo();
        originalInfo.setId("fi-1");
        originalInfo.setVariables(Map.of("clonedVar", stringVar("cln_")));

        Flow materializedClone = new Flow();
        materializedClone.setId("fi-2");
        materializedClone.setPartComp(true);
        materializedClone.setVariables(Map.of("clonedVar", stringVar("cln_")));

        when(flowRepository.findById("fi-1")).thenReturn(Optional.of(original));
        when(flowInfoRepository.findById("fi-1")).thenReturn(Optional.of(originalInfo));
        when(flowInfoRepository.save(any(FlowInfo.class))).thenAnswer(inv -> {
            FlowInfo fi = inv.getArgument(0);
            if (fi.getId() == null) {
                fi.setId("fi-2");
            }
            return fi;
        });
        when(mockComponentFlowExecutionService.materializeFlow(any(FlowInfo.class))).thenReturn(materializedClone);

        Flow cloned = flowService.cloneFlow("fi-1");

        ArgumentCaptor<FlowInfo> savedInfoCaptor = ArgumentCaptor.forClass(FlowInfo.class);
        verify(mockComponentFlowExecutionService).materializeFlow(savedInfoCaptor.capture());
        assertTrue(savedInfoCaptor.getValue().getVariables().containsKey("clonedVar"));
        assertTrue(cloned.getVariables().containsKey("clonedVar"));
    }
}
