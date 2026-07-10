package com.agis.common.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TriggerDefinition {

    public static final String TYPE_MANUAL = "manual";
    public static final String TYPE_CRON = "cron";
    public static final String TYPE_WEBHOOK = "webhook";

    private String type;
    private String expression; // spring cron expression, only for type=cron

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getExpression() { return expression; }
    public void setExpression(String expression) { this.expression = expression; }
}
