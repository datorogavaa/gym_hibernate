package com.crm.hibernate.integration.client;

import com.crm.hibernate.exception.WorkloadServiceUnavailableException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorkloadClientFallbackFactoryTest {

    private final WorkloadClient client =
            new WorkloadClientFallbackFactory().create(new RuntimeException("offline"));

    @Test
    void getWorkloadReportsServiceUnavailable() {
        WorkloadServiceUnavailableException ex = assertThrows(WorkloadServiceUnavailableException.class,
                () -> client.getWorkload("bob.jones"));
        assertEquals("Workload service unavailable", ex.getMessage());
    }

    @Test
    void getMonthlyHoursReportsServiceUnavailable() {
        WorkloadServiceUnavailableException ex = assertThrows(WorkloadServiceUnavailableException.class,
                () -> client.getMonthlyHours("bob.jones", 2026, 11));
        assertEquals("Workload service unavailable", ex.getMessage());
    }
}
