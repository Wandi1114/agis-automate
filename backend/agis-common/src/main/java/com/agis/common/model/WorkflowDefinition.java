package com.agis.common.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Root of a workflow definition document. Deserialized from workflow.definition (JSONB).
 * {@code variables} declares user-defined variables with their initial values; they are
 * readable as {@code {{vars.<name>}}} and mutable via {@code control.setVariable} steps.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WorkflowDefinition {

    private String name;
    private TriggerDefinition trigger;
    private Map<String, JsonNode> variables;
    private List<StepDefinition> steps;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public TriggerDefinition getTrigger() { return trigger; }
    public void setTrigger(TriggerDefinition trigger) { this.trigger = trigger; }
    public Map<String, JsonNode> getVariables() { return variables; }
    public void setVariables(Map<String, JsonNode> variables) { this.variables = variables; }
    public List<StepDefinition> getSteps() { return steps; }
    public void setSteps(List<StepDefinition> steps) { this.steps = steps; }
}
