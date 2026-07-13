package com.agis.engine.core;

import com.agis.common.entity.StepRunEntity;
import com.agis.common.entity.WorkflowEntity;
import com.agis.common.entity.WorkflowRunEntity;
import com.agis.common.repo.ConnectionRepository;
import com.agis.common.repo.StepRunRepository;
import com.agis.common.repo.WorkflowRepository;
import com.agis.common.repo.WorkflowRunRepository;
import com.agis.engine.connector.Connector;
import com.agis.engine.connector.ConnectorRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkflowRunnerTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private WorkflowRunRepository runs;
    private WorkflowRepository workflows;
    private StepRunRepository stepRuns;
    private ConnectionRepository connections;

    private final List<StepRunEntity> savedSteps = new ArrayList<>();
    private WorkflowRunEntity run;
    private WorkflowEntity workflow;

    /** Echoes its resolved inputs back as output so data passing can be asserted. */
    private static Connector echo(String type) {
        return new Connector() {
            @Override
            public String type() {
                return type;
            }

            @Override
            public JsonNode execute(JsonNode inputs, com.agis.common.entity.ConnectionEntity connection) {
                return inputs;
            }
        };
    }

    @BeforeEach
    void setUp() {
        runs = mock(WorkflowRunRepository.class);
        workflows = mock(WorkflowRepository.class);
        stepRuns = mock(StepRunRepository.class);
        connections = mock(ConnectionRepository.class);

        savedSteps.clear();
        when(stepRuns.save(any())).thenAnswer(inv -> {
            savedSteps.add(inv.getArgument(0));
            return inv.getArgument(0);
        });
        when(runs.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private WorkflowRunner runnerWith(String definitionJson, Connector... conns) throws Exception {
        workflow = new WorkflowEntity();
        workflow.setId(UUID.randomUUID());
        workflow.setName("test");
        workflow.setDefinition(mapper.readTree(definitionJson));

        run = new WorkflowRunEntity();
        run.setId(UUID.randomUUID());
        run.setWorkflowId(workflow.getId());
        run.setStatus(WorkflowRunEntity.STATUS_QUEUED);
        run.setTriggerPayload(mapper.readTree("{\"kind\": \"manual\"}"));

        when(runs.findById(run.getId())).thenReturn(Optional.of(run));
        when(workflows.findById(workflow.getId())).thenReturn(Optional.of(workflow));

        ConnectorRegistry registry = new ConnectorRegistry(List.of(conns));
        ExpressionResolver resolver = new ExpressionResolver();
        StepExecutor executor = new StepExecutor(resolver, registry, connections, stepRuns);
        return new WorkflowRunner(runs, workflows, executor, resolver, mapper);
    }

    @Test
    void sequentialStepsPassDataForward() throws Exception {
        WorkflowRunner runner = runnerWith("""
                { "name": "t", "trigger": {"type": "manual"},
                  "steps": [
                    { "id": "a", "type": "http.request", "inputs": {"value": "{{trigger.kind}}"} },
                    { "id": "b", "type": "http.request", "inputs": {"upstream": "{{steps.a.value}}"} }
                  ] }
                """, echo("http.request"));

        runner.run(run.getId());

        assertThat(run.getStatus()).isEqualTo(WorkflowRunEntity.STATUS_SUCCEEDED);
        assertThat(savedSteps).hasSize(2);
        assertThat(savedSteps.get(1).getOutput().get("upstream").asText()).isEqualTo("manual");
    }

    @Test
    void ifExecutesOnlyMatchingBranch() throws Exception {
        WorkflowRunner runner = runnerWith("""
                { "name": "t", "trigger": {"type": "manual"},
                  "steps": [
                    { "id": "src", "type": "http.request", "inputs": {"count": 5} },
                    { "id": "check", "type": "control.if", "condition": "{{steps.src.count}} > 3",
                      "then": [ { "id": "yes", "type": "http.request", "inputs": {"branch": "then"} } ],
                      "else": [ { "id": "no", "type": "http.request", "inputs": {"branch": "else"} } ] }
                  ] }
                """, echo("http.request"));

        runner.run(run.getId());

        assertThat(run.getStatus()).isEqualTo(WorkflowRunEntity.STATUS_SUCCEEDED);
        assertThat(savedSteps).extracting(StepRunEntity::getStepId)
                .containsExactly("src", "check", "yes");
    }

    @Test
    void foreachIteratesWithItemAndIndex() throws Exception {
        WorkflowRunner runner = runnerWith("""
                { "name": "t", "trigger": {"type": "manual"},
                  "steps": [
                    { "id": "src", "type": "http.request",
                      "inputs": {"list": [{"n": "x"}, {"n": "y"}]} },
                    { "id": "loop", "type": "control.foreach", "items": "{{steps.src.list}}",
                      "steps": [ { "id": "child", "type": "http.request",
                                   "inputs": {"name": "{{item.n}}", "i": "{{index}}"} } ] }
                  ] }
                """, echo("http.request"));

        runner.run(run.getId());

        assertThat(run.getStatus()).isEqualTo(WorkflowRunEntity.STATUS_SUCCEEDED);
        List<StepRunEntity> children = savedSteps.stream()
                .filter(s -> s.getStepId().equals("child")).toList();
        assertThat(children).hasSize(2);
        assertThat(children.get(0).getOutput().get("name").asText()).isEqualTo("x");
        assertThat(children.get(1).getOutput().get("name").asText()).isEqualTo("y");
        assertThat(children.get(1).getOutput().get("i").asInt()).isEqualTo(1);
    }

    @Test
    void variablesResolveFromInitialValuesAndTrigger() throws Exception {
        WorkflowRunner runner = runnerWith("""
                { "name": "t", "trigger": {"type": "manual"},
                  "variables": { "threshold": 3, "source": "{{trigger.kind}}" },
                  "steps": [
                    { "id": "a", "type": "http.request",
                      "inputs": {"limit": "{{vars.threshold}}", "from": "{{vars.source}}"} }
                  ] }
                """, echo("http.request"));

        runner.run(run.getId());

        assertThat(run.getStatus()).isEqualTo(WorkflowRunEntity.STATUS_SUCCEEDED);
        assertThat(savedSteps.get(0).getOutput().get("limit").asInt()).isEqualTo(3);
        assertThat(savedSteps.get(0).getOutput().get("from").asText()).isEqualTo("manual");
    }

    @Test
    void setVariableUpdatesValueForLaterSteps() throws Exception {
        WorkflowRunner runner = runnerWith("""
                { "name": "t", "trigger": {"type": "manual"},
                  "variables": { "status": "pending" },
                  "steps": [
                    { "id": "set", "type": "control.setVariable",
                      "inputs": {"name": "status", "value": "done"} },
                    { "id": "after", "type": "http.request", "inputs": {"status": "{{vars.status}}"} }
                  ] }
                """, echo("http.request"));

        runner.run(run.getId());

        assertThat(run.getStatus()).isEqualTo(WorkflowRunEntity.STATUS_SUCCEEDED);
        assertThat(savedSteps).extracting(StepRunEntity::getStepId).containsExactly("set", "after");
        assertThat(savedSteps.get(1).getOutput().get("status").asText()).isEqualTo("done");
    }

    @Test
    void setVariableOfUndeclaredNameFailsRun() throws Exception {
        WorkflowRunner runner = runnerWith("""
                { "name": "t", "trigger": {"type": "manual"},
                  "steps": [
                    { "id": "set", "type": "control.setVariable",
                      "inputs": {"name": "ghost", "value": 1} }
                  ] }
                """, echo("http.request"));

        runner.run(run.getId());

        assertThat(run.getStatus()).isEqualTo(WorkflowRunEntity.STATUS_FAILED);
        assertThat(run.getError()).contains("ghost");
    }

    @Test
    void connectorFailureStopsRunAndMarksFailed() throws Exception {
        Connector failing = new Connector() {
            @Override
            public String type() {
                return "http.request";
            }

            @Override
            public JsonNode execute(JsonNode inputs, com.agis.common.entity.ConnectionEntity connection)
                    throws com.agis.engine.connector.ConnectorException {
                throw new com.agis.engine.connector.ConnectorException("boom from downstream");
            }
        };
        WorkflowRunner runner = runnerWith("""
                { "name": "t", "trigger": {"type": "manual"},
                  "steps": [
                    { "id": "a", "type": "http.request", "inputs": {} },
                    { "id": "never", "type": "http.request", "inputs": {} }
                  ] }
                """, failing);

        runner.run(run.getId());

        assertThat(run.getStatus()).isEqualTo(WorkflowRunEntity.STATUS_FAILED);
        assertThat(run.getError()).contains("boom from downstream");
        assertThat(run.getFinishedAt()).isNotNull();
        assertThat(savedSteps).hasSize(1);
        assertThat(savedSteps.get(0).getStatus()).isEqualTo(StepRunEntity.STATUS_FAILED);
    }

    @Test
    void missingReferenceFailsStepWithClearError() throws Exception {
        WorkflowRunner runner = runnerWith("""
                { "name": "t", "trigger": {"type": "manual"},
                  "steps": [
                    { "id": "a", "type": "http.request", "inputs": {"x": "{{steps.nope.value}}"} }
                  ] }
                """, echo("http.request"));

        runner.run(run.getId());

        assertThat(run.getStatus()).isEqualTo(WorkflowRunEntity.STATUS_FAILED);
        assertThat(savedSteps.get(0).getError()).contains("nope");
    }
}
