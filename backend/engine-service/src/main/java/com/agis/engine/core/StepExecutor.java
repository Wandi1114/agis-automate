package com.agis.engine.core;

import com.agis.common.entity.ConnectionEntity;
import com.agis.common.entity.StepRunEntity;
import com.agis.common.model.StepDefinition;
import com.agis.common.repo.ConnectionRepository;
import com.agis.common.repo.StepRunRepository;
import com.agis.engine.connector.Connector;
import com.agis.engine.connector.ConnectorRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Executes a step list against a run context. Control steps recurse into their
 * child lists; connector steps are dispatched through the registry. Every executed
 * step leaves a step_run row with its resolved input and output.
 */
@Component
public class StepExecutor {

    /** Aborts the run; the failing step has already been recorded. */
    public static class StepFailedException extends RuntimeException {
        public StepFailedException(String stepId, String message, Throwable cause) {
            super("Step '" + stepId + "' failed: " + message, cause);
        }
    }

    private final ExpressionResolver resolver;
    private final ConnectorRegistry registry;
    private final ConnectionRepository connections;
    private final StepRunRepository stepRuns;

    public StepExecutor(ExpressionResolver resolver, ConnectorRegistry registry,
                        ConnectionRepository connections, StepRunRepository stepRuns) {
        this.resolver = resolver;
        this.registry = registry;
        this.connections = connections;
        this.stepRuns = stepRuns;
    }

    public void executeAll(UUID runId, List<StepDefinition> steps, RunContext ctx) {
        for (StepDefinition step : steps) {
            execute(runId, step, ctx);
        }
    }

    private void execute(UUID runId, StepDefinition step, RunContext ctx) {
        switch (step.getType()) {
            case StepDefinition.TYPE_IF -> executeIf(runId, step, ctx);
            case StepDefinition.TYPE_FOREACH -> executeForeach(runId, step, ctx);
            case StepDefinition.TYPE_SET_VARIABLE -> executeSetVariable(runId, step, ctx);
            default -> executeConnector(runId, step, ctx);
        }
    }

    private void executeIf(UUID runId, StepDefinition step, RunContext ctx) {
        StepRunEntity record = newRecord(runId, step);
        boolean condition;
        try {
            condition = resolver.evalCondition(step.getCondition(), ctx);
        } catch (Exception e) {
            fail(record, e.getMessage());
            throw new StepFailedException(step.getId(), e.getMessage(), e);
        }
        ObjectNode output = JsonNodeFactory.instance.objectNode();
        output.put("condition", condition);
        succeed(record, TextNode(step.getCondition()), output);
        ctx.putStepOutput(step.getId(), output);

        List<StepDefinition> branch = condition ? step.getThen() : step.getElseSteps();
        if (branch != null) {
            executeAll(runId, branch, ctx);
        }
    }

    private void executeForeach(UUID runId, StepDefinition step, RunContext ctx) {
        StepRunEntity record = newRecord(runId, step);
        JsonNode items;
        try {
            items = resolver.resolveText(step.getItems(), ctx);
            if (!items.isArray()) {
                throw new EngineException("'items' of foreach '" + step.getId() + "' is not an array");
            }
        } catch (Exception e) {
            fail(record, e.getMessage());
            throw new StepFailedException(step.getId(), e.getMessage(), e);
        }
        ObjectNode output = JsonNodeFactory.instance.objectNode();
        output.put("iterations", items.size());
        succeed(record, TextNode(step.getItems()), output);
        ctx.putStepOutput(step.getId(), output);

        for (int i = 0; i < items.size(); i++) {
            RunContext child = ctx.childScope(items.get(i), i);
            executeAll(runId, step.getSteps(), child);
        }
    }

    private void executeSetVariable(UUID runId, StepDefinition step, RunContext ctx) {
        StepRunEntity record = newRecord(runId, step);
        try {
            JsonNode resolved = resolver.resolve(step.getInputs(), ctx);
            JsonNode name = resolved.get("name");
            if (name == null || !name.isTextual() || name.asText().isBlank()) {
                throw new EngineException("control.setVariable '" + step.getId() + "' requires a 'name' input");
            }
            JsonNode value = resolved.has("value") ? resolved.get("value") : JsonNodeFactory.instance.nullNode();
            ctx.setVariable(name.asText(), value);
            succeed(record, resolved, resolved);
            ctx.putStepOutput(step.getId(), resolved);
        } catch (Exception e) {
            fail(record, e.getMessage());
            throw new StepFailedException(step.getId(), e.getMessage(), e);
        }
    }

    private void executeConnector(UUID runId, StepDefinition step, RunContext ctx) {
        StepRunEntity record = newRecord(runId, step);
        JsonNode resolvedInputs;
        try {
            resolvedInputs = resolver.resolve(step.getInputs(), ctx);
        } catch (Exception e) {
            fail(record, e.getMessage());
            throw new StepFailedException(step.getId(), e.getMessage(), e);
        }
        record.setInput(resolvedInputs);

        try {
            ConnectionEntity connection = loadConnection(step);
            Connector connector = registry.get(step.getType());
            JsonNode output = connector.execute(resolvedInputs, connection);
            succeed(record, resolvedInputs, output);
            ctx.putStepOutput(step.getId(), output);
        } catch (StepFailedException e) {
            throw e;
        } catch (Exception e) {
            fail(record, e.getMessage());
            throw new StepFailedException(step.getId(), e.getMessage(), e);
        }
    }

    private ConnectionEntity loadConnection(StepDefinition step) {
        if (step.getConnection() == null || step.getConnection().isBlank()) {
            return null;
        }
        return connections.findByName(step.getConnection())
                .orElseThrow(() -> new EngineException(
                        "Connection '" + step.getConnection() + "' not found"));
    }

    private StepRunEntity newRecord(UUID runId, StepDefinition step) {
        StepRunEntity record = new StepRunEntity();
        record.setId(UUID.randomUUID());
        record.setWorkflowRunId(runId);
        record.setStepId(step.getId());
        record.setStepType(step.getType());
        record.setStartedAt(OffsetDateTime.now());
        return record;
    }

    private void succeed(StepRunEntity record, JsonNode input, JsonNode output) {
        record.setStatus(StepRunEntity.STATUS_SUCCEEDED);
        if (record.getInput() == null) {
            record.setInput(input);
        }
        record.setOutput(output);
        record.setFinishedAt(OffsetDateTime.now());
        stepRuns.save(record);
    }

    private void fail(StepRunEntity record, String error) {
        record.setStatus(StepRunEntity.STATUS_FAILED);
        record.setError(error);
        record.setFinishedAt(OffsetDateTime.now());
        stepRuns.save(record);
    }

    private static JsonNode TextNode(String value) {
        return value == null
                ? JsonNodeFactory.instance.nullNode()
                : JsonNodeFactory.instance.textNode(value);
    }
}
