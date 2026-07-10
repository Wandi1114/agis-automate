package com.agis.engine.core;

import com.agis.common.queue.RunQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Polls the Redis run queue (blocking pop) and hands each run id to a worker pool.
 */
@Component
public class RunQueueListener implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(RunQueueListener.class);

    private final StringRedisTemplate redis;
    private final WorkflowRunner runner;
    private final int workers;

    private volatile boolean running = false;
    private Thread pollThread;
    private ExecutorService workerPool;

    public RunQueueListener(StringRedisTemplate redis, WorkflowRunner runner,
                            @Value("${agis.engine.workers:4}") int workers) {
        this.redis = redis;
        this.runner = runner;
        this.workers = workers;
    }

    @Override
    public void start() {
        running = true;
        workerPool = Executors.newFixedThreadPool(workers, r -> {
            Thread t = new Thread(r, "agis-engine-worker");
            t.setDaemon(true);
            return t;
        });
        pollThread = new Thread(this::pollLoop, "agis-run-queue-poller");
        pollThread.setDaemon(true);
        pollThread.start();
        log.info("Run queue listener started ({} workers, queue '{}')", workers, RunQueue.QUEUE_KEY);
    }

    private void pollLoop() {
        while (running) {
            try {
                UUID runId = RunQueue.poll(redis, Duration.ofSeconds(5));
                if (runId != null) {
                    log.debug("Dequeued run {}", runId);
                    workerPool.submit(() -> runner.run(runId));
                }
            } catch (Exception e) {
                if (running) {
                    log.error("Run queue poll failed, retrying in 2s: {}", e.getMessage());
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }
    }

    @Override
    public void stop() {
        running = false;
        if (workerPool != null) {
            workerPool.shutdown();
            try {
                workerPool.awaitTermination(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
