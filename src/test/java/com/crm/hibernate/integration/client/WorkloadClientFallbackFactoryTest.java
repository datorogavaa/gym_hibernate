package com.crm.hibernate.integration.client;

import com.crm.hibernate.exception.WorkloadServiceUnavailableException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;

class WorkloadClientFallbackFactoryTest {

    private final WorkloadClient client =
            new WorkloadClientFallbackFactory().create(new RuntimeException("offline"));

    @Test
    void getWorkloadThrowsWhenWorkloadServiceIsUnavailable() {
        WorkloadServiceUnavailableException exception = assertThrows(
                WorkloadServiceUnavailableException.class,
                () -> client.getWorkload("bob.jones"));

        assertEquals("Workload service unavailable", exception.getMessage());
    }

    @Test
    void getMonthlyHoursThrowsWhenWorkloadServiceIsUnavailable() {
        WorkloadServiceUnavailableException exception = assertThrows(
                WorkloadServiceUnavailableException.class,
                () -> client.getMonthlyHours("bob.jones", 2026, 11));

        assertEquals("Workload service unavailable", exception.getMessage());
    }
}
