package com.taskforge.controlplane.scheduler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodic scheduler poller that delegates due-job and due-retry claiming to
 * {@link SchedulerEngineService} using short, independent database transactions.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "taskforge.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class JobScheduler {

    private final SchedulerEngineService schedulerEngineService;

    @Scheduled(fixedDelayString = "${taskforge.scheduler.poll-interval-ms:1000}")
    public void pollDueWork() {
        int dispatched = schedulerEngineService.claimAndDispatchDueJobs();
        int retried = schedulerEngineService.claimAndPromoteDueRetries();
        int reclaimed = schedulerEngineService.reclaimExpiredWorkerLeases();
        if (dispatched > 0 || retried > 0 || reclaimed > 0) {
            log.debug("Scheduler tick completed: dispatchedJobs={}, promotedRetries={}, reclaimedLeases={}", dispatched, retried, reclaimed);
        }
    }
}
