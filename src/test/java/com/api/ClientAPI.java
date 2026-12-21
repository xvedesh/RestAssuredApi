package com.api;

import com.context.ScenarioContext;
import com.pojo.Client;
import com.utils.Json;
import org.json.*;
import com.github.javafaker.Faker;
import com.interfaces.PayLoadValidator;
import org.testng.Assert;

import java.util.*;

public class ClientAPI extends BaseTest implements PayLoadValidator {
    private static final ThreadLocal<Client> client = ThreadLocal.withInitial(Client::new);
    private static final ThreadLocal<Client.Address> address = ThreadLocal.withInitial(Client.Address::new);
    private static final ThreadLocal<Boolean> deletionSuccessful = ThreadLocal.withInitial(() -> false);

    private static final Set<String> CLIENT_KEYS = Set.of("id", "firstName", "lastName", "email", "phone", "address");
    private static final Set<String> ADDRESS_KEYS = Set.of("street", "city", "state", "zipCode");

    @Override
    public void post() {
        Client body = returnBody();
        ScenarioContext.get().registerCreated(allClientsEndPoint, body.getId().toString()); // before the call: see Fixtures.create
        Http.ApiResponse response = Http.call(Http.authorized(), "POST", allClientsEndPoint, Json.MAPPER.valueToTree(body))
                .expectStatus(201);
        validatePayload(new JSONObject(response.rawBody()));
    }

    @Override
    public void patch() {
        Http.ApiResponse response = Http.call(Http.authorized(), "PATCH", clientEndPoint,
                        Json.MAPPER.valueToTree(patchBody()), client.get().getId())
                .expectStatus(200);
        validatePayload(new JSONObject(response.rawBody()));
    }

    @Override
    public void put() {
        Http.ApiResponse response = Http.call(Http.authorized(), "PUT", clientEndPoint,
                        Json.MAPPER.valueToTree(putBody()), client.get().getId())
                .expectStatus(200);
        validatePayload(new JSONObject(response.rawBody()));
    }

    @Override
    public void delete() {
        Http.ApiResponse response = Http.call(Http.authorized(), "DELETE", clientEndPoint, null, client.get().getId());
        response.expectStatus(200).expectEmptyObject();
        deletionSuccessful.set(true);
        ScenarioContext.get().forgetCreated(allClientsEndPoint, client.get().getId().toString());
    }

    @Override
    public JSONObject get() {
        Http.ApiResponse response = Http.call(Http.authorized(), "GET", clientEndPoint, null, client.get().getId())
                .expectStatus(200);
        return new JSONObject(response.rawBody());
    }

    @Override
    public void validatePayload(JSONObject payload) {

        // The response must carry exactly the client fields (no missing or unexpected properties)
        Assert.assertEquals(payload.keySet(), CLIENT_KEYS, "Client property set");
        Assert.assertEquals(payload.getJSONObject("address").keySet(), ADDRESS_KEYS, "Client address property set");

        // Define a list of attributes
        List<String> attributes = getAttributeList();

        // Generate maps from the POJO and the response payload
        Map<String, Object> pojoMap = client.get().generatePojoMap();
        Map<String, Object> responseMap = generateResponseMap(payload);

        // Iterate through the attributes and validate values
        for (String attribute : attributes) {
            Object expectedValue = pojoMap.get(attribute);
            Object actualValue = responseMap.get(attribute);
            if (attribute.equals("id") && expectedValue instanceof UUID) {
                Assert.assertEquals(actualValue, expectedValue.toString(),
                        "Value mismatch for attribute: " + attribute);
            } else {
                Assert.assertEquals(actualValue, expectedValue, "Value mismatch for attribute: " + attribute);
            }
        }
    }

