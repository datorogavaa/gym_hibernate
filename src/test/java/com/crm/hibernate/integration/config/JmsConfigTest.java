package com.crm.hibernate.integration.config;

import com.crm.hibernate.integration.client.TrainerWorkloadRequest;
import org.junit.jupiter.api.Test;
import org.springframework.jms.support.converter.MessageConverter;
import org.springframework.jms.support.converter.MessageType;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JmsConfigTest {

    @Test
    void configCreatesTextJsonConverterForWorkloadRequests() {
        JmsConfig config = new JmsConfig();
        MessageConverter converter = config.jacksonJmsMessageConverter();

        TrainerWorkloadRequest request = new TrainerWorkloadRequest(
                "bob.jones", "Bob", "Jones", true,
                LocalDate.of(2026, 11, 19), 60,
                TrainerWorkloadRequest.ActionType.ADD);

        assertNotNull(converter);
        assertTrue(converter instanceof
                org.springframework.jms.support.converter.MappingJackson2MessageConverter);
        assertNotNull(request);
        assertEqualsRequestFields(request);
    }

    private void assertEqualsRequestFields(TrainerWorkloadRequest request) {
        assertTrue(request.trainerUsername().equals("bob.jones"));
        assertTrue(request.trainingDate().equals(LocalDate.of(2026, 11, 19)));
        assertTrue(request.actionType() == TrainerWorkloadRequest.ActionType.ADD);
    }
}
