package com.taskforge.controlplane.service.job;

import org.springframework.http.HttpStatus;

/**
 * Domain exception for job management validation, ownership, not-found, and state conflicts.
 */
public class JobException extends RuntimeException {

    private final int status;
    private final String code;

    public JobException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status.value();
        this.code = code;
    }

    public static JobException notFound(String message) {
        return new JobException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", message);
    }

    public static JobException forbidden(String message) {
        return new JobException(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }

    public static JobException conflict(String code, String message) {
        return new JobException(HttpStatus.CONFLICT, code, message);
    }

    public static JobException badRequest(String code, String message) {
        return new JobException(HttpStatus.BAD_REQUEST, code, message);
    }

    public int getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