    /** Deletion is confirmed by the DELETE status and by a follow-up GET that must answer 404 {}. */
    @Override
    public void validateDeletion() {
        Assert.assertTrue(deletionSuccessful.get(), "DELETE " + clientEndPoint + " did not answer HTTP 200");
        Http.call(Http.authorized(), "GET", clientEndPoint, null, client.get().getId())
                .expectStatus(404).expectEmptyObject();
        com.fasterxml.jackson.databind.JsonNode list = Http.call(
                        Http.authorized().queryParam("id", client.get().getId().toString()), "GET", allClientsEndPoint, null)
                .expectStatus(200).json();
        Assert.assertTrue(list.isArray() && list.size() == 0,
                "GET " + allClientsEndPoint + "?id=" + client.get().getId() + " still lists the deleted client: " + list);
    }

    private static Client returnBody() {
        Faker f = ScenarioContext.get().faker();
        Client currentClient = client.get();
        Client.Address currentAddress = address.get();

        currentAddress.setStreet(f.address().streetAddress());
        currentAddress.setCity(f.address().cityName());
        currentAddress.setState(f.address().stateAbbr());
        currentAddress.setZipCode(f.numerify("#####"));

        currentClient.setId(UUID.randomUUID());
        currentClient.setFirstName(f.name().firstName());
        currentClient.setLastName(f.name().lastName());
        currentClient.setEmail(f.internet().emailAddress());
        currentClient.setPhone(f.numerify("###-###-####"));
        currentClient.setAddress(currentAddress);

        return currentClient;
    }

    private static Client putBody() {
        Faker f = ScenarioContext.get().faker();
        Client currentClient = client.get();
        Client.Address currentAddress = address.get();

        currentAddress.setStreet(f.address().streetAddress());
        currentAddress.setCity(f.address().cityName());
        currentAddress.setState(f.address().stateAbbr());
        currentAddress.setZipCode(f.numerify("#####"));

        currentClient.setFirstName(f.name().firstName());
        currentClient.setLastName(f.name().lastName());
        currentClient.setEmail(f.internet().emailAddress());
        currentClient.setPhone(f.numerify("###-###-####"));
        currentClient.setAddress(currentAddress);

        return currentClient;
    }

    /** PATCH sends a complete address: json-server merges top-level keys only, so a partial address would drop fields. */
    private static Map<String, Object> patchBody() {
        Faker f = ScenarioContext.get().faker();
        Client.Address currentAddress = address.get();

        Map<String, Object> map = new LinkedHashMap<>();
        Map<String, Object> addressUpdate = new LinkedHashMap<>();

        addressUpdate.put("street", f.address().streetAddress());
        addressUpdate.put("city", f.address().cityName());
        addressUpdate.put("state", f.address().stateAbbr());
        addressUpdate.put("zipCode", f.numerify("#####"));

        map.put("address", addressUpdate);

        currentAddress.setStreet((String) addressUpdate.get("street"));
        currentAddress.setCity((String) addressUpdate.get("city"));
        currentAddress.setState((String) addressUpdate.get("state"));
        currentAddress.setZipCode((String) addressUpdate.get("zipCode"));

        return map;
    }

    private Map<String, Object> generateResponseMap(JSONObject payload) {
        Map<String, Object> responseMap = new LinkedHashMap<>();
        responseMap.put("id", payload.getString("id"));
        responseMap.put("firstName", payload.getString("firstName"));
        responseMap.put("lastName", payload.getString("lastName"));
        responseMap.put("email", payload.getString("email"));
        responseMap.put("phone", payload.getString("phone"));

        // Add address attributes to the map
        JSONObject addressObject = payload.getJSONObject("address");
        responseMap.put("street", addressObject.getString("street"));
        responseMap.put("city", addressObject.getString("city"));
        responseMap.put("state", addressObject.getString("state"));
        responseMap.put("zipCode", addressObject.getString("zipCode"));

        return responseMap;
    }

    public List<String> getAttributeList() {
        return Arrays.asList(
                "id",
                "firstName",
                "lastName",
                "email",
                "phone",
                "street",
                "city",
                "state",
                "zipCode");
    }

    public static void clearThreadContext() {
        client.remove();
        address.remove();
        deletionSuccessful.remove();
    }
}
