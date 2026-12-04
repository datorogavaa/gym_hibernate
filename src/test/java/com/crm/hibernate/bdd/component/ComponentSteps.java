package com.crm.hibernate.bdd.component;

import com.crm.hibernate.integration.client.WorkloadClient;
import com.crm.hibernate.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@CucumberContextConfiguration
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false"})
@ActiveProfiles("bdd")
@AutoConfigureMockMvc
public class ComponentSteps {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @MockBean private WorkloadClient workloadClient;

    private MvcResult response;
    private String username;
    private String password;
    private String token;
    private long userCountBeforeRegistration;

    @When("a trainee registers with first name {string} and last name {string}")
    public void register(String firstName, String lastName) throws Exception {
        userCountBeforeRegistration = users.count();
        response = mvc.perform(post("/api/trainees").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of(
                        "firstName", firstName, "lastName", lastName,
                        "password", "GeneratedTestPassword123", "isActive", true)))).andReturn();
    }

    @Given("a registered trainee")
    public void registeredTrainee() throws Exception {
        register("Alice", "Example" + java.util.UUID.randomUUID().toString().replace("-", ""));
        assertEquals(200, response.getResponse().getStatus());
        JsonNode body = json.readTree(response.getResponse().getContentAsString());
        username = body.path("username").asText();
        password = body.path("password").asText();
        assertFalse(username.isBlank());
        assertFalse(password.isBlank());
    }

    @When("the trainee signs in with their generated password")
    public void login() throws Exception {
        signIn(password);
        assertEquals(200, response.getResponse().getStatus());
        token = json.readTree(response.getResponse().getContentAsString()).path("token").asText();
        assertFalse(token.isBlank());
    }

    @When("the trainee signs in with an incorrect password")
    public void wrongPassword() throws Exception {
        signIn("incorrect-password");
    }

    private void signIn(String suppliedPassword) throws Exception {
        response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("username", username, "password", suppliedPassword))))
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

    @Then("the response status is {int}")
    public void status(int expected) throws Exception {
        assertEquals(expected, response.getResponse().getStatus(), response.getResponse().getContentAsString());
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
}
