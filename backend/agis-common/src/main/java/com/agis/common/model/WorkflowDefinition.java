package com.agis.common.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Root of a workflow definition document. Deserialized from workflow.definition (JSONB).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WorkflowDefinition {

    private String name;
    private TriggerDefinition trigger;
    private List<StepDefinition> steps;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public TriggerDefinition getTrigger() { return trigger; }
    public void setTrigger(TriggerDefinition trigger) { this.trigger = trigger; }
    public List<StepDefinition> getSteps() { return steps; }
    public void setSteps(List<StepDefinition> steps) { this.steps = steps; }
}
