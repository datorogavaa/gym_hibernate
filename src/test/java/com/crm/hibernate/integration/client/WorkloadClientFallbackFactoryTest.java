package com.crm.hibernate.integration.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;

class WorkloadClientFallbackFactoryTest {

    private final WorkloadClient client =
            new WorkloadClientFallbackFactory().create(new RuntimeException("offline"));

    @Test
    void getWorkloadThrowsWhenWorkloadServiceIsUnavailable() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> client.getWorkload("bob.jones"));

        assertEquals("Workload service unavailable", exception.getMessage());
    }

    @Test
    void getMonthlyHoursThrowsWhenWorkloadServiceIsUnavailable() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> client.getMonthlyHours("bob.jones", 2026, 11));

        assertEquals("Workload service unavailable", exception.getMessage());
    }
}
