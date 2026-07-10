package com.agis.workflow.workflow;

import com.agis.common.entity.WorkflowEntity;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/workflows")
public class WorkflowController {

    private final WorkflowService service;

    public WorkflowController(WorkflowService service) {
        this.service = service;
    }

    /** The request body IS the workflow definition document (name, trigger, steps). */
    @PostMapping
    public ResponseEntity<WorkflowEntity> create(@RequestBody JsonNode definition) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(definition));
    }

    @PutMapping("/{id}")
    public WorkflowEntity update(@PathVariable UUID id, @RequestBody JsonNode definition) {
        return service.update(id, definition);
    }

    @PatchMapping("/{id}")
    public WorkflowEntity patch(@PathVariable UUID id, @RequestBody Map<String, Boolean> body) {
        Boolean enabled = body.get("enabled");
        if (enabled == null) {
            throw new IllegalArgumentException("Only {\"enabled\": true|false} is supported");
        }
        return service.setEnabled(id, enabled);
    }

    @GetMapping
    public List<WorkflowEntity> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public WorkflowEntity get(@PathVariable UUID id) {
        return service.get(id);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
