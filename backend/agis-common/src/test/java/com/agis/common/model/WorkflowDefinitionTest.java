package com.agis.common.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowDefinitionTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void deserializesNestedControlSteps() throws Exception {
        String json = """
                {
                  "name": "escalate-errors",
                  "trigger": { "type": "cron", "expression": "0 */15 * * * *" },
                  "steps": [
                    { "id": "fetchLogs", "type": "http.request",
                      "inputs": { "method": "GET", "url": "https://api.example.com/errors" } },
                    { "id": "check", "type": "control.if",
                      "condition": "{{steps.fetchLogs.body.count}} > 0",
                      "then": [
                        { "id": "eachError", "type": "control.foreach",
                          "items": "{{steps.fetchLogs.body.errors}}",
                          "steps": [
                            { "id": "ticket", "type": "jira.createIssue", "connection": "my-jira",
                              "inputs": { "project": "OPS", "summary": "Error: {{item.message}}" } }
                          ] },
                        { "id": "notify", "type": "email.send", "connection": "team-mail",
                          "inputs": { "to": "ops@agis.com", "subject": "{{steps.fetchLogs.body.count}} new errors" } }
                      ],
                      "else": []
                    }
                  ]
                }
                """;

        WorkflowDefinition def = mapper.readValue(json, WorkflowDefinition.class);

        assertThat(def.getName()).isEqualTo("escalate-errors");
        assertThat(def.getTrigger().getType()).isEqualTo("cron");
        assertThat(def.getSteps()).hasSize(2);

        StepDefinition ifStep = def.getSteps().get(1);
        assertThat(ifStep.getType()).isEqualTo(StepDefinition.TYPE_IF);
        assertThat(ifStep.isControlStep()).isTrue();
        assertThat(ifStep.getCondition()).contains("steps.fetchLogs.body.count");
        assertThat(ifStep.getThen()).hasSize(2);
        assertThat(ifStep.getElseSteps()).isEmpty();

        StepDefinition foreach = ifStep.getThen().get(0);
        assertThat(foreach.getType()).isEqualTo(StepDefinition.TYPE_FOREACH);
        assertThat(foreach.getItems()).isEqualTo("{{steps.fetchLogs.body.errors}}");
        assertThat(foreach.getSteps()).hasSize(1);
        assertThat(foreach.getSteps().get(0).getConnection()).isEqualTo("my-jira");
    }
}
