package com.agis.common.repo;

import com.agis.common.entity.WorkflowRunEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WorkflowRunRepository extends JpaRepository<WorkflowRunEntity, UUID> {

    List<WorkflowRunEntity> findTop100ByWorkflowIdOrderByCreatedAtDesc(UUID workflowId);

    List<WorkflowRunEntity> findTop100ByOrderByCreatedAtDesc();
}
