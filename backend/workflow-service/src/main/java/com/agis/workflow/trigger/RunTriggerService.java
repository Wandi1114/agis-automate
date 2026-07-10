package com.agis.workflow.trigger;

import com.agis.common.entity.WorkflowEntity;
import com.agis.common.entity.WorkflowRunEntity;
import com.agis.common.queue.RunQueue;
import com.agis.common.repo.WorkflowRunRepository;
import com.agis.workflow.api.ApiExceptionHandler.ConflictException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Creates a QUEUED workflow_run row and pushes its id onto the Redis run queue,
 * where engine-service picks it up. All trigger types (manual, webhook, cron) end here.
 */
@Service
public class RunTriggerService {

    private final WorkflowRunRepository runs;
    private final StringRedisTemplate redis;

    public RunTriggerService(WorkflowRunRepository runs, StringRedisTemplate redis) {
        this.runs = runs;
        this.redis = redis;
    }

    public UUID trigger(WorkflowEntity workflow, JsonNode payload) {
        if (!workflow.isEnabled()) {
            throw new ConflictException("Workflow '" + workflow.getName() + "' is disabled");
        }
        WorkflowRunEntity run = new WorkflowRunEntity();
        run.setId(UUID.randomUUID());
        run.setWorkflowId(workflow.getId());
        run.setStatus(WorkflowRunEntity.STATUS_QUEUED);
        run.setTriggerPayload(payload);
        runs.save(run);
        RunQueue.enqueue(redis, run.getId());
        return run.getId();
    }
}
