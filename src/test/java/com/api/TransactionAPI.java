package com.api;

import com.context.ScenarioContext;
import com.data.TestData;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utils.Json;

import java.util.Map;
import java.util.Random;

/**
 * /transactions lifecycle. Each scenario owns a fresh client and account; the transaction references both
 * (clientId + accountId), like the seeded transactions.
 */
public class TransactionAPI extends ResourceAPI {

    @Override
    protected String collection() {
        return "/transactions";
    }

    @Override
    protected String idPrefix() {
        return "TXN";
    }

    @Override
    protected Map<String, String> createParents() {
        String clientId = Fixtures.createClient().get("id").asText();
        String accountId = Fixtures.createAccount(clientId).get("id").asText();
        return Map.of("clientId", clientId, "accountId", accountId);
    }

    @Override
    protected ObjectNode newRecord(String id, Map<String, String> parents) {
        return TestData.transaction(id, parents.get("clientId"), parents.get("accountId"));
    }

    @Override
    protected ObjectNode replacement(ObjectNode current, Map<String, String> parents) {
        return TestData.transaction(current.get("id").asText(), parents.get("clientId"), parents.get("accountId"));
    }

    @Override
    protected ObjectNode patchDelta(ObjectNode current) {
        Random r = ScenarioContext.get().random();
        return Json.object()
                .put("amount", TestData.money(r, 75_000))
                .put("type", TestData.pick(r, TestData.TRANSACTION_TYPES));
    }
}
