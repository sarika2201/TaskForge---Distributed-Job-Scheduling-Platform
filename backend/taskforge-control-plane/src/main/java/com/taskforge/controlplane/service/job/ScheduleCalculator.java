package com.taskforge.controlplane.service.job;

import com.taskforge.common.model.ScheduleType;
import com.taskforge.controlplane.entity.embedded.JobSchedule;
import com.taskforge.controlplane.scheduler.MissedWindowPolicy;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

/**
 * Validates job schedule configurations and computes {@code nextRunAt} timestamps.
 */
@Component
public class ScheduleCalculator {

    public JobSchedule buildAndValidate(
            ScheduleType scheduleType,
            String cronExpression,
            Integer intervalSeconds,
            String timezone,
            Instant requestedNextRunAt,
            Instant referenceTime) {
        if (scheduleType == null) {
            throw JobException.badRequest("INVALID_SCHEDULE", "scheduleType is required");
        }

        String resolvedTimezone = (timezone == null || timezone.isBlank()) ? "UTC" : timezone.trim();
        ZoneId zoneId = parseZoneId(resolvedTimezone);

        return switch (scheduleType) {
            case CRON -> {
                String normalizedCron = normalizeAndValidateCron(cronExpression);
                Instant nextRun = computeNextCronRun(normalizedCron, zoneId, referenceTime);
                yield JobSchedule.builder()
                        .scheduleType(ScheduleType.CRON)
                        .cronExpression(normalizedCron)
                        .intervalSeconds(null)
                        .timezone(resolvedTimezone)
                        .nextRunAt(nextRun)
                        .build();
            }
            case INTERVAL -> {
                if (intervalSeconds == null || intervalSeconds < 1) {
                    throw JobException.badRequest("INVALID_SCHEDULE",
                            "intervalSeconds must be a positive integer for INTERVAL schedules");
                }
                yield JobSchedule.builder()
                        .scheduleType(ScheduleType.INTERVAL)
                        .cronExpression(null)
                        .intervalSeconds(intervalSeconds)
                        .timezone(resolvedTimezone)
                        .nextRunAt(referenceTime.plusSeconds(intervalSeconds))
                        .build();
            }
            case ONCE -> {
                Instant nextRun = requestedNextRunAt != null ? requestedNextRunAt : referenceTime;
                yield JobSchedule.builder()
                        .scheduleType(ScheduleType.ONCE)
                        .cronExpression(null)
                        .intervalSeconds(null)
                        .timezone(resolvedTimezone)
                        .nextRunAt(nextRun)
                        .build();
            }
        };
    }

    public Instant computeNextRunForResume(JobSchedule schedule, Instant referenceTime) {
        return switch (schedule.getScheduleType()) {
            case CRON -> {
                ZoneId zoneId = parseZoneId(schedule.getTimezone());
                yield computeNextCronRun(schedule.getCronExpression(), zoneId, referenceTime);
            }
            case INTERVAL -> referenceTime.plusSeconds(schedule.getIntervalSeconds());
            case ONCE -> {
                Instant existing = schedule.getNextRunAt();
                yield (existing != null && existing.isAfter(referenceTime)) ? existing : referenceTime;
            }
        };
    }

    /**
     * Computes the next run timestamp after a scheduled slot has been claimed for dispatch.
     * Returns {@code null} for {@link ScheduleType#ONCE} jobs, which should transition to {@code COMPLETED}.
     */
    public Instant computeNextRunAfterDispatch(
            JobSchedule schedule,
            Instant scheduledSlot,
            Instant now,
            MissedWindowPolicy policy) {
        Instant anchor = policy == MissedWindowPolicy.CATCH_UP_SEQUENTIAL
                ? scheduledSlot
                : (scheduledSlot.isAfter(now) ? scheduledSlot : now);

        return switch (schedule.getScheduleType()) {
            case ONCE -> null;
            case CRON -> {
                ZoneId zoneId = parseZoneId(schedule.getTimezone());
                yield computeNextCronRun(schedule.getCronExpression(), zoneId, anchor);
            }
            case INTERVAL -> anchor.plusSeconds(schedule.getIntervalSeconds());
        };
    }

    private ZoneId parseZoneId(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (DateTimeException ex) {
            throw JobException.badRequest("INVALID_TIMEZONE", "Unknown timezone: " + timezone);
        }
    }

    private String normalizeAndValidateCron(String rawCron) {
        if (rawCron == null || rawCron.isBlank()) {
            throw JobException.badRequest("INVALID_SCHEDULE",
                    "cronExpression is required for CRON schedules");
        }
        String trimmed = rawCron.trim().replaceAll("\\s+", " ");
        String[] fields = trimmed.split(" ");
        String springCron = fields.length == 5 ? "0 " + trimmed : trimmed;
        try {
            CronExpression.parse(springCron);
            return springCron;
        } catch (IllegalArgumentException ex) {
            throw JobException.badRequest("INVALID_CRON_EXPRESSION",
                    "Invalid cron expression: " + ex.getMessage());
        }
    }

    private Instant computeNextCronRun(String cronExpression, ZoneId zoneId, Instant referenceTime) {
        CronExpression parsed = CronExpression.parse(cronExpression);
        ZonedDateTime next = parsed.next(ZonedDateTime.ofInstant(referenceTime, zoneId));
        if (next == null) {
            throw JobException.badRequest("INVALID_CRON_EXPRESSION",
                    "Cron expression does not produce a future execution time");
        }
        return next.toInstant();
    }
}
