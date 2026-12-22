package com.data;

import com.api.Fixtures;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Locale;

/** The four advertised sandbox collections and how to build valid records for them. */
public enum Resource {
    CLIENT("/clients", "CLI"),
    ACCOUNT("/accounts", "ACC"),
    PORTFOLIO("/portfolios", "PRT"),
    TRANSACTION("/transactions", "TXN");

    private final String collection;
    private final String idPrefix;

    Resource(String collection, String idPrefix) {
        this.collection = collection;
        this.idPrefix = idPrefix;
    }

    public String collection() {
        return collection;
    }

    public String item() {
        return collection + "/{id}";
    }

    public String newId() {
        return TestData.newId(idPrefix);
    }

    /** Accepts "account", "accounts" or "/accounts". */
    public static Resource of(String name) {
        String n = name.trim().toLowerCase(Locale.ROOT).replace("/", "");
        for (Resource r : values()) {
            String plural = r.collection.substring(1);
            if (n.equals(plural) || n.equals(plural.substring(0, plural.length() - 1))) {
                return r;
            }
        }
        throw new IllegalArgumentException("Unknown resource: " + name);
    }

    /** Creates the parents a new record needs (through the API) and returns an unsent, valid body. */
    public ObjectNode newRecordWithFreshParents(String id) {
        switch (this) {
            case CLIENT:
                return TestData.client(id);
            case ACCOUNT:
                return TestData.account(id, Fixtures.createClient().get("id").asText());
            case PORTFOLIO:
                return TestData.portfolio(id, Fixtures.createClient().get("id").asText());
            case TRANSACTION:
                String clientId = Fixtures.createClient().get("id").asText();
                return TestData.transaction(id, clientId, Fixtures.createAccount(clientId).get("id").asText());
            default:
                throw new IllegalStateException(name());
        }
    }

    /** A valid body for {@code id} that keeps the parent references of {@code existing} (no new parents). */
    public ObjectNode bodyLike(ObjectNode existing, String id) {
        switch (this) {
            case CLIENT:
                return TestData.client(id);
            case ACCOUNT:
                return TestData.account(id, existing.get("clientId").asText());
            case PORTFOLIO:
                return TestData.portfolio(id, existing.get("clientId").asText());
            case TRANSACTION:
                return TestData.transaction(id, existing.get("clientId").asText(), existing.get("accountId").asText());
            default:
                throw new IllegalStateException(name());
        }
    }

    /** Creates a valid record (with fresh parents) through the API and registers it for cleanup. */
    public ObjectNode create() {
        return Fixtures.create(collection, newRecordWithFreshParents(newId()));
    }
}
