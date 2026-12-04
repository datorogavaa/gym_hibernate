package com.crm.hibernate.controller;

import com.crm.hibernate.dto.TrainingRequestDto;
import com.crm.hibernate.exception.GlobalExceptionHandler;
import com.crm.hibernate.integration.client.WorkloadClient;
import com.crm.hibernate.integration.client.WorkloadClientFallbackFactory;
import com.crm.hibernate.restcontrollers.TrainingRestController;
import com.crm.hibernate.service.TrainingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
    void workloadEndpointsReturnDescriptiveServerErrorWhenServiceIsUnavailable() throws Exception {
        WorkloadClient fallback = new WorkloadClientFallbackFactory().create(new RuntimeException("offline"));
        when(trainingService.getTrainerWorkload("bob.jones"))
                .thenAnswer(invocation -> fallback.getWorkload("bob.jones"));
        when(trainingService.getTrainerMonthlyHours("bob.jones", 2026, 11))
                .thenAnswer(invocation -> fallback.getMonthlyHours("bob.jones", 2026, 11));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(trainingRestController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(get("/api/trainings/workload/bob.jones"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.message").value("Workload service unavailable"));
        mvc.perform(get("/api/trainings/workload/bob.jones/months")
                        .param("year", "2026").param("month", "11"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.message").value("Workload service unavailable"));
    }
}
