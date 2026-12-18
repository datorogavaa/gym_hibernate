package com.crm.hibernate.bdd.component;

import com.crm.hibernate.entity.TrainingType;
import com.crm.hibernate.integration.service.WorkloadNotifier;
import com.crm.hibernate.repository.TrainingRepository;
import com.crm.hibernate.repository.TrainingTypeRepository;
import com.crm.hibernate.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.Client;
import feign.Request;
import feign.Response;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.cucumber.spring.CucumberContextConfiguration;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@CucumberContextConfiguration
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.cloud.discovery.enabled=false",
        "spring.cloud.loadbalancer.enabled=false",
        "spring.cloud.inetutils.timeout-seconds=1",
        "spring.cloud.openfeign.circuitbreaker.enabled=true",
        "spring.cloud.openfeign.client.config.trainer-workload-service.url=http://trainer-workload-service",
        "resilience4j.circuitbreaker.configs.default.sliding-window-size=4",
        "resilience4j.circuitbreaker.configs.default.minimum-number-of-calls=2",
        "resilience4j.circuitbreaker.configs.default.failure-rate-threshold=50",
        "resilience4j.circuitbreaker.configs.default.wait-duration-in-open-state=60s",
        "resilience4j.circuitbreaker.configs.default.permitted-number-of-calls-in-half-open-state=2"
})
@ActiveProfiles("bdd")
@AutoConfigureMockMvc
@Import(ComponentSteps.StubWorkloadTransportConfig.class)
public class ComponentSteps {

    @TestConfiguration
    static class StubWorkloadTransportConfig {
        @Bean
        StubWorkloadTransport feignClient(ObjectMapper json) {
            return new StubWorkloadTransport(json);
        }
    }

    static class StubWorkloadTransport implements Client {
        private final ObjectMapper json;
        private final AtomicInteger calls = new AtomicInteger();
        private final List<Request> recordedRequests = new ArrayList<>();
        private volatile boolean unavailable;

        StubWorkloadTransport(ObjectMapper json) {
            this.json = json;
        }

        void reset() {
            unavailable = false;
            calls.set(0);
            recordedRequests.clear();
        }

        void setUnavailable(boolean unavailable) {
            this.unavailable = unavailable;
        }

        int getCallCount() {
            return calls.get();
        }

        List<Request> getRecordedRequests() {
            return recordedRequests;
        }

        @Override
        public Response execute(Request request, Request.Options options) throws IOException {
            calls.incrementAndGet();
            recordedRequests.add(request);
            if (unavailable) {
                throw new IOException("Simulated workload service offline");
            }

            URI uri = URI.create(request.url());
            String path = uri.getPath();
            String body;
            if (path.endsWith("/months")) {
                String username = extractUsernameFromPath(path, "/api/trainers/workloads/", "/months");
                body = json.writeValueAsString(Map.of(
                        "trainerUsername", username,
                        "year", 2026,
                        "month", 11,
                        "trainingSummaryDuration", 60));
            } else {
                String username = extractUsernameFromPath(path, "/api/trainers/workloads/", "");
                body = json.writeValueAsString(Map.of(
                        "trainerUsername", username,
                        "totalTrainingMinutes", 90));
            }

            return Response.builder()
                    .status(200)
                    .reason("OK")
                    .request(request)
                    .headers(Map.of(HttpHeaders.CONTENT_TYPE, List.of(MediaType.APPLICATION_JSON_VALUE)))
                    .body(body, StandardCharsets.UTF_8)
                    .build();
        }

