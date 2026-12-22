package com.step_defs;

import com.api.BaseTest;
import com.api.Http;
import com.auth.JwtFixtures;
import com.context.ScenarioContext;
import com.data.Resource;
import com.data.TestData;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utils.Json;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import java.time.Instant;
import java.util.List;

public class AuthStepDefs {

    private static final String NEW_PLACEHOLDER = "{new}";

    @When("I log in as {string} with password {string}")
    public void i_log_in_as_with_password(String username, String password) {
        CommonStepDefs.remember(BaseTest.login(username, password));
        ScenarioContext.get().put("loginUser", username);
    }

    @Then("the login succeeds with a JWT for subject {string} valid for {int} seconds")
    public void the_login_succeeds_with_a_jwt(String subject, int lifetimeSeconds) {
        Http.ApiResponse login = CommonStepDefs.last().expectStatus(200);
        JsonNode body = login.json();
        if (body.size() != 1 || !body.path("accessToken").isTextual()) {
            throw new AssertionError("POST /auth/login expected exactly {\"accessToken\": <jwt>} but was " + login.rawBody());
        }
        String token = body.get("accessToken").asText();
        JsonNode claims = Json.parse(JwtFixtures.payloadJson(token));
        long now = Instant.now().getEpochSecond();
        assertEquals("JWT sub", subject, claims.path("sub").asText());
        assertEquals("JWT lifetime (exp - iat)", (long) lifetimeSeconds, claims.path("exp").asLong() - claims.path("iat").asLong());
        if (Math.abs(claims.path("iat").asLong() - now) > 300) {
            throw new AssertionError("JWT iat " + claims.path("iat") + " is not close to now (" + now + ")");
        }
        // The issued token must actually authorize a protected read.
        Http.call(Http.withAuthorization("Bearer " + token), "GET", "/accounts/{id}", null, "A123456").expectStatus(200);
    }

    @Given("I remember the current state of {string}")
    public void i_remember_the_current_state_of(String target) {
        String resolved = resolveTarget(target);
        Http.ApiResponse snapshot = Http.call(Http.authorized(), "GET", resolved, null);
        ScenarioContext.get().put("snapshotTarget", resolved);
        ScenarioContext.get().put("snapshotStatus", snapshot.status());
        ScenarioContext.get().put("snapshotBody", snapshot.json());
    }

    @When("I send {string} to {string} without a token")
    public void i_send_to_without_a_token(String method, String path) {
        CommonStepDefs.remember(Http.call(Http.unauthenticated(), method, path, bodyFor(method, path)));
    }

    @Then("{string} still has the remembered state")
    public void still_has_the_remembered_state(String target) {
        String resolved = ScenarioContext.get().value("snapshotTarget");
        Http.ApiResponse now = Http.call(Http.authorized(), "GET", resolved, null);
        int status = ScenarioContext.get().value("snapshotStatus");
        JsonNode body = ScenarioContext.get().value("snapshotBody");
        now.expectStatus(status).expectBody(body);
    }

    @When("I send {string} to {string} with {string}")
    public void i_send_to_with(String method, String path, String tokenCase) {
        String header;
        boolean inContract = false;
        switch (tokenCase) {
            case "an expired token signed with the sandbox key":
                header = "Bearer " + JwtFixtures.expiredToken("user1");
                break;
            case "a token signed with a different key":
                header = "Bearer " + JwtFixtures.wrongKeyToken("user1");
                break;
            case "a malformed token":
                header = "Bearer not.a.jwt";
                break;
            case "a valid token without the Bearer scheme":
                header = JwtFixtures.validToken("user1");
                break;
            case "a valid locally signed token":
                header = "Bearer " + JwtFixtures.validToken("user1");
                inContract = true;
                break;
            default:
                throw new IllegalArgumentException("Unknown token case: " + tokenCase);
        }
        CommonStepDefs.remember(Http.call(inContract ? Http.withAuthorization(header) : Http.withInvalidAuthorization(header),
                method, path, bodyFor(method, path)));
    }

    /** "{new}" becomes a fresh id that has never been created; the POST body below uses the same id. */
    private static String resolveTarget(String target) {
        if (!target.endsWith(NEW_PLACEHOLDER)) {
            return target;
        }
        Resource resource = Resource.of(target.substring(0, target.indexOf('/', 1)));
        String id = resource.newId();
        ScenarioContext.get().put("newId", id);
        return target.replace(NEW_PLACEHOLDER, id);
    }

    /** Valid bodies that reference only seeded parents (client 1, account A123456): no setup writes needed. */
    private static ObjectNode bodyFor(String method, String path) {
        if (method.equals("GET") || method.equals("DELETE")) {
            return null;
        }
        List<String> segments = List.of(path.substring(1).split("/"));
        Resource resource = Resource.of(segments.get(0));
        String id = segments.size() > 1 ? segments.get(1) : ScenarioContext.get().value("newId");
        ObjectNode body;
        switch (resource) {
            case CLIENT:
                body = TestData.client(id);
                break;
            case ACCOUNT:
                body = TestData.account(id, "1");
                break;
            case PORTFOLIO:
                body = TestData.portfolio(id, "1");
                break;
            default:
                body = TestData.transaction(id, "1", "A123456");
        }
        if (method.equals("PATCH")) {
            // Partial update: the first scalar field after "id" (firstName / clientId / ...).
            ObjectNode partial = Json.object();
            body.fields().forEachRemaining(e -> {
                if (partial.size() == 0 && !e.getKey().equals("id") && e.getValue().isValueNode()) {
                    partial.set(e.getKey(), e.getValue());
                }
            });
            return partial;
        }
        return body;
    }

    private static void assertEquals(String what, Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError(what + ": expected " + expected + " but was " + actual);
        }
    }
}
