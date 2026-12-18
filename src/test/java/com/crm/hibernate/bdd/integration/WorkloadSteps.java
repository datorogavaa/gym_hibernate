package com.crm.hibernate.bdd.integration;

import com.crm.hibernate.entity.TrainingType;
import com.crm.hibernate.repository.TrainingTypeRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.cucumber.java.After;
import io.cucumber.java.AfterAll;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.cucumber.spring.CucumberContextConfiguration;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@CucumberContextConfiguration
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.cloud.openfeign.circuitbreaker.enabled=true",
        "eureka.client.register-with-eureka=false",
        "eureka.client.registry-fetch-interval-seconds=5",
        "spring.cloud.loadbalancer.cache.enabled=false",
        "spring.sql.init.mode=never"
})
@ActiveProfiles("bdd")
public class WorkloadSteps {
    private static final String WORKLOAD_SERVICE_NAME = "trainer-workload-service";
    private static final String TRAINING_NAME = "BDD training";
    private static final String TRAINING_DATE = "2026-11-19";
    private static final int TRAINING_YEAR = 2026;
    private static final int TRAINING_MONTH = 11;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private static IntegrationEnvironment environment;

    /** Spring may evaluate this more than once; the containers must only be started once. */
    @DynamicPropertySource
    static void integrationProperties(DynamicPropertyRegistry properties) {
        synchronized (WorkloadSteps.class) {
            if (environment == null) {
                environment = IntegrationEnvironment.start();
            }
        }
        properties.add("spring.activemq.broker-url", environment::brokerUrl);
        properties.add("eureka.client.service-url.defaultZone", environment::discoveryUrl);
        properties.add("security.jwt.secret_integration", environment::serviceSecret);
    }

    @AfterAll
    public static void stopEnvironment() {
        synchronized (WorkloadSteps.class) {
            if (environment != null) {
                environment.close();
                environment = null;
            }
        }
    }

    @Autowired private ObjectMapper json;
    @Autowired private TrainingTypeRepository types;
    @Autowired private DiscoveryClient discovery;
    @Autowired private CircuitBreakerRegistry circuitBreakers;
    @LocalServerPort private int port;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private String trainee;
    private String trainer;
    private String trainerToken;
    private String requestedTrainee;
    private HttpResponse<String> response;
    private boolean workloadStopped;

    @Before
    public void waitForDiscovery() {
        circuitBreakers.getAllCircuitBreakers().forEach(CircuitBreaker::reset);
        awaitWorkloadRegistered();
    }

    @After
    public void restoreWorkloadService() {
        if (workloadStopped) {
            environment.startWorkload();
            workloadStopped = false;
        }
    }

    // ---------------------------------------------------------------- Given

    @Given("a trainee and trainer exist")
    public void profilesExist() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");

        TrainingType type = new TrainingType();
        type.setTrainingTypeName("BDD" + suffix);
        type = types.save(type);

        HttpResponse<String> traineeRegistration = post("/api/trainees", Map.of(
                "firstName", "Trainee", "lastName", suffix, "password", "TraineePass123",
                "isActive", true), null);
        assertEquals(200, traineeRegistration.statusCode(), traineeRegistration.body());
        trainee = json.readTree(traineeRegistration.body()).path("username").asText();
        assertFalse(trainee.isBlank(), "Trainee username must not be blank");

        HttpResponse<String> trainerRegistration = post("/api/trainers", Map.of(
                "firstName", "Trainer", "lastName", suffix, "password", "TrainerPass123",
                "specialization", Map.of("id", type.getId())), null);
        assertEquals(200, trainerRegistration.statusCode(), trainerRegistration.body());
        JsonNode registeredTrainer = json.readTree(trainerRegistration.body());
        trainer = registeredTrainer.path("username").asText();
        String password = registeredTrainer.path("password").asText();
        assertFalse(trainer.isBlank(), "Trainer username must not be blank");
        assertFalse(password.isBlank(), "Trainer password must not be blank");

