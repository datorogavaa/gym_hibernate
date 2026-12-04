package com.crm.hibernate.controller;

import com.crm.hibernate.dto.TrainingRequestDto;
import com.crm.hibernate.restcontrollers.TrainingRestController;
import com.crm.hibernate.service.TrainingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Date;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TrainingRestControllerTest {

    @Mock
    private TrainingService trainingService;

    @InjectMocks
    private TrainingRestController trainingRestController;

    @Test
    void addTrainingReturnsOkAndDelegatesToService() {
        Date trainingDate = new Date();
        TrainingRequestDto request = new TrainingRequestDto(
                "alice.brown",
                "bob.jones",
                "Java Bootcamp",
                trainingDate,
                12.5
        );

        ResponseEntity<Void> response = trainingRestController.addTraining(request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(trainingService).addTraining(
                "alice.brown",
                "bob.jones",
                "Java Bootcamp",
                trainingDate,
                12.5
        );
    }

    @Test
    void getTrainerWorkloadReturnsServiceResponse() {
        Map<String, Object> workload = Map.of("trainerUsername", "bob.jones");
        when(trainingService.getTrainerWorkload("bob.jones")).thenReturn(workload);

        ResponseEntity<?> response =
                trainingRestController.getTrainerWorkload("bob.jones");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(workload, response.getBody());
    }

    @Test
    void getTrainerMonthlyHoursReturnsServiceResponse() {
        Map<String, Object> monthly = Map.of("total", 12L);
        when(trainingService.getTrainerMonthlyHours("bob.jones", 2026, 11))
                .thenReturn(monthly);

        ResponseEntity<?> response =
                trainingRestController.getTrainerMonthlyHours("bob.jones", 2026, 11);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(monthly, response.getBody());
    }
}
