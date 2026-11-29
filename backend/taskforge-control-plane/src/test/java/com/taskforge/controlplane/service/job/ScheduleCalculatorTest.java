package com.taskforge.controlplane.service.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.taskforge.common.model.ScheduleType;
import com.taskforge.controlplane.entity.embedded.JobSchedule;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ScheduleCalculatorTest {

    private final ScheduleCalculator calculator = new ScheduleCalculator();
    private final Instant now = Instant.parse("2026-11-29T10:00:00Z");

    @Test
    void buildsValidSixFieldCronScheduleWithTimezone() {
        JobSchedule schedule = calculator.buildAndValidate(
                ScheduleType.CRON, "0 30 12 * * *", 60, "Asia/Kolkata", null, now);

        assertThat(schedule.getScheduleType()).isEqualTo(ScheduleType.CRON);
        assertThat(schedule.getCronExpression()).isEqualTo("0 30 12 * * *");
        assertThat(schedule.getIntervalSeconds()).isNull();
        assertThat(schedule.getTimezone()).isEqualTo("Asia/Kolkata");
        assertThat(schedule.getNextRunAt()).isAfter(now);
    }

    @Test
    void normalizesFiveFieldCronExpression() {
        JobSchedule schedule = calculator.buildAndValidate(
                ScheduleType.CRON, "*/15 * * * *", null, null, null, now);

        assertThat(schedule.getCronExpression()).isEqualTo("0 */15 * * * *");
        assertThat(schedule.getTimezone()).isEqualTo("UTC");
        assertThat(schedule.getNextRunAt()).isEqualTo(Instant.parse("2026-11-29T10:15:00Z"));
    }

    @Test
    void rejectsMissingOrInvalidCronAndTimezone() {
        assertThatThrownBy(() -> calculator.buildAndValidate(
                ScheduleType.CRON, "  ", null, "UTC", null, now))
                .isInstanceOf(JobException.class)
                .hasMessageContaining("cronExpression");

        assertThatThrownBy(() -> calculator.buildAndValidate(
                ScheduleType.CRON, "not-a-cron", null, "UTC", null, now))
                .isInstanceOf(JobException.class)
                .hasMessageContaining("Invalid cron");

        assertThatThrownBy(() -> calculator.buildAndValidate(
                ScheduleType.CRON, "0 * * * * *", null, "Mars/Olympus", null, now))
                .isInstanceOf(JobException.class)
                .hasMessageContaining("Unknown timezone");
    }

    @Test
    void buildsIntervalScheduleAndRejectsNonPositiveInterval() {
        JobSchedule schedule = calculator.buildAndValidate(
                ScheduleType.INTERVAL, "0 * * * * *", 120, "UTC", null, now);

        assertThat(schedule.getScheduleType()).isEqualTo(ScheduleType.INTERVAL);
        assertThat(schedule.getCronExpression()).isNull();
        assertThat(schedule.getIntervalSeconds()).isEqualTo(120);
        assertThat(schedule.getNextRunAt()).isEqualTo(now.plusSeconds(120));

        assertThatThrownBy(() -> calculator.buildAndValidate(
                ScheduleType.INTERVAL, null, 0, "UTC", null, now))
                .isInstanceOf(JobException.class)
                .hasMessageContaining("intervalSeconds");
    }

    @Test
    void buildsOnceScheduleAndComputesResumeTimestamps() {
        Instant target = Instant.parse("2026-11-29T11:00:00Z");
        JobSchedule once = calculator.buildAndValidate(
                ScheduleType.ONCE, null, null, "UTC", target, now);

        assertThat(once.getNextRunAt()).isEqualTo(target);
        assertThat(calculator.computeNextRunForResume(once, now)).isEqualTo(target);

        Instant pastOnce = Instant.parse("2026-11-29T09:00:00Z");
        once.setNextRunAt(pastOnce);
        assertThat(calculator.computeNextRunForResume(once, now)).isEqualTo(now);
    }
}
