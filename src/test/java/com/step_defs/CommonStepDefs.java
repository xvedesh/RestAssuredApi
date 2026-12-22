package com.step_defs;

import com.api.Http;
import com.context.ScenarioContext;
import io.cucumber.java.en.Then;

/** Response assertions shared by the authentication, error and stateful features. */
public class CommonStepDefs {

    static final String LAST_RESPONSE = "lastResponse";

    static void remember(Http.ApiResponse response) {
        ScenarioContext.get().put(LAST_RESPONSE, response);
    }

    static Http.ApiResponse last() {
        return ScenarioContext.get().value(LAST_RESPONSE);
    }

    @Then("the response is HTTP {int}")
    public void the_response_is_http(int status) {
        last().expectStatus(status);
    }

    @Then("the response is HTTP {int} with message {string}")
    public void the_response_is_http_with_message(int status, String message) {
        last().expectStatus(status).expectMessage(message);
    }

    @Then("the response is HTTP {int} with an empty object")
    public void the_response_is_http_with_an_empty_object(int status) {
        last().expectStatus(status).expectEmptyObject();
    }
}
