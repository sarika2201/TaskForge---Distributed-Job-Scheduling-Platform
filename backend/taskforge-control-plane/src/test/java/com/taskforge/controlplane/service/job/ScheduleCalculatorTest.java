package com.taskforge.controlplane.service.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.taskforge.common.model.ScheduleType;
import com.taskforge.controlplane.entity.embedded.JobSchedule;
import com.taskforge.controlplane.scheduler.MissedWindowPolicy;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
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

    @Test
    void computesCronAcrossDaylightSavingGapInConfiguredTimezone() {
        Instant beforeSpringForward = Instant.parse("2026-03-08T06:59:00Z");

        JobSchedule schedule = calculator.buildAndValidate(
                ScheduleType.CRON, "30 2 * * *", null, "America/New_York", null, beforeSpringForward);

        // 02:30 does not exist on the spring-forward date. Spring cron moves to the next
        // valid matching local date rather than inventing an instant in the DST gap.
        ZonedDateTime actual = schedule.getNextRunAt().atZone(ZoneId.of("America/New_York"));
        assertThat(actual.toLocalDate().toString()).isEqualTo("2026-03-09");
        assertThat(actual.getHour()).isEqualTo(2);
        assertThat(actual.getMinute()).isEqualTo(30);
    }

    @Test
    void computesCronAcrossDaylightSavingOverlapInConfiguredTimezone() {
        Instant beforeFallBack = Instant.parse("2026-11-01T04:00:00Z");

        JobSchedule schedule = calculator.buildAndValidate(
                ScheduleType.CRON, "30 1 * * *", null, "America/New_York", null, beforeFallBack);

        assertThat(schedule.getNextRunAt()).isEqualTo(Instant.parse("2026-11-01T05:30:00Z"));
        Instant next = calculator.computeNextRunAfterDispatch(
                schedule,
                schedule.getNextRunAt(),
                schedule.getNextRunAt(),
                MissedWindowPolicy.FIRE_ONCE_AND_ADVANCE);
        // The repeated 01:30 local time occurs twice and CronExpression returns both instants.
        assertThat(next).isEqualTo(Instant.parse("2026-11-01T06:30:00Z"));
    }

    @Test
    void appliesDocumentedMissedWindowPoliciesForRecurringSchedules() {
        JobSchedule interval = calculator.buildAndValidate(
                ScheduleType.INTERVAL, null, 60, "UTC", null, now);
        Instant missedSlot = now.minusSeconds(180);

        assertThat(calculator.computeNextRunAfterDispatch(
                interval, missedSlot, now, MissedWindowPolicy.FIRE_ONCE_AND_ADVANCE))
                .isEqualTo(now.plusSeconds(60));
        assertThat(calculator.computeNextRunAfterDispatch(
                interval, missedSlot, now, MissedWindowPolicy.CATCH_UP_SEQUENTIAL))
                .isEqualTo(missedSlot.plusSeconds(60));
    }
}
