package com.crm.hibernate.exception;

public class WorkloadServiceUnavailableException extends RuntimeException {
    public WorkloadServiceUnavailableException(Throwable cause) {
        super("Workload service unavailable", cause);
    }
}
