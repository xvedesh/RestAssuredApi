package com.step_defs;

import com.api.Http;
import com.context.ScenarioContext;
import com.data.Resource;
import com.data.TestData;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utils.Json;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

public class ResourceErrorStepDefs {

    @When("I send {string} for an unknown {string} id")
    public void i_send_for_an_unknown_id(String method, String resourceName) {
        Resource resource = Resource.of(resourceName);
        String unknownId = resource.newId();
        ScenarioContext.get().put("unknownId", unknownId);
        ObjectNode body = null;
        if (method.equals("PUT")) {
            body = validBodyWithoutParents(resource, unknownId);
        } else if (method.equals("PATCH")) {
            ObjectNode full = validBodyWithoutParents(resource, unknownId);
            String field = resource == Resource.CLIENT ? "firstName" : resource == Resource.PORTFOLIO ? "name" : "currency";
            body = Json.object().set(field, full.get(field));
        }
        CommonStepDefs.remember(Http.call(Http.authorized(), method, resource.item(), body, unknownId));
    }

    @Then("the unknown {string} id still does not exist")
    public void the_unknown_id_still_does_not_exist(String resourceName) {
        Resource resource = Resource.of(resourceName);
        String unknownId = ScenarioContext.get().value("unknownId");
        Http.call(Http.authorized(), "GET", resource.item(), null, unknownId).expectStatus(404).expectEmptyObject();
    }

    @Given("I have created a {string} record")
    public void i_have_created_a_record(String resourceName) {
        Resource resource = Resource.of(resourceName);
        ScenarioContext.get().put("resource", resource);
        ScenarioContext.get().put("record", resource.create());
    }

    @When("I POST a different {string} body that reuses the same id")
    public void i_post_a_different_body_that_reuses_the_same_id(String resourceName) {
        Resource resource = Resource.of(resourceName);
        ObjectNode original = ScenarioContext.get().value("record");
        ObjectNode duplicate = resource.bodyLike(original, original.get("id").asText());
        if (Json.equivalent(original, duplicate)) {
            throw new IllegalStateException("Generated duplicate body is identical to the original; cannot prove 'unchanged'");
        }
        CommonStepDefs.remember(Http.call(Http.authorized(), "POST", resource.collection(), duplicate));
    }

    @Then("the {string} record still has its original content")
    public void the_record_still_has_its_original_content(String resourceName) {
        Resource resource = Resource.of(resourceName);
        ObjectNode original = ScenarioContext.get().value("record");
        Http.call(Http.authorized(), "GET", resource.item(), null, original.get("id").asText())
                .expectStatus(200).expectBody(original);
    }

    /** PUT on an unknown id must not create it; a schema-valid body proves the 404 is about the id, not the body. */
    private static ObjectNode validBodyWithoutParents(Resource resource, String id) {
        switch (resource) {
            case CLIENT:
                return TestData.client(id);
            case ACCOUNT:
                return TestData.account(id, "1");
            case PORTFOLIO:
                return TestData.portfolio(id, "1");
            default:
                return TestData.transaction(id, "1", "A123456");
        }
    }
}
