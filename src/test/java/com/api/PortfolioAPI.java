package com.api;

import com.data.TestData;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utils.Json;

import java.util.Map;

/** /portfolios lifecycle. Each scenario owns a fresh parent client (portfolios reference clientId). */
public class PortfolioAPI extends ResourceAPI {

    @Override
    protected String collection() {
        return "/portfolios";
    }

    @Override
    protected String idPrefix() {
        return "PRT";
    }

    @Override
    protected Map<String, String> createParents() {
        return Map.of("clientId", Fixtures.createClient().get("id").asText());
    }

    @Override
    protected ObjectNode newRecord(String id, Map<String, String> parents) {
        return TestData.portfolio(id, parents.get("clientId"));
    }

    @Override
    protected ObjectNode replacement(ObjectNode current, Map<String, String> parents) {
        return TestData.portfolio(current.get("id").asText(), parents.get("clientId"));
    }

    /** Renames the portfolio and replaces the assets array (arrays are replaced, never merged). */
    @Override
    protected ObjectNode patchDelta(ObjectNode current) {
        ObjectNode delta = Json.object().put("name", current.get("name").asText() + " (rebalanced)");
        ArrayNode assets = delta.putArray("assets");
        assets.add(TestData.asset());
        return delta;
    }
}
