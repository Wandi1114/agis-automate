package com.agis.common.queue;

import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.UUID;

/**
 * Contract for the run queue between workflow-service (producer) and
 * engine-service (consumer): a Redis list of workflow_run UUIDs.
 */
public final class RunQueue {

    public static final String QUEUE_KEY = "agis:runs:queue";

    private RunQueue() {
    }

    public static void enqueue(StringRedisTemplate redis, UUID runId) {
        redis.opsForList().leftPush(QUEUE_KEY, runId.toString());
    }

    /** Blocking pop; returns null when the timeout elapses with no work. */
    public static UUID poll(StringRedisTemplate redis, Duration timeout) {
        String value = redis.opsForList().rightPop(QUEUE_KEY, timeout);
        return value == null ? null : UUID.fromString(value);
    }
}
