package com.agis.workflow.workflow;

import com.agis.common.entity.ConnectionEntity;
import com.agis.common.model.WorkflowDefinition;
import com.agis.common.repo.ConnectionRepository;
import com.agis.workflow.api.ApiExceptionHandler.FieldError;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkflowValidatorTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private ConnectionRepository connections;
    private WorkflowValidator validator;

    @BeforeEach
    void setUp() {
        connections = mock(ConnectionRepository.class);
        when(connections.findByName(anyString())).thenReturn(Optional.empty());
        validator = new WorkflowValidator(connections);
    }

    private List<FieldError> validate(String json) throws Exception {
        return validator.validate(mapper.readValue(json, WorkflowDefinition.class));
    }

    private void stubConnection(String name, String type) {
        ConnectionEntity entity = new ConnectionEntity();
        entity.setName(name);
        entity.setType(type);
        when(connections.findByName(name)).thenReturn(Optional.of(entity));
    }

    @Test
    void acceptsValidWorkflow() throws Exception {
        stubConnection("team-mail", "SMTP");
        List<FieldError> errors = validate("""
                { "name": "ok", "trigger": {"type": "manual"},
                  "steps": [
                    { "id": "s1", "type": "http.request", "inputs": {"method": "GET", "url": "http://x"} },
                    { "id": "s2", "type": "email.send", "connection": "team-mail", "inputs": {"to": "a@b.c"} }
                  ] }
                """);
        assertThat(errors).isEmpty();
    }

    @Test
    void rejectsDuplicateStepIdsAcrossNesting() throws Exception {
        List<FieldError> errors = validate("""
                { "name": "dup", "trigger": {"type": "manual"},
                  "steps": [
                    { "id": "s1", "type": "http.request", "inputs": {} },
                    { "id": "if1", "type": "control.if", "condition": "1 == 1",
                      "then": [ { "id": "s1", "type": "http.request", "inputs": {} } ] }
                  ] }
                """);
        assertThat(errors).extracting(FieldError::message)
                .anyMatch(m -> m.contains("Duplicate step id 's1'"));
    }

    @Test
    void rejectsUnknownStepType() throws Exception {
        List<FieldError> errors = validate("""
                { "name": "x", "trigger": {"type": "manual"},
                  "steps": [ { "id": "s1", "type": "slack.post", "inputs": {} } ] }
                """);
        assertThat(errors).extracting(FieldError::message)
                .anyMatch(m -> m.contains("Unknown step type 'slack.post'"));
    }

    @Test
    void rejectsMissingConnectionForJira() throws Exception {
        List<FieldError> errors = validate("""
                { "name": "x", "trigger": {"type": "manual"},
                  "steps": [ { "id": "s1", "type": "jira.createIssue", "inputs": {} } ] }
                """);
        assertThat(errors).extracting(FieldError::message)
                .anyMatch(m -> m.contains("requires a 'JIRA' connection"));
    }

    @Test
    void rejectsNonexistentConnection() throws Exception {
        List<FieldError> errors = validate("""
                { "name": "x", "trigger": {"type": "manual"},
                  "steps": [ { "id": "s1", "type": "email.send", "connection": "ghost", "inputs": {} } ] }
                """);
        assertThat(errors).extracting(FieldError::message)
                .anyMatch(m -> m.contains("Connection 'ghost' does not exist"));
    }

    @Test
    void rejectsConnectionTypeMismatch() throws Exception {
        stubConnection("my-jira", "JIRA");
        List<FieldError> errors = validate("""
                { "name": "x", "trigger": {"type": "manual"},
                  "steps": [ { "id": "s1", "type": "email.send", "connection": "my-jira", "inputs": {} } ] }
                """);
        assertThat(errors).extracting(FieldError::message)
                .anyMatch(m -> m.contains("requires SMTP"));
    }

    @Test
    void rejectsBadCronExpression() throws Exception {
        List<FieldError> errors = validate("""
                { "name": "x", "trigger": {"type": "cron", "expression": "not-a-cron"},
                  "steps": [ { "id": "s1", "type": "http.request", "inputs": {} } ] }
                """);
        assertThat(errors).extracting(FieldError::message)
                .anyMatch(m -> m.contains("Invalid cron expression"));
    }

    @Test
    void acceptsDeclaredVariablesAndSetVariable() throws Exception {
        List<FieldError> errors = validate("""
                { "name": "x", "trigger": {"type": "manual"},
                  "variables": { "counter": 0 },
                  "steps": [ { "id": "s1", "type": "control.setVariable",
                               "inputs": {"name": "counter", "value": 1} } ] }
                """);
        assertThat(errors).isEmpty();
    }

    @Test
    void rejectsInvalidVariableName() throws Exception {
        List<FieldError> errors = validate("""
                { "name": "x", "trigger": {"type": "manual"},
                  "variables": { "1bad name": 0 },
                  "steps": [ { "id": "s1", "type": "http.request", "inputs": {} } ] }
                """);
        assertThat(errors).extracting(FieldError::message)
                .anyMatch(m -> m.contains("Invalid variable name"));
    }

    @Test
    void rejectsSetVariableForUndeclaredName() throws Exception {
        List<FieldError> errors = validate("""
                { "name": "x", "trigger": {"type": "manual"},
                  "steps": [ { "id": "s1", "type": "control.setVariable",
                               "inputs": {"name": "ghost", "value": 1} } ] }
                """);
        assertThat(errors).extracting(FieldError::message)
                .anyMatch(m -> m.contains("'ghost' is not declared"));
    }

    @Test
    void rejectsForeachWithoutItems() throws Exception {
        List<FieldError> errors = validate("""
                { "name": "x", "trigger": {"type": "manual"},
                  "steps": [ { "id": "l1", "type": "control.foreach",
                               "steps": [ {"id": "c1", "type": "http.request", "inputs": {}} ] } ] }
                """);
        assertThat(errors).extracting(FieldError::message)
                .anyMatch(m -> m.contains("requires 'items'"));
    }
}
