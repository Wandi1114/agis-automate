package com.agis.workflow.workflow;

import com.agis.common.catalog.ConnectorCatalog;
import com.agis.common.model.StepDefinition;
import com.agis.common.model.TriggerDefinition;
import com.agis.common.model.WorkflowDefinition;
import com.agis.common.repo.ConnectionRepository;
import com.agis.workflow.api.ApiExceptionHandler.FieldError;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
public class WorkflowValidator {

    private static final Set<String> TRIGGER_TYPES =
            Set.of(TriggerDefinition.TYPE_MANUAL, TriggerDefinition.TYPE_CRON, TriggerDefinition.TYPE_WEBHOOK);

    private static final java.util.regex.Pattern VARIABLE_NAME =
            java.util.regex.Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]*");

    private final ConnectionRepository connections;

    public WorkflowValidator(ConnectionRepository connections) {
        this.connections = connections;
    }

    public List<FieldError> validate(WorkflowDefinition definition) {
        List<FieldError> errors = new ArrayList<>();

        if (definition.getName() == null || definition.getName().isBlank()) {
            errors.add(new FieldError("name", "Workflow name is required"));
        }

        TriggerDefinition trigger = definition.getTrigger();
        if (trigger == null || trigger.getType() == null) {
            errors.add(new FieldError("trigger", "Trigger with a type is required"));
        } else if (!TRIGGER_TYPES.contains(trigger.getType())) {
            errors.add(new FieldError("trigger.type", "Unknown trigger type '" + trigger.getType()
                    + "', expected one of " + TRIGGER_TYPES));
        } else if (TriggerDefinition.TYPE_CRON.equals(trigger.getType())) {
            if (trigger.getExpression() == null || !CronExpression.isValidExpression(trigger.getExpression())) {
                errors.add(new FieldError("trigger.expression",
                        "Invalid cron expression '" + trigger.getExpression() + "'"));
            }
        }

        Set<String> variableNames = new HashSet<>();
        if (definition.getVariables() != null) {
            definition.getVariables().keySet().forEach(name -> {
                if (name == null || !VARIABLE_NAME.matcher(name).matches()) {
                    errors.add(new FieldError("variables." + name,
                            "Invalid variable name '" + name + "' (letters, digits and _, not starting with a digit)"));
                } else {
                    variableNames.add(name);
                }
            });
        }

        if (definition.getSteps() == null || definition.getSteps().isEmpty()) {
            errors.add(new FieldError("steps", "Workflow must have at least one step"));
        } else {
            validateSteps(definition.getSteps(), "steps", new HashSet<>(), variableNames, errors);
        }
        return errors;
    }

    private void validateSteps(List<StepDefinition> steps, String path, Set<String> seenIds,
                               Set<String> variableNames, List<FieldError> errors) {
        for (int i = 0; i < steps.size(); i++) {
            StepDefinition step = steps.get(i);
            String stepPath = path + "[" + i + "]";

            if (step.getId() == null || step.getId().isBlank()) {
                errors.add(new FieldError(stepPath + ".id", "Step id is required"));
            } else if (!seenIds.add(step.getId())) {
                errors.add(new FieldError(stepPath + ".id", "Duplicate step id '" + step.getId() + "'"));
            }

            if (!ConnectorCatalog.isKnownType(step.getType())) {
                errors.add(new FieldError(stepPath + ".type", "Unknown step type '" + step.getType() + "'"));
                continue;
            }

            switch (step.getType()) {
                case StepDefinition.TYPE_IF -> {
                    if (step.getCondition() == null || step.getCondition().isBlank()) {
                        errors.add(new FieldError(stepPath + ".condition", "control.if requires a condition"));
                    }
                    if (step.getThen() == null) {
                        errors.add(new FieldError(stepPath + ".then", "control.if requires a 'then' step list"));
                    } else {
                        validateSteps(step.getThen(), stepPath + ".then", seenIds, variableNames, errors);
                    }
                    if (step.getElseSteps() != null) {
                        validateSteps(step.getElseSteps(), stepPath + ".else", seenIds, variableNames, errors);
                    }
                }
                case StepDefinition.TYPE_FOREACH -> {
                    if (step.getItems() == null || step.getItems().isBlank()) {
                        errors.add(new FieldError(stepPath + ".items", "control.foreach requires 'items'"));
                    }
                    if (step.getSteps() == null || step.getSteps().isEmpty()) {
                        errors.add(new FieldError(stepPath + ".steps", "control.foreach requires child 'steps'"));
                    } else {
                        validateSteps(step.getSteps(), stepPath + ".steps", seenIds, variableNames, errors);
                    }
                }
                case StepDefinition.TYPE_SET_VARIABLE -> validateSetVariable(step, stepPath, variableNames, errors);
                case "json.parse" -> validateJsonParse(step, stepPath, errors);
                default -> validateConnectorStep(step, stepPath, errors);
            }
        }
    }

    private void validateSetVariable(StepDefinition step, String stepPath, Set<String> variableNames,
                                     List<FieldError> errors) {
        var name = step.getInputs() == null ? null : step.getInputs().get("name");
        if (name == null || !name.isTextual() || name.asText().isBlank()) {
            errors.add(new FieldError(stepPath + ".inputs.name",
                    "control.setVariable requires a 'name' input"));
            return;
        }
        if (!variableNames.contains(name.asText())) {
            errors.add(new FieldError(stepPath + ".inputs.name",
                    "Variable '" + name.asText() + "' is not declared in the workflow's 'variables'"));
        }
    }

    private void validateJsonParse(StepDefinition step, String stepPath, List<FieldError> errors) {
        var content = step.getInputs() == null ? null : step.getInputs().get("content");
        if (content == null || content.isNull()
                || (content.isTextual() && content.asText().isBlank())) {
            errors.add(new FieldError(stepPath + ".inputs.content",
                    "json.parse requires a 'content' input (the JSON to parse)"));
        }
        var schema = step.getInputs() == null ? null : step.getInputs().get("schema");
        if (schema != null && !schema.isNull() && !schema.isObject()) {
            errors.add(new FieldError(stepPath + ".inputs.schema",
                    "json.parse 'schema' must be a JSON object (e.g. {\"type\": \"object\", \"properties\": {…}})"));
        }
    }

    private void validateConnectorStep(StepDefinition step, String stepPath, List<FieldError> errors) {
        String requiredConnectionType = ConnectorCatalog.CONNECTORS.stream()
                .filter(c -> c.type().equals(step.getType()))
                .findFirst()
                .map(ConnectorCatalog.ConnectorInfo::connectionType)
                .orElse(null);

        if (requiredConnectionType != null && (step.getConnection() == null || step.getConnection().isBlank())) {
            errors.add(new FieldError(stepPath + ".connection",
                    step.getType() + " requires a '" + requiredConnectionType + "' connection"));
            return;
        }

        if (step.getConnection() != null && !step.getConnection().isBlank()) {
            var connection = connections.findByName(step.getConnection());
            if (connection.isEmpty()) {
                errors.add(new FieldError(stepPath + ".connection",
                        "Connection '" + step.getConnection() + "' does not exist"));
            } else if (requiredConnectionType != null
                    && !requiredConnectionType.equals(connection.get().getType())) {
                errors.add(new FieldError(stepPath + ".connection",
                        "Connection '" + step.getConnection() + "' has type " + connection.get().getType()
                                + " but " + step.getType() + " requires " + requiredConnectionType));
            }
        }
    }
}
