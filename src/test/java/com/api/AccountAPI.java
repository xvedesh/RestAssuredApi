package com.api;

import com.context.ScenarioContext;
import com.data.TestData;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.Random;

/** /accounts lifecycle. Each scenario owns a fresh parent client (accounts reference clientId). */
public class AccountAPI extends ResourceAPI {

    @Override
    protected String collection() {
        return "/accounts";
    }

    @Override
    protected String idPrefix() {
        return "ACC";
    }

    @Override
    protected Map<String, String> createParents() {
        return Map.of("clientId", Fixtures.createClient().get("id").asText());
    }

    @Override
    protected ObjectNode newRecord(String id, Map<String, String> parents) {
        return TestData.account(id, parents.get("clientId"));
    }

    @Override
    protected ObjectNode replacement(ObjectNode current, Map<String, String> parents) {
        return TestData.account(current.get("id").asText(), parents.get("clientId"));
    }

    @Override
    protected ObjectNode patchDelta(ObjectNode current) {
        Random r = ScenarioContext.get().random();
        return com.utils.Json.object()
                .put("balance", TestData.money(r, 2_000_000))
                .put("type", TestData.pick(r, TestData.ACCOUNT_TYPES));
    }
}
