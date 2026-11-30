package com.taskforge.controlplane.service.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.constant.KafkaTopics;
import com.taskforge.common.event.ExecutionDispatchedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Consumes the scheduler's outbox dispatch events and starts persisted executions. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExecutionDispatchListener {
    private final ObjectMapper mapper;
    private final JobExecutionEngine engine;

    @KafkaListener(topics = {KafkaTopics.JOBS_HIGH, KafkaTopics.JOBS_NORMAL, KafkaTopics.JOBS_LOW},
            groupId = "${taskforge.execution.consumer-group:taskforge-execution-engine}")
    public void onDispatch(String payload) throws Exception {
        ExecutionDispatchedEvent event = mapper.readValue(payload, ExecutionDispatchedEvent.class);
        log.info("Starting dispatched execution {} for job {}", event.executionId(), event.jobId());
        engine.execute(event.executionId());
    }
}
