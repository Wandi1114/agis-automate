package com.agis.workflow.run;

import com.agis.common.entity.StepRunEntity;
import com.agis.common.entity.WorkflowRunEntity;
import com.agis.common.repo.StepRunRepository;
import com.agis.common.repo.WorkflowRunRepository;
import com.agis.workflow.api.ApiExceptionHandler.NotFoundException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/runs")
public class RunQueryController {

    private final WorkflowRunRepository runs;
    private final StepRunRepository stepRuns;

    public RunQueryController(WorkflowRunRepository runs, StepRunRepository stepRuns) {
        this.runs = runs;
        this.stepRuns = stepRuns;
    }

    public record RunDetail(WorkflowRunEntity run, List<StepRunEntity> steps) {
    }

    @GetMapping
    public List<WorkflowRunEntity> list(@RequestParam(required = false) UUID workflowId) {
        return workflowId == null
                ? runs.findTop100ByOrderByCreatedAtDesc()
                : runs.findTop100ByWorkflowIdOrderByCreatedAtDesc(workflowId);
    }

    @GetMapping("/{id}")
    public RunDetail get(@PathVariable UUID id) {
        WorkflowRunEntity run = runs.findById(id)
                .orElseThrow(() -> new NotFoundException("Run " + id + " not found"));
        return new RunDetail(run, stepRuns.findByWorkflowRunIdOrderByStartedAtAsc(id));
    }
}
