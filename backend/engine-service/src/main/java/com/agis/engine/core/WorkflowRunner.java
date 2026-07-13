package com.agis.engine.core;

import com.agis.common.entity.WorkflowEntity;
import com.agis.common.entity.WorkflowRunEntity;
import com.agis.common.model.WorkflowDefinition;
import com.agis.common.repo.WorkflowRepository;
import com.agis.common.repo.WorkflowRunRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Executes one queued workflow run end to end. Whatever happens, the run row is
 * finalized as SUCCEEDED or FAILED — never left in RUNNING.
 */
@Component
public class WorkflowRunner {

    private static final Logger log = LoggerFactory.getLogger(WorkflowRunner.class);

    private final WorkflowRunRepository runs;
    private final WorkflowRepository workflows;
    private final StepExecutor executor;
    private final ExpressionResolver resolver;
    private final ObjectMapper mapper;

    public WorkflowRunner(WorkflowRunRepository runs, WorkflowRepository workflows,
                          StepExecutor executor, ExpressionResolver resolver, ObjectMapper mapper) {
        this.runs = runs;
        this.workflows = workflows;
        this.executor = executor;
        this.resolver = resolver;
        this.mapper = mapper;
    }

    public void run(UUID runId) {
        WorkflowRunEntity run = runs.findById(runId).orElse(null);
        if (run == null) {
            log.warn("Run {} not found, skipping", runId);
            return;
        }
        if (!WorkflowRunEntity.STATUS_QUEUED.equals(run.getStatus())) {
            log.warn("Run {} is {} (expected QUEUED), skipping", runId, run.getStatus());
            return;
        }
        run.setStatus(WorkflowRunEntity.STATUS_RUNNING);
        run.setStartedAt(OffsetDateTime.now());
        runs.save(run);

        try {
            WorkflowEntity workflow = workflows.findById(run.getWorkflowId())
                    .orElseThrow(() -> new EngineException("Workflow " + run.getWorkflowId() + " no longer exists"));
            WorkflowDefinition definition =
                    mapper.treeToValue(workflow.getDefinition(), WorkflowDefinition.class);
            RunContext ctx = new RunContext(run.getTriggerPayload());
            declareVariables(definition, ctx);
            executor.executeAll(runId, definition.getSteps(), ctx);
            run.setStatus(WorkflowRunEntity.STATUS_SUCCEEDED);
            log.info("Run {} of workflow '{}' succeeded", runId, workflow.getName());
        } catch (Exception e) {
            run.setStatus(WorkflowRunEntity.STATUS_FAILED);
            run.setError(e.getMessage());
            log.warn("Run {} failed: {}", runId, e.getMessage());
        } finally {
            run.setFinishedAt(OffsetDateTime.now());
            runs.save(run);
        }
    }

    /**
     * Declares user-defined variables before the first step runs. Initial values are
     * resolved sequentially, so a variable may reference {@code trigger} data or
     * variables declared above it.
     */
    private void declareVariables(WorkflowDefinition definition, RunContext ctx) {
        if (definition.getVariables() == null) {
            return;
        }
        definition.getVariables().forEach((name, initial) ->
                ctx.declareVariable(name, resolver.resolve(initial, ctx)));
    }
}
