package com.taskforge.worker.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.event.ExecutionDispatchedEvent;
import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.JobType;
import com.taskforge.worker.execution.WorkerJobHandlerRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.WakeupException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/** Exercises consumer-group concurrency and progress after one worker stops. */
@Testcontainers(disabledWithoutDocker = true)
class WorkerConsumerGroupIntegrationTest {
    private static final String TOPIC = "taskforge.phase8.worker-test";
    @Container static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

    @Test
    void workersProcessDifferentJobsConcurrentlyAndContinueAfterPeerStops() throws Exception {
        Properties adminProperties = new Properties();
        adminProperties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (AdminClient admin = AdminClient.create(adminProperties)) {
            admin.createTopics(List.of(new NewTopic(TOPIC, 2, (short) 1))).all().get(10, TimeUnit.SECONDS);
        }
        String groupId = "phase8-workers-" + UUID.randomUUID();
        ObjectMapper mapper = new ObjectMapper();
        WorkerJobHandlerRegistry handlers = new WorkerJobHandlerRegistry();
        CountDownLatch bothExecuting = new CountDownLatch(2);
        CountDownLatch bothCompleted = new CountDownLatch(2);
        Set<String> completedBy = ConcurrentHashMap.newKeySet();
        AtomicReference<Throwable> workerError = new AtomicReference<>();
        TestWorker first = new TestWorker("worker-a", groupId, mapper, handlers, bothExecuting, bothCompleted, completedBy, workerError);
        TestWorker second = new TestWorker("worker-b", groupId, mapper, handlers, bothExecuting, bothCompleted, completedBy, workerError);
        first.start(); second.start();
        try {
            assertThat(first.awaitAssignment()).isTrue();
            assertThat(second.awaitAssignment()).isTrue();
            try (KafkaProducer<String, String> producer = producer()) {
                producer.send(record(0, "job-a", mapper)).get(10, TimeUnit.SECONDS);
                producer.send(record(1, "job-b", mapper)).get(10, TimeUnit.SECONDS);
            }
            assertThat(bothExecuting.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(bothCompleted.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(completedBy).contains("worker-a", "worker-b");
            assertThat(workerError.get()).isNull();

            first.stop();
            CountDownLatch failoverCompleted = new CountDownLatch(1);
            second.setAdditionalCompletion(failoverCompleted);
            try (KafkaProducer<String, String> producer = producer()) {
                producer.send(record(0, "job-c", mapper)).get(10, TimeUnit.SECONDS);
            }
            assertThat(failoverCompleted.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(workerError.get()).isNull();
        } finally {
            first.stop();
            second.stop();
        }
    }

    private ProducerRecord<String, String> record(int partition, String jobName, ObjectMapper mapper) throws Exception {
        UUID jobId = UUID.nameUUIDFromBytes(jobName.getBytes());
        ExecutionDispatchedEvent event = new ExecutionDispatchedEvent(UUID.randomUUID(), UUID.randomUUID(), jobId,
                JobType.DATA_PROCESSING, JobPriority.NORMAL, 0, 5,
                "{\"operation\":\"COUNT\",\"values\":[1,2,3]}", Instant.now());
        return new ProducerRecord<>(TOPIC, partition, jobName, mapper.writeValueAsString(event));
    }

    private KafkaProducer<String, String> producer() {
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.ACKS_CONFIG, "all");
        return new KafkaProducer<>(properties);
    }

    private static final class TestWorker {
        private final String id;
        private final KafkaConsumer<String, String> consumer;
        private final ObjectMapper mapper;
        private final WorkerJobHandlerRegistry handlers;
        private final CountDownLatch bothExecuting;
        private final CountDownLatch bothCompleted;
        private final Set<String> completedBy;
        private final AtomicReference<Throwable> workerError;
        private final CountDownLatch assigned = new CountDownLatch(1);
        private volatile CountDownLatch additionalCompletion;
        private volatile boolean running = true;
        private Thread thread;

        TestWorker(String id, String groupId, ObjectMapper mapper, WorkerJobHandlerRegistry handlers,
                CountDownLatch bothExecuting, CountDownLatch bothCompleted, Set<String> completedBy,
                AtomicReference<Throwable> workerError) {
            this.id = id; this.mapper = mapper; this.handlers = handlers;
            this.bothExecuting = bothExecuting; this.bothCompleted = bothCompleted;
            this.completedBy = completedBy; this.workerError = workerError;
            Properties properties = new Properties();
            properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
            properties.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
            properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
            properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
            properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
            properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
            this.consumer = new KafkaConsumer<>(properties);
        }

        void start() {
            thread = new Thread(this::run, id);
            thread.start();
        }

        boolean awaitAssignment() throws InterruptedException { return assigned.await(10, TimeUnit.SECONDS); }
        void setAdditionalCompletion(CountDownLatch latch) { additionalCompletion = latch; }

        void run() {
            try (consumer) {
                consumer.subscribe(List.of(TOPIC));
                while (running) {
                    var records = consumer.poll(Duration.ofMillis(200));
                    if (!consumer.assignment().isEmpty()) assigned.countDown();
                    for (var record : records) {
                        ExecutionDispatchedEvent event = mapper.readValue(record.value(), ExecutionDispatchedEvent.class);
                        var payload = mapper.readTree(event.payloadJson());
                        var result = handlers.execute(event.jobType(), payload);
                        completedBy.add(id);
                        if ("job-a".equals(record.key()) || "job-b".equals(record.key())) {
                            bothExecuting.countDown();
                            if (!bothExecuting.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Workers did not run concurrently");
                            bothCompleted.countDown();
                        }
                        if ("job-c".equals(record.key()) && additionalCompletion != null) additionalCompletion.countDown();
                        if (result.get("value").asInt() != 3) throw new IllegalStateException("Unexpected handler result");
                    }
                    if (!records.isEmpty()) consumer.commitSync();
                }
            } catch (WakeupException ignored) {
                // Expected when the test stops this simulated worker.
            } catch (Throwable ex) {
                if (running) workerError.compareAndSet(null, ex);
            }
        }

        void stop() throws InterruptedException {
            if (!running) return;
            running = false;
            consumer.wakeup();
            if (thread != null) thread.join(5000);
        }
    }
}
