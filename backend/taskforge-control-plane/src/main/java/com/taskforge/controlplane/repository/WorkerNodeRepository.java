package com.taskforge.controlplane.repository;

import com.taskforge.common.model.WorkerStatus;
import com.taskforge.controlplane.entity.WorkerNode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

/**
 * Repository for WorkerNode entity.
 *
 * findByStatus(UP) is used by the dispatcher to find healthy workers available to claim jobs.
 * findByLastHeartbeatAtBefore is used by the worker-eviction process: a worker that hasn't
 * sent a heartbeat recently is presumed dead and can be marked DOWN so its leases are reclaimed.
 */
@Repository
public interface WorkerNodeRepository extends JpaRepository<WorkerNode, String> {

    List<WorkerNode> findByStatus(WorkerStatus status);

    List<WorkerNode> findByLastHeartbeatAtBefore(Instant threshold);
}
