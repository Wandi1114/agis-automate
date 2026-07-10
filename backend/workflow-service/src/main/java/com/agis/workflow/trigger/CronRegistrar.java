package com.agis.workflow.trigger;

import com.agis.common.entity.WorkflowEntity;
import com.agis.common.model.TriggerDefinition;
import com.agis.common.repo.WorkflowRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

/**
 * Keeps cron-triggered workflows registered with a task scheduler. Re-registration
 * happens on startup and whenever a workflow is created, updated, enabled/disabled or deleted.
 */
@Component
public class CronRegistrar {

    private static final Logger log = LoggerFactory.getLogger(CronRegistrar.class);

    private final WorkflowRepository workflows;
    private final RunTriggerService triggers;
    private final ObjectMapper mapper;
    private final ThreadPoolTaskScheduler scheduler;
    private final Map<UUID, ScheduledFuture<?>> scheduled = new ConcurrentHashMap<>();

    public CronRegistrar(WorkflowRepository workflows, RunTriggerService triggers, ObjectMapper mapper) {
        this.workflows = workflows;
        this.triggers = triggers;
        this.mapper = mapper;
        this.scheduler = new ThreadPoolTaskScheduler();
        this.scheduler.setPoolSize(2);
        this.scheduler.setThreadNamePrefix("agis-cron-");
        this.scheduler.initialize();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void registerAllOnStartup() {
        workflows.findAll().forEach(this::reschedule);
    }

    public void reschedule(WorkflowEntity workflow) {
        unregister(workflow.getId());
        String cron = cronExpressionOf(workflow);
        if (cron == null || !workflow.isEnabled()) {
            return;
        }
        UUID id = workflow.getId();
        ScheduledFuture<?> future = scheduler.schedule(() -> fire(id), new CronTrigger(cron));
        scheduled.put(id, future);
        log.info("Scheduled workflow '{}' with cron '{}'", workflow.getName(), cron);
    }

    public void unregister(UUID workflowId) {
        ScheduledFuture<?> existing = scheduled.remove(workflowId);
        if (existing != null) {
            existing.cancel(false);
        }
    }

    private void fire(UUID workflowId) {
        try {
            WorkflowEntity workflow = workflows.findById(workflowId).orElse(null);
            if (workflow == null || !workflow.isEnabled()) {
                return;
            }
            ObjectNode payload = mapper.createObjectNode();
            payload.put("scheduledAt", OffsetDateTime.now().toString());
            triggers.trigger(workflow, payload);
        } catch (Exception e) {
            log.error("Cron trigger failed for workflow {}", workflowId, e);
        }
    }

    private static String cronExpressionOf(WorkflowEntity workflow) {
        JsonNode trigger = workflow.getTrigger();
        if (trigger == null) {
            return null;
        }
        JsonNode type = trigger.get("type");
        if (type == null || !TriggerDefinition.TYPE_CRON.equals(type.asText())) {
            return null;
        }
        JsonNode expression = trigger.get("expression");
        return expression == null ? null : expression.asText();
    }
}
