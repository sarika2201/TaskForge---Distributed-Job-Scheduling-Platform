package com.taskforge.controlplane.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.taskforge.common.model.JobStatus;
import com.taskforge.controlplane.entity.AuthSession;
import com.taskforge.controlplane.entity.Job;
import com.taskforge.controlplane.entity.User;
import com.taskforge.controlplane.support.TestDataFactory;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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
}
