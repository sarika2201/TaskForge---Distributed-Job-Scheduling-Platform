package com.taskforge.controlplane.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.taskforge.common.model.JobStatus;
import com.taskforge.controlplane.entity.AuthSession;
import com.taskforge.controlplane.entity.Job;
import com.taskforge.controlplane.entity.JobExecution;
import com.taskforge.controlplane.entity.User;
import com.taskforge.controlplane.support.TestDataFactory;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
class PersistenceRepositoryIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void configurePostgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private AuthSessionRepository authSessionRepository;

    @Autowired
    private JobExecutionRepository jobExecutionRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void flywaySchemaPersistsRelationshipsAndSupportsPagedQueries() {
        User user = userRepository.saveAndFlush(TestDataFactory.createUser());
        AuthSession session = authSessionRepository.saveAndFlush(
                new AuthSession(user, "0".repeat(64), Instant.now().plus(1, ChronoUnit.DAYS)));
        Job job = TestDataFactory.createDueJob(user);
        jobRepository.saveAndFlush(job);

        var page = jobRepository.findByCreatedById(user.getId(), PageRequest.of(0, 10));
        var dueJobs = jobRepository.findDueJobs(JobStatus.ACTIVE, Instant.now(), PageRequest.of(0, 10));

        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getContent()).extracting(Job::getId).containsExactly(job.getId());
        assertThat(dueJobs).extracting(Job::getId).contains(job.getId());
        assertThat(authSessionRepository.findActiveSessionWithUser(session.getId(), Instant.now()))
                .get().extracting(activeSession -> activeSession.getUser().getId()).isEqualTo(user.getId());
    }

    @Test
    void databaseRejectsDuplicateScheduledExecutionSlot() {
        User user = userRepository.saveAndFlush(TestDataFactory.createUser());
        Job job = jobRepository.saveAndFlush(TestDataFactory.createDueJob(user));
        String slotKey = "sched:" + job.getId() + ":1795946400";

        JobExecution first = TestDataFactory.createJobExecution(job);
        first.setIdempotencyKey(slotKey);
        jobExecutionRepository.saveAndFlush(first);

        JobExecution duplicate = TestDataFactory.createJobExecution(job);
        duplicate.setIdempotencyKey(slotKey);
        assertThatThrownBy(() -> jobExecutionRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentSchedulerTransactionsClaimDifferentDueJobs() throws Exception {
        User user = userRepository.saveAndFlush(TestDataFactory.createUser());
        jobRepository.saveAndFlush(TestDataFactory.createDueJob(user));
        jobRepository.saveAndFlush(TestDataFactory.createDueJob(user));

        Instant now = Instant.now();
        CountDownLatch firstClaimed = new CountDownLatch(1);
        CountDownLatch bothClaimed = new CountDownLatch(2);
        CountDownLatch releaseTransactions = new CountDownLatch(1);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        try {
            Future<List<Job>> first = pool.submit(() -> claimAndHold(transaction, now,
                    firstClaimed, bothClaimed, releaseTransactions));
            assertThat(firstClaimed.await(5, TimeUnit.SECONDS)).isTrue();

            Future<List<Job>> second = pool.submit(() -> claimAndHold(transaction, now,
                    new CountDownLatch(0), bothClaimed, releaseTransactions));
            assertThat(bothClaimed.await(5, TimeUnit.SECONDS)).isTrue();
            releaseTransactions.countDown();

            List<Job> firstBatch = first.get(5, TimeUnit.SECONDS);
            List<Job> secondBatch = second.get(5, TimeUnit.SECONDS);
            assertThat(firstBatch).hasSize(1);
            assertThat(secondBatch).hasSize(1);
            assertThat(firstBatch.getFirst().getId()).isNotEqualTo(secondBatch.getFirst().getId());
        } finally {
            releaseTransactions.countDown();
            pool.shutdownNow();
        }
    }

    private List<Job> claimAndHold(
            TransactionTemplate transaction,
            Instant now,
            CountDownLatch claimedSignal,
            CountDownLatch bothClaimed,
            CountDownLatch release) {
        return transaction.execute(status -> {
            List<Job> claimed = jobRepository.claimDueJobs(now, 1);
            claimedSignal.countDown();
            bothClaimed.countDown();
            try {
                if (!release.await(Duration.ofSeconds(5).toMillis(), TimeUnit.MILLISECONDS)) {
                    throw new IllegalStateException("Timed out waiting to release scheduler claim transaction");
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while holding scheduler claim transaction", ex);
            }
            return claimed;
        });
    }
}
