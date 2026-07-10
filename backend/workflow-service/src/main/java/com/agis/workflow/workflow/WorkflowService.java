package com.agis.workflow.workflow;

import com.agis.common.entity.WorkflowEntity;
import com.agis.common.model.TriggerDefinition;
import com.agis.common.model.WorkflowDefinition;
import com.agis.common.repo.WorkflowRepository;
import com.agis.workflow.api.ApiExceptionHandler.NotFoundException;
import com.agis.workflow.api.ApiExceptionHandler.ValidationException;
import com.agis.workflow.trigger.CronRegistrar;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class WorkflowService {

    private final WorkflowRepository workflows;
    private final WorkflowValidator validator;
    private final CronRegistrar cronRegistrar;
    private final ObjectMapper mapper;

    public WorkflowService(WorkflowRepository workflows, WorkflowValidator validator,
                           CronRegistrar cronRegistrar, ObjectMapper mapper) {
        this.workflows = workflows;
        this.validator = validator;
        this.cronRegistrar = cronRegistrar;
        this.mapper = mapper;
    }

    public WorkflowEntity create(JsonNode definitionJson) {
        WorkflowDefinition definition = parseAndValidate(definitionJson);
        WorkflowEntity entity = new WorkflowEntity();
        entity.setId(UUID.randomUUID());
        apply(entity, definitionJson, definition);
        WorkflowEntity saved = workflows.save(entity);
        cronRegistrar.reschedule(saved);
        return saved;
    }

    public WorkflowEntity update(UUID id, JsonNode definitionJson) {
        WorkflowEntity entity = get(id);
        WorkflowDefinition definition = parseAndValidate(definitionJson);
        apply(entity, definitionJson, definition);
        entity.setUpdatedAt(OffsetDateTime.now());
        WorkflowEntity saved = workflows.save(entity);
        cronRegistrar.reschedule(saved);
        return saved;
    }

    public WorkflowEntity setEnabled(UUID id, boolean enabled) {
        WorkflowEntity entity = get(id);
        entity.setEnabled(enabled);
        entity.setUpdatedAt(OffsetDateTime.now());
        WorkflowEntity saved = workflows.save(entity);
        cronRegistrar.reschedule(saved);
        return saved;
    }

    public WorkflowEntity get(UUID id) {
        return workflows.findById(id)
                .orElseThrow(() -> new NotFoundException("Workflow " + id + " not found"));
    }

    public List<WorkflowEntity> list() {
        return workflows.findAll();
    }

    public void delete(UUID id) {
        WorkflowEntity entity = get(id);
        cronRegistrar.unregister(entity.getId());
        workflows.delete(entity);
    }

    private WorkflowDefinition parseAndValidate(JsonNode definitionJson) {
        WorkflowDefinition definition;
        try {
            definition = mapper.treeToValue(definitionJson, WorkflowDefinition.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("Malformed workflow definition: " + e.getMessage());
        }
        var errors = validator.validate(definition);
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        return definition;
    }

    private void apply(WorkflowEntity entity, JsonNode definitionJson, WorkflowDefinition definition) {
        entity.setName(definition.getName());
        entity.setDefinition(definitionJson);
        entity.setTrigger(definitionJson.get("trigger"));
        if (TriggerDefinition.TYPE_WEBHOOK.equals(definition.getTrigger().getType())) {
            if (entity.getWebhookToken() == null) {
                entity.setWebhookToken(UUID.randomUUID().toString().replace("-", ""));
            }
        } else {
            entity.setWebhookToken(null);
        }
    }
}