        HttpResponse<String> login = post("/api/auth/login", Map.of(
                "username", trainer, "password", password), null);
        assertEquals(200, login.statusCode(), login.body());
        trainerToken = json.readTree(login.body()).path("token").asText();
        assertFalse(trainerToken.isBlank(), "Login must return a token");
    }

    @Given("the workload service is unavailable")
    public void stopWorkload() {
        environment.stopWorkload();
        workloadStopped = true;
    }

    // ----------------------------------------------------------------- When

    @When("a {int} minute training is created")
    public void createTraining(int duration) throws Exception {
        submitTraining(trainee, duration);
        assertEquals(200, response.statusCode(), response.body());
    }

    @When("a training is requested for a nonexistent trainee")
    public void createInvalidTraining() throws Exception {
        submitTraining("missing-" + UUID.randomUUID(), 30);
    }

    @When("the workload service is contacted without service credentials")
    public void unauthenticatedWorkloadRequest() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(environment.workloadUrl() + "/api/trainers/workloads/example"))
                .timeout(REQUEST_TIMEOUT)
                .GET()
                .build();
        response = http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @When("the trainer requests their workload")
    public void requestWorkload() throws Exception {
        response = get("/api/trainings/workload/" + trainer, trainerToken);
    }

    // ----------------------------------------------------------------- Then

    @Then("the training is stored")
    public void trainingStored() throws Exception {
        JsonNode records = trainerSchedule();
        assertEquals(1, records.size(), records.toString());
        assertEquals(TRAINING_NAME, records.get(0).path("trainingName").asText());
        assertEquals(trainee, records.get(0).path("traineeName").asText());
    }

    @Then("the trainer's monthly workload is {int} minutes")
    public void monthlyWorkload(int duration) {
        await().atMost(Duration.ofSeconds(45)).pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> {
                    HttpResponse<String> result = get("/api/trainings/workload/" + trainer
                            + "/months?year=" + TRAINING_YEAR + "&month=" + TRAINING_MONTH, trainerToken);
                    assertEquals(200, result.statusCode(), result.body());
                    JsonNode body = json.readTree(result.body());
                    assertEquals(trainer, body.path("trainerUsername").asText());
                    assertEquals(TRAINING_YEAR, body.path("year").asInt());
                    assertEquals(TRAINING_MONTH, body.path("month").asInt());
                    assertTrue(body.path("trainingSummaryDuration").isNumber(), body.toString());
                    assertEquals(duration, body.path("trainingSummaryDuration").asInt());
                });
    }

    @Then("no training is recorded for the missing trainee")
    public void noTrainingRecordedForMissingTrainee() throws Exception {
        assertEquals(404, response.statusCode(), response.body());
        for (JsonNode record : trainerSchedule()) {
            assertFalse(requestedTrainee.equals(record.path("traineeName").asText()),
                    "Unexpected training recorded for " + requestedTrainee);
        }
    }

    @Then("workload details require trusted service credentials")
    public void unauthorized() {
        int status = response.statusCode();
        assertTrue(status == 401 || status == 403, "Unexpected status: " + status);
    }

    @Then("the trainer is told that workload information is unavailable")
    public void workloadUnavailable() throws Exception {
        assertEquals(500, response.statusCode(), response.body());
        assertEquals("Workload service unavailable",
                json.readTree(response.body()).path("message").asText());
        assertTrue(circuitBreakers.getAllCircuitBreakers().stream()
                        .anyMatch(breaker -> breaker.getName().contains("getWorkload")),
                "Expected a getWorkload circuit breaker to exist");
    }

    // -------------------------------------------------------------- Helpers

    private void awaitWorkloadRegistered() {
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofSeconds(1))
                .until(() -> !discovery.getInstances(WORKLOAD_SERVICE_NAME).isEmpty());
    }

    private void submitTraining(String traineeUsername, int duration) throws Exception {
        requestedTrainee = traineeUsername;
        response = post("/api/trainings", Map.of(
                "traineeUsername", traineeUsername,
                "trainerUsername", trainer,
                "trainingName", TRAINING_NAME,
                "trainingDate", TRAINING_DATE,
                "trainingDuration", duration), trainerToken);
    }

    private JsonNode trainerSchedule() throws Exception {
        HttpResponse<String> schedule = get("/api/trainers/" + trainer + "/trainings", trainerToken);
        assertEquals(200, schedule.statusCode(), schedule.body());
        return json.readTree(schedule.body());
    }

    private HttpResponse<String> post(String path, Object body, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(crmUri(path))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(crmUri(path))
                .timeout(REQUEST_TIMEOUT)
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI crmUri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}