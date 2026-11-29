package com.taskforge.controlplane.repository;

import com.taskforge.controlplane.entity.WorkerHeartbeat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Repository for WorkerHeartbeat entity.
 *
 * WorkerHeartbeats are time-series records of a worker's status pings.
 * We only expose a "last 10 heartbeats" query here — for deeper analysis,
 * the raw table can be queried directly (e.g. by Grafana over PostgreSQL datasource).
 *
 * Top10 is enough to determine if a worker is consistently healthy or flapping.
 */
@Repository
public interface WorkerHeartbeatRepository extends JpaRepository<WorkerHeartbeat, Long> {

    List<WorkerHeartbeat> findTop10ByWorkerWorkerIdOrderByBeatAtDesc(String workerId);
}
