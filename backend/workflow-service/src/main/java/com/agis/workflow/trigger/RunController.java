package com.agis.workflow.trigger;

import com.agis.common.entity.WorkflowEntity;
import com.agis.workflow.workflow.WorkflowService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/workflows")
public class RunController {

    private final WorkflowService workflows;
    private final RunTriggerService triggers;

    public RunController(WorkflowService workflows, RunTriggerService triggers) {
        this.workflows = workflows;
        this.triggers = triggers;
    }

    @PostMapping("/{id}/run")
    public ResponseEntity<Map<String, UUID>> run(@PathVariable UUID id,
                                                 @RequestBody(required = false) JsonNode payload) {
        WorkflowEntity workflow = workflows.get(id);
        UUID runId = triggers.trigger(workflow, payload);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("runId", runId));
    }
}
