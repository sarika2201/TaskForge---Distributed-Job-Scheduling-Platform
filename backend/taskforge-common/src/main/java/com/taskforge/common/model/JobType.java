package com.taskforge.common.model;

/**
 * Allow-listed job handler types supported by TaskForge workers.
 * Arbitrary user-submitted code execution is strictly forbidden.
 */
public enum JobType {
    HTTP_WEBHOOK,
    WEBHOOK_DELIVERY,
    EMAIL_NOTIFICATION,
    DATA_SYNC,
    DATA_PROCESSING,
    REPORT_GENERATION,
    SYSTEM_CLEANUP,
    NOOP_TEST
}
