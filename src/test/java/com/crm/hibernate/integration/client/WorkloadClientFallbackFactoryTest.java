package com.crm.hibernate.integration.client;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.crm.hibernate.exception.WorkloadServiceUnavailableException;

class WorkloadClientFallbackFactoryTest {

    private final WorkloadClient client =
            new WorkloadClientFallbackFactory().create(new RuntimeException("offline"));

    @Test
    void getWorkloadReturnsFallbackResponse() {
        WorkloadServiceUnavailableException exception = assertThrows(
                WorkloadServiceUnavailableException.class,
                () -> client.getWorkload("bob.jones"));
        assertTrue(exception.getMessage().contains("Workload"));
    }

    @Test
    void getMonthlyHoursReturnsZeroFallbackResponse() {
        assertThrows(
                WorkloadServiceUnavailableException.class,
                () -> client.getMonthlyHours("bob.jones", 2026, 11));
    }
}
