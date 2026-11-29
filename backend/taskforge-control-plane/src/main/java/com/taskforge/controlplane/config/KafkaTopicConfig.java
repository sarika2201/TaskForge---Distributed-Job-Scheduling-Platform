package com.taskforge.controlplane.config;

import com.taskforge.common.constant.KafkaTopics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Declares TaskForge priority Kafka topics on startup.
 */
@Configuration
public class KafkaTopicConfig {

    @Bean
    public NewTopic highPriorityJobsTopic(
            @Value("${taskforge.kafka.topics.high-partitions:6}") int partitions,
            @Value("${taskforge.kafka.topics.replication-factor:1}") short replicationFactor) {
        return TopicBuilder.name(KafkaTopics.JOBS_HIGH)
                .partitions(partitions)
                .replicas(replicationFactor)
                .build();
    }

    @Bean
    public NewTopic normalPriorityJobsTopic(
            @Value("${taskforge.kafka.topics.normal-partitions:6}") int partitions,
            @Value("${taskforge.kafka.topics.replication-factor:1}") short replicationFactor) {
        return TopicBuilder.name(KafkaTopics.JOBS_NORMAL)
                .partitions(partitions)
                .replicas(replicationFactor)
                .build();
    }

    @Bean
    public NewTopic lowPriorityJobsTopic(
            @Value("${taskforge.kafka.topics.low-partitions:3}") int partitions,
            @Value("${taskforge.kafka.topics.replication-factor:1}") short replicationFactor) {
        return TopicBuilder.name(KafkaTopics.JOBS_LOW)
                .partitions(partitions)
                .replicas(replicationFactor)
                .build();
    }
}