        private String extractUsernameFromPath(String path, String prefix, String suffix) {
            String trimmed = path.startsWith(prefix) ? path.substring(prefix.length()) : path;
            if (!suffix.isEmpty() && trimmed.endsWith(suffix)) {
                trimmed = trimmed.substring(0, trimmed.length() - suffix.length());
            }
            return trimmed;
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private TrainingRepository trainings;
    @Autowired private TrainingTypeRepository trainingTypes;
    @Autowired private StubWorkloadTransport workloadTransport;
    @Autowired private CircuitBreakerRegistry circuitBreakerRegistry;
    @MockBean private WorkloadNotifier workloadNotifier;

    private MvcResult response;
    private String username;
    private String password;
    private String token;
    private String trainerUsername;
    private String trainerPassword;
    private String trainerToken;
    private TrainingType specialization;
    private long userCountBeforeRegistration;
    private long trainingCountBeforeRecording;
    private int callsWhenCircuitOpened;

    @Before
    public void resetScenarioState() {
        workloadTransport.reset();
        circuitBreakerRegistry.getAllCircuitBreakers().forEach(CircuitBreaker::reset);
        reset(workloadNotifier);
        response = null;
        username = null;
        password = null;
        token = null;
        trainerUsername = null;
        trainerPassword = null;
        trainerToken = null;
        specialization = null;
        callsWhenCircuitOpened = 0;
    }

    @When("a trainee registers with first name {string} and last name {string}")
    public void register(String firstName, String lastName) throws Exception {
        userCountBeforeRegistration = users.count();
        response = mvc.perform(post("/api/trainees").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                        "firstName", firstName, "lastName", lastName,
                        "password", "GeneratedTestPassword123", "isActive", true)))).andReturn();
    }

    @Given("a registered trainee")
    public void registeredTrainee() throws Exception {
        register("Alice", "Example" + uniqueSuffix());
        assertStatus(200);
        JsonNode body = json.readTree(response.getResponse().getContentAsString());
        username = body.path("username").asText();
        password = body.path("password").asText();
        assertFalse(username.isBlank());
        assertFalse(password.isBlank());
    }

    @When("the trainee signs in with their generated password")
    public void login() throws Exception {
        signIn(username, password);
        assertStatus(200);
        token = json.readTree(response.getResponse().getContentAsString()).path("token").asText();
        assertFalse(token.isBlank());
    }

    @When("the trainee signs in with an incorrect password")
    public void wrongPassword() throws Exception {
        signIn(username, "incorrect-password");
    }

    private void signIn(String suppliedUsername, String suppliedPassword) throws Exception {
        response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("username", suppliedUsername, "password", suppliedPassword))))
                .andReturn();
    }

    @When("the trainee requests their profile")
    public void ownProfile() throws Exception {
        response = mvc.perform(get("/api/trainees/{username}", username)
                .header("Authorization", "Bearer " + token)).andReturn();
    }

    @When("the trainee requests another trainee's profile")
    public void anotherProfile() throws Exception {
        response = mvc.perform(get("/api/trainees/{username}", "someone.else")
                .header("Authorization", "Bearer " + token)).andReturn();
    }

    @When("an anonymous visitor requests a trainee profile")
    public void anonymousProfile() throws Exception {
        response = mvc.perform(get("/api/trainees/{username}", "someone.else")).andReturn();
    }

    @Then("the trainee can view their profile")
    public void traineeCanViewProfile() throws Exception {
        assertStatus(200);
    }

    @Then("trainee registration is declined")
    public void traineeRegistrationDeclined() throws Exception {
        assertStatus(400);
    }

    @Then("sign-in is declined")
    public void signInDeclined() throws Exception {
        assertStatus(401);
    }

    @Then("access to the profile is denied")
    public void profileAccessDenied() throws Exception {
        assertStatus(403);
    }

    @Then("sign-in is required before viewing a profile")
    public void signInRequired() throws Exception {
        assertStatus(401);
    }

    @Then("the trainee profile contains the registered first name")
    public void profileContents() throws Exception {
        assertEquals("Alice", json.readTree(response.getResponse().getContentAsString()).path("firstName").asText());
        assertTrue(users.findByUsername(username).isPresent());
    }

    @Then("no new user is stored")
    public void noUser() {
        assertEquals(userCountBeforeRegistration, users.count());
    }

    @Given("a training specialization exists")
    public void trainingSpecializationExists() {
        specialization = createSpecialization();
    }

    @When("a trainer registers")
    public void registerTrainer() throws Exception {
        response = mvc.perform(post("/api/trainers").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                        "firstName", "Taylor",
                        "lastName", "Trainer" + uniqueSuffix(),
                        "password", "GeneratedTrainerPassword123",
                        "specialization", Map.of("id", specialization.getId())))))
                .andReturn();
        assertStatus(200);
        JsonNode body = json.readTree(response.getResponse().getContentAsString());
        trainerUsername = body.path("username").asText();
        trainerPassword = body.path("password").asText();
        assertFalse(trainerUsername.isBlank());
        assertFalse(trainerPassword.isBlank());
    }

    @When("the trainer signs in with their generated password")
    public void trainerSignsIn() throws Exception {
        signIn(trainerUsername, trainerPassword);
        assertStatus(200);
        trainerToken = json.readTree(response.getResponse().getContentAsString()).path("token").asText();
        assertFalse(trainerToken.isBlank());
    }

    @When("the trainer updates their profile name to {string} {string}")
    public void trainerUpdatesProfile(String firstName, String lastName) throws Exception {
        response = mvc.perform(put("/api/trainers/{username}", trainerUsername)
                .header("Authorization", "Bearer " + trainerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                        "firstName", firstName,
                        "lastName", lastName,
                        "isActive", true))))
                .andReturn();
        assertStatus(200);
    }

    @When("the trainer requests their profile")
    public void trainerRequestsProfile() throws Exception {
        response = mvc.perform(get("/api/trainers/{username}", trainerUsername)
                .header("Authorization", "Bearer " + trainerToken)).andReturn();
    }

    @Then("the trainer can view their profile")
    public void trainerCanViewProfile() throws Exception {
        assertStatus(200);
    }

    @Then("the trainer profile reflects the name {string} {string}")
    public void trainerProfileReflectsName(String firstName, String lastName) throws Exception {
        JsonNode profile = json.readTree(response.getResponse().getContentAsString());
        assertEquals(firstName, profile.path("firstName").asText());
        assertEquals(lastName, profile.path("lastName").asText());
    }

    @Then("the trainer profile shows their specialization")
    public void trainerProfileShowsSpecialization() throws Exception {
        JsonNode profile = json.readTree(response.getResponse().getContentAsString());
        assertEquals(specialization.getTrainingTypeName(),
                profile.path("specialization").path("trainingTypeName").asText());
    }

    @Given("a trainee and trainer with a training specialization exist")
    public void traineeAndTrainerExist() throws Exception {
        specialization = createSpecialization();
        register("Casey", "Trainee" + uniqueSuffix());
        assertStatus(200);
        username = json.readTree(response.getResponse().getContentAsString()).path("username").asText();
        registerTrainer();
    }

    @When("an administrator records a {int} minute training")
    public void administratorRecordsTraining(int duration) throws Exception {
        trainingCountBeforeRecording = trainings.count();
        response = mvc.perform(post("/api/trainings").with(user("component-admin").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                        "traineeUsername", username,
                        "trainerUsername", trainerUsername,
                        "trainingName", "Component BDD training",
                        "trainingDate", "2026-11-19",
                        "trainingDuration", duration))))
                .andReturn();
        assertStatus(200);
    }

    @Then("the training appears in the trainee's history")
    public void trainingAppearsInTraineeHistory() throws Exception {
        MvcResult history = mvc.perform(get("/api/trainees/{username}/trainings", username)
                .with(user("component-admin").roles("ADMIN"))).andReturn();
        assertStatus(history, 200);
        JsonNode records = json.readTree(history.getResponse().getContentAsString());
        assertEquals(1, records.size());
        assertEquals("Component BDD training", records.get(0).path("trainingName").asText());
        assertEquals(60, records.get(0).path("trainingDuration").asInt());
        assertEquals(trainingCountBeforeRecording + 1, trainings.count());
    }

    @Then("the training appears in the trainer's schedule")
    public void trainingAppearsInTrainerSchedule() throws Exception {
        MvcResult schedule = mvc.perform(get("/api/trainers/{username}/trainings", trainerUsername)
                .header("Authorization", "Bearer " + trainerToken)).andReturn();
        assertStatus(schedule, 200);
        JsonNode records = json.readTree(schedule.getResponse().getContentAsString());
        assertEquals(1, records.size());
        assertEquals("Component BDD training", records.get(0).path("trainingName").asText());
        assertEquals(username, records.get(0).path("traineeName").asText());
    }

    @Then("the workload service is notified about the training")
    public void workloadServiceNotified() {
        verify(workloadNotifier).notify(eq(trainerUsername), anyString(), anyString(), eq(true),
                any(), eq(60.0), any());
    }

    @Given("a trainer exists")
    public void trainerExists() throws Exception {
        specialization = createSpecialization();
        registerTrainer();
    }

    @When("the CRM requests the trainer's monthly workload")
    public void requestMonthlyWorkload() throws Exception {
        response = mvc.perform(get("/api/trainings/workload/{username}/months", trainerUsername)
                .param("year", "2026").param("month", "11")
                .with(user("component-admin").roles("ADMIN"))).andReturn();
    }

    @Then("the trainer's monthly workload is {int} minutes")
    public void monthlyWorkloadIs(int minutes) throws Exception {
        assertStatus(200);
        JsonNode body = json.readTree(response.getResponse().getContentAsString());
        assertEquals(trainerUsername, body.path("trainerUsername").asText());
        assertEquals(minutes, body.path("trainingSummaryDuration").asInt());
    }

    @When("the CRM requests the trainer's workload summary")
    public void requestWorkloadSummary() throws Exception {
        response = mvc.perform(get("/api/trainings/workload/{username}", trainerUsername)
                .with(user("component-admin").roles("ADMIN"))).andReturn();
    }

    @When("the CRM repeatedly requests the trainer's workload summary")
    public void repeatedlyRequestWorkloadSummary() throws Exception {
        for (int i = 0; i < 2; i++) {
            requestWorkloadSummary();
            assertStatus(500);
        }
        callsWhenCircuitOpened = workloadTransport.getCallCount();
    }

    @Then("the workload summary belongs to that trainer")
    public void workloadSummaryBelongsToTrainer() throws Exception {
        assertStatus(200);
        JsonNode body = json.readTree(response.getResponse().getContentAsString());
        assertEquals(trainerUsername, body.path("trainerUsername").asText());
        assertEquals(90, body.path("totalTrainingMinutes").asInt());
    }

    @Then("the CRM authenticated its request to the workload service")
    public void crmAuthenticatedWorkloadRequest() {
        List<Request> requests = workloadTransport.getRecordedRequests();
        assertFalse(requests.isEmpty());
        Collection<String> authHeaders = requests.get(requests.size() - 1).headers().get(HttpHeaders.AUTHORIZATION);
        assertNotNull(authHeaders);
        assertTrue(authHeaders.stream().anyMatch(value -> value.startsWith("Bearer ") && value.length() > 7));
    }

    @Given("the workload service is unavailable")
    public void workloadServiceUnavailable() {
        workloadTransport.setUnavailable(true);
    }

    @Then("the workload details are temporarily unavailable")
    public void workloadDetailsUnavailable() throws Exception {
        assertStatus(500);
        JsonNode body = json.readTree(response.getResponse().getContentAsString());
        assertEquals("Workload service unavailable", body.path("message").asText());
    }

    @Then("subsequent workload requests are short-circuited without contacting the workload service")
    public void subsequentRequestsShortCircuited() throws Exception {
        CircuitBreaker breaker = circuitBreakerRegistry.getAllCircuitBreakers().stream()
                .filter(cb -> cb.getName().contains("getWorkload"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No getWorkload circuit breaker registered"));
        assertEquals(CircuitBreaker.State.OPEN, breaker.getState());

        requestWorkloadSummary();
        assertStatus(500);
        JsonNode body = json.readTree(response.getResponse().getContentAsString());
        assertEquals("Workload service unavailable", body.path("message").asText());
        assertEquals(callsWhenCircuitOpened, workloadTransport.getCallCount());
    }

    private TrainingType createSpecialization() {
        TrainingType type = new TrainingType();
        type.setTrainingTypeName("Component-" + uniqueSuffix());
        return trainingTypes.save(type);
    }

    private String uniqueSuffix() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private void assertStatus(int expected) throws Exception {
        assertStatus(response, expected);
    }

    private void assertStatus(MvcResult result, int expected) throws Exception {
        assertEquals(expected, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    }
}
