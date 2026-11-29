package com.taskforge.common.constant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.taskforge.common.model.JobPriority;
import org.junit.jupiter.api.Test;

class KafkaTopicsTest {

    @Test
    void mapsEveryPriorityToDedicatedTopic() {
        assertEquals(KafkaTopics.JOBS_HIGH, KafkaTopics.topicForPriority(JobPriority.HIGH));
        assertEquals(KafkaTopics.JOBS_NORMAL, KafkaTopics.topicForPriority(JobPriority.NORMAL));
        assertEquals(KafkaTopics.JOBS_LOW, KafkaTopics.topicForPriority(JobPriority.LOW));
    }

    @Test
    void rejectsNullPriority() {
        assertThrows(NullPointerException.class, () -> KafkaTopics.topicForPriority(null));
    }
}
