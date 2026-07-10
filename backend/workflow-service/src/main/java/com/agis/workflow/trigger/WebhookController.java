package com.agis.workflow.trigger;

import com.agis.common.entity.WorkflowEntity;
import com.agis.common.model.TriggerDefinition;
import com.agis.common.repo.WorkflowRepository;
import com.agis.workflow.api.ApiExceptionHandler.NotFoundException;
import com.agis.workflow.api.ApiExceptionHandler.ConflictException;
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
@RequestMapping("/api/hooks")
public class WebhookController {

    private final WorkflowRepository workflows;
    private final RunTriggerService triggers;

    public WebhookController(WorkflowRepository workflows, RunTriggerService triggers) {
        this.workflows = workflows;
        this.triggers = triggers;
    }

    @PostMapping("/{workflowId}/{token}")
    public ResponseEntity<Map<String, UUID>> receive(@PathVariable UUID workflowId,
                                                     @PathVariable String token,
                                                     @RequestBody(required = false) JsonNode payload) {
        WorkflowEntity workflow = workflows.findById(workflowId)
                .filter(wf -> token.equals(wf.getWebhookToken()))
                .filter(wf -> {
                    JsonNode type = wf.getTrigger().get("type");
                    return type != null && TriggerDefinition.TYPE_WEBHOOK.equals(type.asText());
                })
                .orElseThrow(() -> new NotFoundException("Unknown webhook"));
        if (!workflow.isEnabled()) {
            throw new ConflictException("Workflow is disabled");
        }
        UUID runId = triggers.trigger(workflow, payload);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("runId", runId));
    }
}
