package com.testingautomation.testautomation.entities.component;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.testingautomation.testautomation.entities.baseEntity.BaseEntity;
import com.testingautomation.testautomation.entities.flow.FlowVariableDefinition;
import com.testingautomation.testautomation.entities.flow.FlowVariablesDeserializer;
import lombok.ToString;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
@Document(collection = "flow_info")
@ToString
@CompoundIndexes({
    @CompoundIndex(name = "project_module_idx", def = "{'projectId': 1, 'moduleId': 1}")
})
public class FlowInfo extends BaseEntity {
    private String name;
    private String description;
    
    private String projectId;
    private String moduleId;
    
    @Indexed
    private String flowId;
    
    private Boolean containsComp = false;

    private Boolean isDebugEnabled = false;
    
    private List<FlowItem> flowItems = new ArrayList<>();

    @JsonDeserialize(using = FlowVariablesDeserializer.class)
    private Map<String, FlowVariableDefinition> variables = new HashMap<>();
}
