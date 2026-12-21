package com.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utils.ConfigurationReader;
import com.utils.Json;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

public class BaseTest {

    private static final ThreadLocal<String> token = ThreadLocal.withInitial(() -> "");
    public static final String baseURI =
            System.getProperty(
                    "baseURI",
                    Optional.ofNullable(System.getenv("BASE_URI"))
                            .orElse(ConfigurationReader.getProperty("baseURI"))
            );
    public static final String authEndPoint = ConfigurationReader.getProperty("authEndPoint");
    public static final String clientEndPoint = ConfigurationReader.getProperty("clientEndPoint");
    public static final String allClientsEndPoint = ConfigurationReader.getProperty("allClientsEndPoint");
    public static final String accountsEndPoint = ConfigurationReader.getProperty("accountEndPoint");
    public static final String transactionsEndPoint = ConfigurationReader.getProperty("transactionEndPoint");
    public static final String portfolioEndPoint = ConfigurationReader.getProperty("portfolioEndPoint");

    /**
     * Logs in with the configured synthetic user and stores the bearer token for the current thread.
     * Asserts HTTP 200 and a non-empty token (the baseline stored "Bearer null" on a failed login and
     * let later steps fail far from the cause - or pass, for resources that sent no request at all).
     */
    public static void generateToken() {
        Http.ApiResponse login = login(ConfigurationReader.getProperty("username"),
                ConfigurationReader.getProperty("password"));
        login.expectStatus(200);
        JsonNode accessToken = login.json().get("accessToken");
        if (accessToken == null || !accessToken.isTextual() || accessToken.asText().split("\\.").length != 3) {
            throw new AssertionError("POST " + authEndPoint + " returned no JWT accessToken: " + login.rawBody());
        }
        token.set("Bearer " + accessToken.asText());
    }

    /** Raw login call (no assertions) for authentication scenarios. */
    public static Http.ApiResponse login(String username, String password) {
        ObjectNode credentials = Json.object();
        if (username != null) {
            credentials.put("username", username);
        }
        if (password != null) {
            credentials.put("password", password);
        }
        return Http.call(Http.anonymous(), "POST", authEndPoint, credentials);
    }

    public static boolean hasToken() {
        return !token.get().isEmpty();
    }

    public static String bearerToken() {
        return token.get();
    }

    public static Map<String, String> returnCredentials() {
        Map<String,String> map = new LinkedHashMap<>();
        map.put("username", ConfigurationReader.getProperty("username"));
        map.put("password", ConfigurationReader.getProperty("password"));

        return map;
    }

    public static Map<String, String> returnAuthHeaders() {
        Map<String,String> map = new HashMap<>();
        map.put("Authorization", token.get());
        map.put("Content-Type", "application/json");
        return map;
    }

    public static void clearThreadContext() {
        token.remove();
    }
}
