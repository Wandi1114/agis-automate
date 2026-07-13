package com.agis.common.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/**
 * A single workflow step. Connector steps carry {@code inputs} (and optionally a
 * {@code connection} name); control steps carry {@code condition}/{@code then}/{@code else}
 * (control.if) or {@code items}/{@code steps} (control.foreach).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class StepDefinition {

    public static final String TYPE_IF = "control.if";
    public static final String TYPE_FOREACH = "control.foreach";
    public static final String TYPE_SET_VARIABLE = "control.setVariable";

    private String id;
    private String type;
    private JsonNode inputs;
    private String connection;

    // control.if
    private String condition;
    private List<StepDefinition> then;
    @JsonProperty("else")
    private List<StepDefinition> elseSteps;

    // control.foreach
    private String items;
    private List<StepDefinition> steps;

    public boolean isControlStep() {
        return TYPE_IF.equals(type) || TYPE_FOREACH.equals(type) || TYPE_SET_VARIABLE.equals(type);
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public JsonNode getInputs() { return inputs; }
    public void setInputs(JsonNode inputs) { this.inputs = inputs; }
    public String getConnection() { return connection; }
    public void setConnection(String connection) { this.connection = connection; }
    public String getCondition() { return condition; }
    public void setCondition(String condition) { this.condition = condition; }
    public List<StepDefinition> getThen() { return then; }
    public void setThen(List<StepDefinition> then) { this.then = then; }
    public List<StepDefinition> getElseSteps() { return elseSteps; }
    public void setElseSteps(List<StepDefinition> elseSteps) { this.elseSteps = elseSteps; }
    public String getItems() { return items; }
    public void setItems(String items) { this.items = items; }
    public List<StepDefinition> getSteps() { return steps; }
    public void setSteps(List<StepDefinition> steps) { this.steps = steps; }
}
