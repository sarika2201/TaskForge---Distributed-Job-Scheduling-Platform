package com.taskforge.common.model;

/**
 * Retry delay calculation strategies after execution failures or timeouts.
 */
public enum BackoffStrategy {
    FIXED,
    EXPONENTIAL,
    EXPONENTIAL_JITTER
}
