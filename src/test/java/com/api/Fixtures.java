package com.api;

import com.context.ScenarioContext;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.data.TestData;

/**
 * Creates the parent records a scenario needs (a fresh client per scenario, a fresh account for
 * transactions). Scenarios never attach children to seeded or shared records, because json-server removes
 * every orphaned child on any later DELETE (see docs/quality/coverage-audit.md, finding F7) - sharing parents
 * across parallel scenarios would make reads nondeterministic.
 */
public final class Fixtures {

    private Fixtures() {
    }

    /** POST + assert 201 and exact echo; registers the record for cleanup. */
    public static ObjectNode create(String collection, ObjectNode body) {
        // Registered before the call: a POST that succeeds server-side but fails an assertion (or the contract
        // filter) must still be cleaned up. Cleanup tolerates 404 for records that were never created.
        ScenarioContext.get().registerCreated(collection, body.get("id").asText());
        Http.call(Http.authorized(), "POST", collection, body).expectStatus(201).expectBody(body);
        return body;
    }

    public static ObjectNode createClient() {
        return create("/clients", TestData.client(TestData.newId("CLI")));
    }

    public static ObjectNode createAccount(String clientId) {
        return create("/accounts", TestData.account(TestData.newId("ACC"), clientId));
    }

    public static ObjectNode createPortfolio(String clientId) {
        return create("/portfolios", TestData.portfolio(TestData.newId("PRT"), clientId));
    }

    public static ObjectNode createTransaction(String clientId, String accountId) {
        return create("/transactions", TestData.transaction(TestData.newId("TXN"), clientId, accountId));
    }

    /** Best-effort cleanup used by the @After hook; not an assertion (404 = already gone). */
    /**
     * Deletes one record created by the scenario. 404 is fine (already removed, e.g. by a cascade).
     *
     * @return null if cleanup succeeded, otherwise the problem (unexpected status or contract violation)
     */
    public static String deleteQuietly(String collection, String id) {
        try {
            int status = Http.call(Http.cleanup(), "DELETE", collection + "/{id}", null, id).status();
            if (status != 200 && status != 404) {
                return "DELETE " + collection + "/" + id + " returned HTTP " + status;
            }
            return null;
        } catch (RuntimeException | AssertionError e) {
            return "DELETE " + collection + "/" + id + " failed: " + e.getMessage();
        }
    }
}
