package com.taskforge.common.constant;

import com.taskforge.common.model.JobPriority;
import java.util.Objects;

/**
 * Canonical Kafka topic names for TaskForge job dispatch.
 */
public final class KafkaTopics {

    public static final String JOBS_HIGH = "taskforge.jobs.high";
    public static final String JOBS_NORMAL = "taskforge.jobs.normal";
    public static final String JOBS_LOW = "taskforge.jobs.low";

    private KafkaTopics() {
    }

    /**
     * Resolves the Kafka topic corresponding to a job priority.
     */
    public static String topicForPriority(JobPriority priority) {
        Objects.requireNonNull(priority, "priority must not be null");
        return switch (priority) {
            case HIGH -> JOBS_HIGH;
            case NORMAL -> JOBS_NORMAL;
            case LOW -> JOBS_LOW;
        };
    }
}
