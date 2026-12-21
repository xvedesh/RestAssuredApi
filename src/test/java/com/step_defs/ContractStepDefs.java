package com.step_defs;

import com.api.Http;
import com.context.ScenarioContext;
import com.contract.ContractFilter;
import com.contract.SpecOperations;
import com.data.TestData;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.testng.SkipException;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

public class ContractStepDefs {

    private static final String SEEDED_ACCOUNT = "A123456";

    @When("I list every record in {string}")
    public void i_list_every_record_in(String collection) {
        if (!ContractFilter.enabled()) {
            // Without the contract filter this scenario would pass without checking anything.
            throw new SkipException("contract validation is disabled (-Dcontract.validate=false); conformance not checked");
        }
        // The contract filter validates every element of the array against the collection's item schema.
        CommonStepDefs.remember(Http.call(Http.authorized(), "GET", collection, null).expectStatus(200));
    }

    @When("I create an account whose balance is the string {string} through the contract filter")
    public void i_create_an_account_with_a_string_balance(String balance) {
        if (!ContractFilter.enabled()) {
            // Comparison runs switch the contract layer off; the self-check of that layer does not apply there.
            throw new SkipException("contract validation is disabled (-Dcontract.validate=false); oracle self-check not applicable");
        }
        // The id of a seeded account: the server answers 409 Duplicate id and stores nothing, so this check never
        // writes into the shared database that the parallel "every stored record conforms" scenarios read.
        ObjectNode account = TestData.account(SEEDED_ACCOUNT, "1");
        account.put("balance", balance);
        try {
            Http.call(Http.contractSelfCheck(), "POST", "/accounts", account);
            ScenarioContext.get().put("contractFailure", "<no failure>");
        } catch (AssertionError expected) {
            ScenarioContext.get().put("contractFailure", expected.getMessage());
        }
    }

    @Then("the call fails with a contract violation naming {string} at {string}")
    public void the_call_fails_with_a_contract_violation(String operation, String pointer) {
        String message = ScenarioContext.get().value("contractFailure");
        if (!message.startsWith("CONTRACT VIOLATION " + operation) || !message.contains("validation.request.body")
                || !message.contains("at " + pointer)) {
            throw new AssertionError("The contract filter accepted a contract-breaking request, or reported it wrongly: " + message);
        }
        if (!message.contains("-> HTTP 409")) {
            throw new AssertionError("The self-check request was not rejected as a duplicate, so it may have been stored: " + message);
        }
    }

    @Then("the list contains the seeded ids {string}")
    public void the_list_contains_the_seeded_ids(String ids) {
        JsonNode list = CommonStepDefs.last().json();
        Set<String> present = new HashSet<>();
        list.forEach(item -> present.add(item.path("id").asText()));
        List<String> missing = Arrays.stream(ids.split(",")).map(String::trim)
                .filter(id -> !present.contains(id)).collect(Collectors.toList());
        if (!list.isArray() || !missing.isEmpty()) {
            throw new AssertionError("Seeded ids missing from the collection: " + missing);
        }
    }

    @Then("the contract version is {string} and defines {int} documented responses for these operations:")
    public void the_contract_defines(String version, int documentedResponses, List<String> operations) {
        SpecOperations spec = SpecOperations.shared();
        Set<String> expected = operations.stream().map(o -> o.trim().replaceAll("\\s+", " ")).collect(Collectors.toCollection(TreeSet::new));
        Set<String> actual = spec.operations().stream().map(SpecOperations.SpecOperation::key).collect(Collectors.toCollection(TreeSet::new));
        if (!spec.version().equals(version) || !expected.equals(actual) || spec.documentedResponseCount() != documentedResponses) {
            Set<String> extra = new TreeSet<>(actual);
            extra.removeAll(expected);
            Set<String> absent = new TreeSet<>(expected);
            absent.removeAll(actual);
            throw new AssertionError("Contract scope drifted: version " + spec.version() + " (expected " + version
                    + "), documented responses " + spec.documentedResponseCount() + " (expected " + documentedResponses
                    + "), operations not advertised " + extra + ", advertised but missing " + absent);
        }
    }
}
