package com.api;

import com.contract.ContractFilter;
import com.fasterxml.jackson.databind.JsonNode;
import com.utils.Json;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

import java.util.List;

import static io.restassured.RestAssured.given;

/**
 * Thin HTTP layer shared by all resource APIs: one place for base URI, auth header, logging and the OpenAPI
 * contract filter ({@link ContractFilter}), which validates every request/response against
 * contract/openapi.yaml. Every call returns an {@link ApiResponse} whose assertions name the method + path
 * template, so a failure reads "PUT /accounts/{id} expected HTTP 200 but was 404".
 */
public final class Http {

    private static final boolean LOG_ALL = Boolean.parseBoolean(System.getProperty("http.log", "false"));

    private Http() {
    }

    /**
     * @param requestInContract false only for deliberately invalid requests (missing or forged credentials):
     *                          their responses are still contract-validated, the request is not.
     */
    private static RequestSpecification base(boolean requestInContract) {
        return base(ContractFilter.forRequest(requestInContract));
    }

    private static RequestSpecification base(ContractFilter contractFilter) {
        RequestSpecification spec = given().baseUri(BaseTest.baseURI).contentType("application/json");
        if (LOG_ALL) {
            spec.log().all();
        }
        if (ContractFilter.enabled()) {
            spec.filter(contractFilter);
        }
        return spec;
    }

    /** Authorized request for After-hook cleanup: contract-validated, not counted as operation coverage. */
    public static RequestSpecification cleanup() {
        if (!BaseTest.hasToken()) {
            BaseTest.generateToken();
        }
        return base(ContractFilter.forCleanup()).header("Authorization", BaseTest.bearerToken());
    }

    /** Authorized request whose contract violations are not reported (oracle self-check scenarios only). */
    public static RequestSpecification contractSelfCheck() {
        if (!BaseTest.hasToken()) {
            BaseTest.generateToken();
        }
        return base(ContractFilter.forSelfCheck()).header("Authorization", BaseTest.bearerToken());
    }

    /** Request carrying the scenario's bearer token (obtained through POST /auth/login). */
    public static RequestSpecification authorized() {
        if (!BaseTest.hasToken()) {
            BaseTest.generateToken();
        }
        return base(true).header("Authorization", BaseTest.bearerToken());
    }

    /** Request without an Authorization header to an operation that needs none (POST /auth/login). */
    public static RequestSpecification anonymous() {
        return base(true);
    }

    /** Request without an Authorization header to a protected operation (expected 403; out of contract). */
    public static RequestSpecification unauthenticated() {
        return base(false);
    }

    /** Request with an explicit, well-formed bearer header (in contract, e.g. a token from login). */
    public static RequestSpecification withAuthorization(String headerValue) {
        return base(true).header("Authorization", headerValue);
    }

    /** Request with a deliberately invalid Authorization header (expired, forged, malformed; out of contract). */
    public static RequestSpecification withInvalidAuthorization(String headerValue) {
        return base(false).header("Authorization", headerValue);
    }

    public static ApiResponse call(RequestSpecification spec, String method, String pathTemplate,
                                   JsonNode body, Object... pathParams) {
        if (body != null) {
            spec.body(Json.write(body));
        }
        Response response = spec.request(method, pathTemplate, pathParams);
        if (LOG_ALL) {
            response.prettyPeek();
        }
        return new ApiResponse(method, pathTemplate, pathParams, response);
    }

    /** Response wrapper with assertions whose messages identify the operation. */
    public static final class ApiResponse {
        private final String method;
        private final String pathTemplate;
        private final Object[] pathParams;
        private final Response response;
        private JsonNode json;

        ApiResponse(String method, String pathTemplate, Object[] pathParams, Response response) {
            this.method = method;
            this.pathTemplate = pathTemplate;
            this.pathParams = pathParams;
            this.response = response;
        }

        public String label() {
            StringBuilder sb = new StringBuilder(method).append(' ').append(pathTemplate);
            if (pathParams.length > 0) {
                sb.append(" ").append(java.util.Arrays.toString(pathParams));
            }
            return sb.toString();
        }

        public int status() {
            return response.getStatusCode();
        }

        public String rawBody() {
            return response.getBody().asString();
        }

        public JsonNode json() {
            if (json == null) {
                json = Json.parse(rawBody());
            }
            return json;
        }

        public Response raw() {
            return response;
        }

        public ApiResponse expectStatus(int expected) {
            if (status() != expected) {
                throw new AssertionError(label() + " expected HTTP " + expected + " but was " + status()
                        + "; body: " + Json.abbreviate(rawBody()));
            }
            return this;
        }

        /** Exact body equality (numbers by value, objects by key set, arrays by position). */
        public ApiResponse expectBody(JsonNode expected) {
            List<String> diffs = Json.diff(expected, json());
            if (!diffs.isEmpty()) {
                throw new AssertionError(label() + " response body mismatch:\n  - " + String.join("\n  - ", diffs));
            }
            return this;
        }

        /** json-server answers 404s and DELETEs with an empty JSON object. */
        public ApiResponse expectEmptyObject() {
            if (!json().isObject() || json().size() != 0) {
                throw new AssertionError(label() + " expected empty JSON object {} but was " + Json.abbreviate(rawBody()));
            }
            return this;
        }

        public ApiResponse expectMessage(String message) {
            JsonNode actual = json().get("message");
            if (actual == null || !message.equals(actual.asText()) || json().size() != 1) {
                throw new AssertionError(label() + " expected body {\"message\":\"" + message + "\"} but was "
                        + Json.abbreviate(rawBody()));
            }
            return this;
        }
    }
}
