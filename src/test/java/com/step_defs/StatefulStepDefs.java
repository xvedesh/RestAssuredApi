package com.step_defs;

import com.api.Fixtures;
import com.api.Http;
import com.context.ScenarioContext;
import com.data.Resource;
import com.data.TestData;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utils.Json;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class StatefulStepDefs {

    // ---------------------------------------------------------------- identity

    @When("I PUT a valid {string} body that carries a different id")
    public void i_put_a_valid_body_that_carries_a_different_id(String resourceName) {
        Resource resource = Resource.of(resourceName);
        ObjectNode original = ScenarioContext.get().value("record");
        String otherId = resource.newId();
        ObjectNode body = resource.bodyLike(original, otherId);
        ScenarioContext.get().put("otherId", otherId);
        ObjectNode expected = body.deepCopy().put("id", original.get("id").asText());
        ScenarioContext.get().put("expected", expected);
        CommonStepDefs.remember(Http.call(Http.authorized(), "PUT", resource.item(), body, original.get("id").asText()));
    }

    @Then("the response keeps the original id and the new values")
    public void the_response_keeps_the_original_id_and_the_new_values() {
        CommonStepDefs.last().expectStatus(200).expectBody(ScenarioContext.get().value("expected"));
    }

    @Then("the original {string} id returns the PUT body and the other id does not exist")
    public void the_original_id_returns_the_put_body_and_the_other_id_does_not_exist(String resourceName) {
        Resource resource = Resource.of(resourceName);
        ObjectNode expected = ScenarioContext.get().value("expected");
        Http.call(Http.authorized(), "GET", resource.item(), null, expected.get("id").asText()).expectStatus(200).expectBody(expected);
        Http.call(Http.authorized(), "GET", resource.item(), null, (String) ScenarioContext.get().value("otherId"))
                .expectStatus(404).expectEmptyObject();
    }

    @When("I PATCH the {string} with only a different id")
    public void i_patch_the_with_only_a_different_id(String resourceName) {
        Resource resource = Resource.of(resourceName);
        ObjectNode expected = ScenarioContext.get().value("expected");
        String otherId = resource.newId();
        ScenarioContext.get().put("otherId", otherId);
        CommonStepDefs.remember(Http.call(Http.authorized(), "PATCH", resource.item(), Json.object().put("id", otherId),
                expected.get("id").asText()));
    }

    @Then("the {string} record still has the original id")
    public void the_record_still_has_the_original_id(String resourceName) {
        Resource resource = Resource.of(resourceName);
        ObjectNode expected = ScenarioContext.get().value("expected");
        CommonStepDefs.last().expectStatus(200).expectBody(expected);
        Http.call(Http.authorized(), "GET", resource.item(), null, expected.get("id").asText()).expectStatus(200).expectBody(expected);
        Http.call(Http.authorized(), "GET", resource.item(), null, (String) ScenarioContext.get().value("otherId"))
                .expectStatus(404).expectEmptyObject();
    }

    // ---------------------------------------------------------------- relationships

    @Given("a fresh client with {int} accounts, {int} portfolios and {int} transactions on its first account")
    public void a_fresh_client_with_children(int accounts, int portfolios, int transactions) {
        ObjectNode client = Fixtures.createClient();
        String clientId = client.get("id").asText();
        Map<Resource, List<ObjectNode>> family = new EnumMap<>(Resource.class);
        family.put(Resource.CLIENT, List.of(client));
        List<ObjectNode> accountList = new ArrayList<>();
        for (int i = 0; i < accounts; i++) {
            accountList.add(Fixtures.createAccount(clientId));
        }
        List<ObjectNode> portfolioList = new ArrayList<>();
        for (int i = 0; i < portfolios; i++) {
            portfolioList.add(Fixtures.createPortfolio(clientId));
        }
        List<ObjectNode> transactionList = new ArrayList<>();
        for (int i = 0; i < transactions; i++) {
            transactionList.add(Fixtures.createTransaction(clientId, accountList.get(0).get("id").asText()));
        }
        family.put(Resource.ACCOUNT, accountList);
        family.put(Resource.PORTFOLIO, portfolioList);
        family.put(Resource.TRANSACTION, transactionList);
        ScenarioContext.get().put("family", family);
    }

    @Then("GET {string} filtered by {string} returns exactly that client's {word}")
    public void filtered_by_client(String collection, String field, String ignored) {
        Map<Resource, List<ObjectNode>> family = ScenarioContext.get().value("family");
        String clientId = family.get(Resource.CLIENT).get(0).get("id").asText();
        assertFilteredList(collection, field, clientId, family.get(Resource.of(collection)));
    }

    @Then("GET {string} filtered by {string} returns exactly the first account's {word}")
    public void filtered_by_account(String collection, String field, String ignored) {
        Map<Resource, List<ObjectNode>> family = ScenarioContext.get().value("family");
        String accountId = family.get(Resource.ACCOUNT).get(0).get("id").asText();
        List<ObjectNode> expected = new ArrayList<>();
        for (ObjectNode record : family.get(Resource.of(collection))) {
            if (accountId.equals(record.path("accountId").asText())) {
                expected.add(record);
            }
        }
        assertFilteredList(collection, field, accountId, expected);
    }

    @When("I delete that client")
    public void i_delete_that_client() {
        Map<Resource, List<ObjectNode>> family = ScenarioContext.get().value("family");
        String clientId = family.get(Resource.CLIENT).get(0).get("id").asText();
        Http.call(Http.authorized(), "DELETE", Resource.CLIENT.item(), null, clientId).expectStatus(200).expectEmptyObject();
        ScenarioContext.get().forgetCreated("/clients", clientId);
    }

    @Then("none of that client's accounts, portfolios or transactions exist any more")
    public void none_of_that_clients_children_exist() {
        Map<Resource, List<ObjectNode>> family = ScenarioContext.get().value("family");
        String clientId = family.get(Resource.CLIENT).get(0).get("id").asText();
        for (Resource child : List.of(Resource.ACCOUNT, Resource.PORTFOLIO, Resource.TRANSACTION)) {
            for (ObjectNode record : family.get(child)) {
                Http.call(Http.authorized(), "GET", child.item(), null, record.get("id").asText())
                        .expectStatus(404).expectEmptyObject();
                ScenarioContext.get().forgetCreated(child.collection(), record.get("id").asText());
            }
            assertFilteredList(child.collection(), "clientId", clientId, List.of());
        }
        Http.call(Http.authorized(), "GET", Resource.CLIENT.item(), null, clientId).expectStatus(404);
    }

    // ---------------------------------------------------------------- boundary values

    @When("I create a {string} whose {string} is {}")
    public void i_create_a_whose_is(String resourceName, String field, String value) {
        Resource resource = Resource.of(resourceName);
        ObjectNode body = resource.newRecordWithFreshParents(resource.newId());
        body.set(field, boundaryValue(value));
        ScenarioContext.get().put("resource", resource);
        ScenarioContext.get().put("sent", body);
        Http.ApiResponse response = Http.call(Http.authorized(), "POST", resource.collection(), body);
        if (response.status() == 201) {
            ScenarioContext.get().registerCreated(resource.collection(), body.get("id").asText());
        }
        CommonStepDefs.remember(response);
    }

    @Then("the create response and a fresh GET both return exactly the body that was sent")
    public void the_create_response_and_a_fresh_get_return_exactly_the_body_that_was_sent() {
        Resource resource = ScenarioContext.get().value("resource");
        ObjectNode sent = ScenarioContext.get().value("sent");
        CommonStepDefs.last().expectStatus(201).expectBody(sent);
        Http.call(Http.authorized(), "GET", resource.item(), null, sent.get("id").asText()).expectStatus(200).expectBody(sent);
    }

    @Then("the stored {string} is {} instead of the value that was sent")
    public void the_stored_is_instead_of_the_value_that_was_sent(String field, String storedValue) {
        Resource resource = ScenarioContext.get().value("resource");
        ObjectNode sent = ScenarioContext.get().value("sent");
        BigDecimal expectedStored = new BigDecimal(storedValue);
        if (expectedStored.compareTo(sent.get(field).decimalValue()) == 0) {
            throw new IllegalStateException("Characterization needs a stored value that differs from the sent value");
        }
        JsonNode created = CommonStepDefs.last().expectStatus(201).json();
        JsonNode read = Http.call(Http.authorized(), "GET", resource.item(), null, sent.get("id").asText()).expectStatus(200).json();
        for (JsonNode observed : List.of(created.get(field), read.get(field))) {
            if (observed == null || observed.decimalValue().compareTo(expectedStored) != 0) {
                throw new AssertionError(field + ": expected the documented double-rounded value " + expectedStored
                        + " but was " + observed + " (sent " + sent.get(field) + "). If the sandbox now preserves big"
                        + " integers, update the contract/audit and this characterization.");
            }
        }
    }

    @When("I create {int} accounts with seeded random balances, types, currencies and dates")
    public void i_create_accounts_with_seeded_random_values(int count) {
        Random r = ScenarioContext.get().random();
        String clientId = Fixtures.createClient().get("id").asText();
        List<ObjectNode> sent = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            ObjectNode account = TestData.account(TestData.newId("ACC"), clientId);
            account.put("balance", seededBoundaryAmount(r));
            Http.ApiResponse response = Http.call(Http.authorized(), "POST", "/accounts", account);
            if (response.status() == 201) {
                ScenarioContext.get().registerCreated("/accounts", account.get("id").asText());
            }
            List<String> diffs = Json.diff(account, response.status() == 201 ? response.json() : Json.object());
            if (response.status() != 201 || !diffs.isEmpty()) {
                failures.add("#" + i + " balance=" + account.get("balance") + " -> HTTP " + response.status() + " " + diffs);
            }
            sent.add(account);
        }
        ScenarioContext.get().put("sentAccounts", sent);
        ScenarioContext.get().put("createFailures", failures);
    }

    @Then("every create response and a fresh GET of each account return exactly the body that was sent")
    public void every_create_response_and_get_return_exactly_the_body_that_was_sent() {
        List<ObjectNode> sent = ScenarioContext.get().value("sentAccounts");
        List<String> failures = new ArrayList<>(ScenarioContext.get().<List<String>>value("createFailures"));
        for (int i = 0; i < sent.size(); i++) {
            ObjectNode account = sent.get(i);
            Http.ApiResponse read = Http.call(Http.authorized(), "GET", "/accounts/{id}", null, account.get("id").asText());
            List<String> diffs = Json.diff(account, read.status() == 200 ? read.json() : Json.object());
            if (read.status() != 200 || !diffs.isEmpty()) {
                failures.add("#" + i + " GET -> HTTP " + read.status() + " " + diffs);
            }
        }
        if (!failures.isEmpty()) {
            throw new AssertionError("Seeded round-trip failures (scenario seed " + ScenarioContext.get().seed() + "):\n  "
                    + String.join("\n  ", failures));
        }
    }

    // ---------------------------------------------------------------- seeded model-based sequence

    @Given("a fresh client for the account model")
    public void a_fresh_client_for_the_account_model() {
        ScenarioContext.get().put("modelClientId", Fixtures.createClient().get("id").asText());
    }

    @When("I run {int} seeded random create, get, put, patch and delete operations against its accounts")
    public void i_run_seeded_random_operations(int steps) {
        Random r = ScenarioContext.get().random();
        String clientId = ScenarioContext.get().value("modelClientId");
        Map<String, ObjectNode> model = new LinkedHashMap<>();
        List<String> deleted = new ArrayList<>();
        Map<String, Integer> opCounts = new LinkedHashMap<>();
        List<String> trace = new ArrayList<>();
        String[] ops = {"create", "get", "put", "patch", "delete", "getDeleted"};
        for (int step = 0; step < steps; step++) {
            String op = model.isEmpty() ? "create" : ops[r.nextInt(ops.length)];
            if (op.equals("getDeleted") && deleted.isEmpty()) {
                op = "get";
            }
            String id = null;
            try {
                switch (op) {
                    case "create": {
                        ObjectNode account = TestData.account(TestData.newId("ACC"), clientId);
                        id = account.get("id").asText();
                        Http.call(Http.authorized(), "POST", "/accounts", account).expectStatus(201).expectBody(account);
                        ScenarioContext.get().registerCreated("/accounts", id);
                        model.put(id, account);
                        break;
                    }
                    case "get":
                        id = pick(r, model);
                        Http.call(Http.authorized(), "GET", "/accounts/{id}", null, id).expectStatus(200).expectBody(model.get(id));
                        break;
                    case "put": {
                        id = pick(r, model);
                        ObjectNode replacement = TestData.account(id, clientId);
                        Http.call(Http.authorized(), "PUT", "/accounts/{id}", replacement, id).expectStatus(200).expectBody(replacement);
                        model.put(id, replacement);
                        break;
                    }
                    case "patch": {
                        id = pick(r, model);
                        ObjectNode delta = Json.object().put("balance", seededBoundaryAmount(r));
                        if (r.nextBoolean()) {
                            delta.put("currency", TestData.pick(r, TestData.CURRENCIES));
                        }
                        ObjectNode merged = model.get(id).deepCopy();
                        merged.setAll(delta);
                        Http.call(Http.authorized(), "PATCH", "/accounts/{id}", delta, id).expectStatus(200).expectBody(merged);
                        model.put(id, merged);
                        break;
                    }
                    case "delete":
                        id = pick(r, model);
                        Http.call(Http.authorized(), "DELETE", "/accounts/{id}", null, id).expectStatus(200).expectEmptyObject();
                        model.remove(id);
                        deleted.add(id);
                        ScenarioContext.get().forgetCreated("/accounts", id);
                        break;
                    default: // getDeleted
                        id = deleted.get(r.nextInt(deleted.size()));
                        Http.call(Http.authorized(), "GET", "/accounts/{id}", null, id).expectStatus(404).expectEmptyObject();
                }
            } catch (AssertionError e) {
                throw new AssertionError("Model divergence at step #" + step + " (" + op + " " + id + "), scenario seed "
                        + ScenarioContext.get().seed() + ": " + e.getMessage() + "\nTrace so far:\n  " + String.join("\n  ", trace), e);
            }
            trace.add("#" + step + " " + op + " " + id);
            opCounts.merge(op, 1, Integer::sum);
        }
        ScenarioContext.get().put("model", model);
        ScenarioContext.get().put("opCounts", opCounts);
        System.out.println("[model] scenario seed " + ScenarioContext.get().seed() + " operations " + opCounts
                + " final accounts " + model.size());
    }

    @Then("after every operation the server agreed with the model")
    public void after_every_operation_the_server_agreed_with_the_model() {
        Map<String, Integer> opCounts = ScenarioContext.get().value("opCounts");
        for (String op : List.of("create", "get", "put", "patch", "delete")) {
            if (opCounts.getOrDefault(op, 0) == 0) {
                throw new AssertionError("Seeded sequence never exercised '" + op + "' (" + opCounts
                        + "); choose a longer sequence for this seed");
            }
        }
    }

    @Then("GET {string} filtered by the client's id returns exactly the model's accounts")
    public void filtered_list_equals_model(String collection) {
        Map<String, ObjectNode> model = ScenarioContext.get().value("model");
        assertFilteredList(collection, "clientId", ScenarioContext.get().value("modelClientId"), new ArrayList<>(model.values()));
    }

    // ---------------------------------------------------------------- helpers

    private static void assertFilteredList(String collection, String field, String value, List<ObjectNode> expected) {
        JsonNode list = Http.call(Http.authorized().queryParam(field, value), "GET", collection, null).expectStatus(200).json();
        if (!list.isArray()) {
            throw new AssertionError("GET " + collection + "?" + field + "=" + value + " expected an array but was " + list);
        }
        Map<String, JsonNode> actualById = new LinkedHashMap<>();
        list.forEach(item -> actualById.put(item.path("id").asText(), item));
        List<String> problems = new ArrayList<>();
        if (actualById.size() != expected.size() || list.size() != expected.size()) {
            problems.add("expected " + expected.size() + " records but got " + list.size() + " " + actualById.keySet());
        }
        for (ObjectNode record : expected) {
            JsonNode actual = actualById.get(record.get("id").asText());
            if (actual == null) {
                problems.add("missing " + record.get("id").asText());
            } else {
                Json.diff(record, actual).forEach(d -> problems.add(record.get("id").asText() + " " + d));
            }
        }
        if (!problems.isEmpty()) {
            throw new AssertionError("GET " + collection + "?" + field + "=" + value + ":\n  - " + String.join("\n  - ", problems));
        }
    }

    private static String pick(Random r, Map<String, ObjectNode> model) {
        List<String> ids = new ArrayList<>(model.keySet());
        return ids.get(r.nextInt(ids.size()));
    }

    /**
     * Seeded amounts that stay exactly representable by the sandbox (a Node.js double): integers up to
     * 2^53 - 1, or values with at most 2 decimals and at most 12 significant digits, negative included.
     */
    static BigDecimal seededBoundaryAmount(Random r) {
        switch (r.nextInt(5)) {
            case 0:
                return BigDecimal.valueOf((long) (r.nextDouble() * 9007199254740991L));
            case 1:
                return BigDecimal.valueOf(r.nextInt(3) - 1L); // -1, 0, 1
            default:
                long cents = (long) ((r.nextDouble() * 2 - 1) * 1_000_000_000_00L);
                return BigDecimal.valueOf(cents, 2);
        }
    }

    /** Feature-file macros for values that are unreadable inline; everything else is a JSON literal. */
    private static JsonNode boundaryValue(String literal) {
        String v = literal.trim();
        if (v.equals("\"<300 x a>\"")) {
            return Json.MAPPER.getNodeFactory().textNode("a".repeat(300));
        }
        if (v.equals("\"<50 seeded assets>\"")) {
            ArrayNode assets = Json.array();
            for (int i = 0; i < 50; i++) {
                assets.add(TestData.asset());
            }
            return assets;
        }
        return Json.parse(v);
    }
}
