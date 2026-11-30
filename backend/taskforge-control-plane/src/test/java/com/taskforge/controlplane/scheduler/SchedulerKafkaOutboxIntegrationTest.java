package com.taskforge.controlplane.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.constant.KafkaTopics;
import com.taskforge.common.event.ExecutionDispatchedEvent;
import com.taskforge.common.model.OutboxEventStatus;
import com.taskforge.controlplane.domain.statemachine.ExecutionStateMachine;
import com.taskforge.controlplane.repository.DeadLetterJobRepository;
import com.taskforge.controlplane.repository.JobExecutionRepository;
import com.taskforge.controlplane.repository.JobRepository;
import com.taskforge.controlplane.repository.OutboxEventRepository;
import com.taskforge.controlplane.repository.UserRepository;
import com.taskforge.controlplane.service.job.ScheduleCalculator;
import com.taskforge.controlplane.service.kafka.OutboxRelay;
import com.taskforge.controlplane.service.kafka.OutboxClaimService;
import com.taskforge.controlplane.support.TestDataFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** Verifies a due database job is written to the transactional outbox and delivered to Kafka. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
class SchedulerKafkaOutboxIntegrationTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    @Container static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired UserRepository users;
    @Autowired JobRepository jobs;
    @Autowired JobExecutionRepository executions;
    @Autowired OutboxEventRepository outbox;
    @Autowired DeadLetterJobRepository deadLetters;
    @PersistenceContext EntityManager entityManager;

    @Test
    void scheduledExecutionIsPublishedWithItsStableEventId() throws Exception {
        Properties adminProps = new Properties();
        adminProps.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (AdminClient admin = AdminClient.create(adminProps)) {
            admin.createTopics(List.of(new NewTopic(KafkaTopics.JOBS_HIGH, 1, (short) 1),
                    new NewTopic(KafkaTopics.JOBS_NORMAL, 1, (short) 1),
                    new NewTopic(KafkaTopics.JOBS_LOW, 1, (short) 1))).all().get(10, TimeUnit.SECONDS);
        }

        var user = users.saveAndFlush(TestDataFactory.createUser());
        jobs.saveAndFlush(TestDataFactory.createDueJob(user));
        SchedulerProperties schedulerProperties = new SchedulerProperties();
        schedulerProperties.setBatchSize(10);
        SchedulerEngineService scheduler = new SchedulerEngineService(jobs, executions, outbox, deadLetters,
                new ScheduleCalculator(), new ExecutionStateMachine(), schedulerProperties, new ObjectMapper());
        assertThat(scheduler.claimAndDispatchDueJobs()).isEqualTo(1);
        var queued = executions.findAll().getFirst();
        var pendingEvent = outbox.findAll().getFirst();

        Map<String, Object> producerProps = Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.ACKS_CONFIG, "all",
                ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        var producerFactory = new DefaultKafkaProducerFactory<String, String>(producerProps);
        KafkaTemplate<String, String> template = new KafkaTemplate<>(producerFactory);
        new OutboxRelay(new OutboxClaimService(outbox), template).publishPending();
        producerFactory.destroy();

        entityManager.refresh(pendingEvent);
        assertThat(pendingEvent.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
        Properties consumerProps = new Properties();
        consumerProps.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        consumerProps.put(ConsumerConfig.GROUP_ID_CONFIG, "scheduler-outbox-test-" + UUID.randomUUID());
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        consumerProps.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(consumerProps)) {
            consumer.subscribe(List.of(KafkaTopics.JOBS_HIGH, KafkaTopics.JOBS_NORMAL, KafkaTopics.JOBS_LOW));
            ExecutionDispatchedEvent event = null;
            Instant deadline = Instant.now().plusSeconds(15);
            while (event == null && Instant.now().isBefore(deadline)) {
                var records = consumer.poll(Duration.ofMillis(500));
                if (!records.isEmpty()) event = new ObjectMapper().readValue(records.iterator().next().value(), ExecutionDispatchedEvent.class);
            }
            assertThat(event).isNotNull();
            assertThat(event.executionId()).isEqualTo(queued.getId());
            assertThat(event.jobId()).isEqualTo(queued.getJob().getId());
            assertThat(event.eventId()).isEqualTo(pendingEvent.getId());
        }
    }
}
