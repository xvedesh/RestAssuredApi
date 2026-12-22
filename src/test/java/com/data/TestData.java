package com.data;

import com.context.ScenarioContext;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.javafaker.Faker;
import com.utils.Json;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Synthetic record generators. Field values come from the scenario's seeded {@link Random}/{@link Faker}
 * (reproducible with {@code -Dtest.seed}); identifiers are random UUIDs with a resource prefix so parallel
 * scenarios and reruns never share or collide on a record.
 */
public final class TestData {

    public static final List<String> ACCOUNT_TYPES = List.of("Investment", "Savings", "Checking");
    public static final List<String> TRANSACTION_TYPES = List.of("Deposit", "Withdrawal");
    public static final List<String> ASSET_TYPES = List.of("Stock", "Bond", "ETF");
    public static final List<String> CURRENCIES = List.of("USD", "EUR", "GBP");

    private TestData() {
    }

    public static String newId(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }

    public static ObjectNode client(String id) {
        Faker f = ScenarioContext.get().faker();
        ObjectNode address = Json.object()
                .put("street", f.address().streetAddress())
                .put("city", f.address().cityName())
                .put("state", f.address().stateAbbr())
                .put("zipCode", f.numerify("#####"));
        ObjectNode client = Json.object()
                .put("id", id)
                .put("firstName", f.name().firstName())
                .put("lastName", f.name().lastName())
                .put("email", f.internet().emailAddress())
                .put("phone", f.numerify("###-###-####"));
        client.set("address", address);
        return client;
    }

    public static ObjectNode account(String id, String clientId) {
        Random r = ScenarioContext.get().random();
        return Json.object()
                .put("id", id)
                .put("clientId", clientId)
                .put("type", pick(r, ACCOUNT_TYPES))
                .put("balance", money(r, 1_000_000))
                .put("currency", pick(r, CURRENCIES))
                .put("creationDate", date(r));
    }

    public static ObjectNode portfolio(String id, String clientId) {
        Random r = ScenarioContext.get().random();
        Faker f = ScenarioContext.get().faker();
        ObjectNode portfolio = Json.object()
                .put("id", id)
                .put("clientId", clientId)
                .put("name", f.company().name() + " Fund");
        ArrayNode assets = portfolio.putArray("assets");
        int count = 1 + r.nextInt(3);
        for (int i = 0; i < count; i++) {
            assets.add(asset());
        }
        return portfolio;
    }

    public static ObjectNode asset() {
        Random r = ScenarioContext.get().random();
        Faker f = ScenarioContext.get().faker();
        return Json.object()
                .put("assetId", "ASSET-" + f.numerify("######"))
                .put("type", pick(r, ASSET_TYPES))
                .put("name", f.company().name())
                .put("quantity", 1 + r.nextInt(1000))
                .put("currentValue", money(r, 250_000));
    }

    public static ObjectNode transaction(String id, String clientId, String accountId) {
        Random r = ScenarioContext.get().random();
        return Json.object()
                .put("id", id)
                .put("clientId", clientId)
                .put("accountId", accountId)
                .put("date", date(r))
                .put("type", pick(r, TRANSACTION_TYPES))
                .put("amount", money(r, 50_000))
                .put("currency", pick(r, CURRENCIES));
    }

    /** Positive amount with two decimals in [0.01, max]. */
    public static BigDecimal money(Random r, int max) {
        long cents = 1 + (long) (r.nextDouble() * max * 100L);
        return BigDecimal.valueOf(cents, 2);
    }

    public static String date(Random r) {
        return LocalDate.of(2020, 1, 1).plusDays(r.nextInt(2200)).toString();
    }

    public static <T> T pick(Random r, List<T> values) {
        return values.get(r.nextInt(values.size()));
    }
}
