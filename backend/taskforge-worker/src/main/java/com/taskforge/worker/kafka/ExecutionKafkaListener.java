package com.taskforge.worker.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.constant.KafkaTopics;
import com.taskforge.common.event.ExecutionDispatchedEvent;
import com.taskforge.worker.execution.WorkerExecutionProcessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.retry.annotation.Backoff;
import org.springframework.stereotype.Component;

/** Separate consumer groups per priority let each tier make progress under load. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExecutionKafkaListener {
    private final ObjectMapper mapper;
    private final WorkerExecutionProcessor processor;

    @RetryableTopic(attempts = "${taskforge.worker.kafka.attempts:4}",
            backoff = @Backoff(delay = 1000, multiplier = 2.0), dltTopicSuffix = ".DLT")
    @KafkaListener(topics = KafkaTopics.JOBS_HIGH, groupId = "${taskforge.worker.group-id:taskforge-workers}-high", concurrency = "${taskforge.worker.listener-concurrency:1}")
    public void high(String payload, Acknowledgment acknowledgment) throws Exception { receive(payload, acknowledgment); }

    @RetryableTopic(attempts = "${taskforge.worker.kafka.attempts:4}",
            backoff = @Backoff(delay = 1000, multiplier = 2.0), dltTopicSuffix = ".DLT")
    @KafkaListener(topics = KafkaTopics.JOBS_NORMAL, groupId = "${taskforge.worker.group-id:taskforge-workers}-normal", concurrency = "${taskforge.worker.listener-concurrency:1}")
    public void normal(String payload, Acknowledgment acknowledgment) throws Exception { receive(payload, acknowledgment); }

    @RetryableTopic(attempts = "${taskforge.worker.kafka.attempts:4}",
            backoff = @Backoff(delay = 1000, multiplier = 2.0), dltTopicSuffix = ".DLT")
    @KafkaListener(topics = KafkaTopics.JOBS_LOW, groupId = "${taskforge.worker.group-id:taskforge-workers}-low", concurrency = "${taskforge.worker.listener-concurrency:1}")
    public void low(String payload, Acknowledgment acknowledgment) throws Exception { receive(payload, acknowledgment); }

    private void receive(String raw, Acknowledgment acknowledgment) throws Exception {
        ExecutionDispatchedEvent event = mapper.readValue(raw, ExecutionDispatchedEvent.class);
        processor.process(event);
        acknowledgment.acknowledge();
    }

    @DltHandler
    public void deadLetter(String raw, Acknowledgment acknowledgment) {
        // Spring Kafka has already persisted the exhausted record to the topic-specific .DLT.
        log.error("Execution event moved to Kafka DLT for operator review");
        acknowledgment.acknowledge();
    }
}
