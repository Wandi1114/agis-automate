package com.agis.common.repo;

import com.agis.common.entity.StepRunEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface StepRunRepository extends JpaRepository<StepRunEntity, UUID> {

    List<StepRunEntity> findByWorkflowRunIdOrderByStartedAtAsc(UUID workflowRunId);
}
