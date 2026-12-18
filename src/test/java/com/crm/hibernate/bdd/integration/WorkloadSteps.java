package com.crm.hibernate.bdd.integration;

import com.crm.hibernate.entity.TrainingType;
import com.crm.hibernate.repository.TrainingRepository;
import com.crm.hibernate.repository.TrainingTypeRepository;
import com.crm.hibernate.service.TraineeService;
import com.crm.hibernate.service.TrainerService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@CucumberContextConfiguration
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.cloud.discovery.enabled=false",
        "spring.cloud.openfeign.circuitbreaker.enabled=false",
        "security.jwt.secret_integration=${WORKLOAD_JWT_SECRET:Z3ltLWNybS13b3JrbG9hZC1zZWNyZXQta2V5LW1pbi0yNTYtYml0cy1sb25nLSEhIQ==}",
        "spring.cloud.openfeign.client.config.trainer-workload-service.url=${bdd.workload.url:http://localhost:8081}"
})
@ActiveProfiles("bdd")
@AutoConfigureMockMvc
public class WorkloadSteps {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private TraineeService trainees;
    @Autowired private TrainerService trainers;
    @Autowired private TrainingTypeRepository types;
    @Autowired private TrainingRepository trainings;
    @Value("${bdd.workload.url:http://localhost:8081}") private String workloadUrl;

    private String trainee;
    private String trainer;
    private MvcResult response;
    private int workloadStatus;
    private long trainingCountBeforeInvalidRequest;

    @Given("a trainee and trainer exist")
    public void profilesExist() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        TrainingType type = new TrainingType();
        type.setTrainingTypeName("BDD" + suffix);
        type = types.save(type);
        trainee = trainees.createProfile("Trainee", suffix, "TraineePass123", null, null).getUser().getUsername();
        trainer = trainers.createProfile("Trainer", suffix, "TrainerPass123", type.getId()).getUser().getUsername();
    }

    @When("a {int} minute training is created")
    public void createTraining(int duration) throws Exception {
        submitTraining(trainee, duration);
        assertEquals(200, response.getResponse().getStatus(), response.getResponse().getContentAsString());
    }

    @When("a training is requested for a nonexistent trainee")
    public void createInvalidTraining() throws Exception {
        trainingCountBeforeInvalidRequest = trainings.count();
        submitTraining("missing-" + UUID.randomUUID(), 30);
    }

    private void submitTraining(String traineeUsername, int duration) throws Exception {
        response = mvc.perform(post("/api/trainings").with(user("admin").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("traineeUsername", traineeUsername,
                        "trainerUsername", trainer, "trainingName", "BDD training",
                        "trainingDate", "2026-11-19", "trainingDuration", duration)))).andReturn();
    }

    @Then("the training is stored")
    public void trainingStored() {
        assertEquals(1, trainings.findByTrainee(trainees.selectProfile(trainee)).size());
    }

    @Then("the trainer's monthly workload is {int} minutes")
    public void monthlyWorkload(int duration) throws Exception {
        MvcResult result = mvc.perform(get("/api/trainings/workload/{username}/months", trainer)
                .param("year", "2026").param("month", "11")
                .with(user("admin").roles("ADMIN"))).andReturn();
        assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        assertEquals(trainer, body.path("trainerUsername").asText());
        assertEquals(2026, body.path("year").asInt());
        assertEquals(11, body.path("month").asInt());
        assertTrue(body.path("trainingSummaryDuration").isNumber(), body.toString());
        assertEquals(duration, body.path("trainingSummaryDuration").asInt());
    }

    @Then("no training is recorded for the missing trainee")
    public void noTrainingRecordedForMissingTrainee() throws Exception {
        assertEquals(404, response.getResponse().getStatus(), response.getResponse().getContentAsString());
        assertEquals(trainingCountBeforeInvalidRequest, trainings.count());
    }

    @When("the workload service is contacted without service credentials")
    public void unauthenticatedWorkloadRequest() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(workloadUrl + "/api/trainers/workloads/example"))
                .GET().build();
        workloadStatus = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Then("workload updates require trusted service credentials")
    public void unauthorized() {
        assertTrue(workloadStatus == 401 || workloadStatus == 403, "Unexpected status: " + workloadStatus);
    }

    @After
    public void cleanup() {
        if (trainee != null) {
            trainees.deleteProfile(trainee);
        }
    }
}
