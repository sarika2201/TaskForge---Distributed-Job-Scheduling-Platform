package com.taskforge.common.model;

/**
 * Allow-listed job handler types supported by TaskForge workers.
 * Arbitrary user-submitted code execution is strictly forbidden.
 */
public enum JobType {
    HTTP_WEBHOOK,
    EMAIL_NOTIFICATION,
    DATA_SYNC,
    REPORT_GENERATION,
    SYSTEM_CLEANUP,
    NOOP_TEST
}
