package com.api;

import com.context.ScenarioContext;
import com.data.TestData;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.interfaces.PayLoadValidator;
import com.utils.Json;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Real CRUD lifecycle for a json-server collection behind the {@link PayLoadValidator} contract used by
 * the {@code ClientService.feature} outline. Each operation asserts status and the exact response body;
 * {@link #get()} + {@link #validatePayload} verify the persisted state (read-after-write) and
 * {@link #validateDeletion()} verifies the record is gone (read-after-delete).
 *
 * <p>State lives in a static ThreadLocal keyed by collection because {@link APIMap} returns a new
 * instance per step.</p>
 */
public abstract class ResourceAPI implements PayLoadValidator {

    private static final ThreadLocal<Map<String, State>> STATE = ThreadLocal.withInitial(HashMap::new);

    private static final class State {
        private String id;
        private ObjectNode expected;
        private Map<String, String> parents;
        private boolean deleted;
    }

    /** Collection path, e.g. "/accounts". */
    protected abstract String collection();

    /** Identifier prefix for records this API creates, e.g. "ACC". */
    protected abstract String idPrefix();

    /** Creates (through the API) the parent records this resource references. */
    protected abstract Map<String, String> createParents();

    protected abstract ObjectNode newRecord(String id, Map<String, String> parents);

    /** Complete replacement body for PUT (same id and parent references, new values). */
    protected abstract ObjectNode replacement(ObjectNode current, Map<String, String> parents);

    /** Partial top-level update for PATCH. */
    protected abstract ObjectNode patchDelta(ObjectNode current);

    public final String item() {
        return collection() + "/{id}";
    }

    @Override
    public void post() {
        State s = new State();
        s.parents = createParents();
        s.id = TestData.newId(idPrefix());
        ObjectNode body = newRecord(s.id, s.parents);
        ScenarioContext.get().registerCreated(collection(), s.id); // before the call: see Fixtures.create
        Http.call(Http.authorized(), "POST", collection(), body).expectStatus(201).expectBody(body);
        s.expected = body;
        STATE.get().put(collection(), s);
    }

    @Override
    public JSONObject get() {
        State s = state();
        Http.ApiResponse response = Http.call(Http.authorized(), "GET", item(), null, s.id).expectStatus(200);
        return new JSONObject(response.rawBody());
    }

    @Override
    public void validatePayload(JSONObject payload) {
        State s = state();
        List<String> diffs = Json.diff(s.expected, Json.parse(payload.toString()));
        if (!diffs.isEmpty()) {
            throw new AssertionError("GET " + item() + " [" + s.id + "] persisted state differs from the last write:\n  - "
                    + String.join("\n  - ", diffs));
        }
    }

    @Override
    public void put() {
        State s = state();
        ObjectNode body = replacement(s.expected, s.parents);
        Http.call(Http.authorized(), "PUT", item(), body, s.id).expectStatus(200).expectBody(body);
        s.expected = body;
    }

    /** json-server PATCH is a shallow merge of top-level properties. */
    @Override
    public void patch() {
        State s = state();
        ObjectNode delta = patchDelta(s.expected);
        ObjectNode merged = s.expected.deepCopy();
        merged.setAll(delta);
        Http.call(Http.authorized(), "PATCH", item(), delta, s.id).expectStatus(200).expectBody(merged);
        s.expected = merged;
    }

    @Override
    public void delete() {
        State s = state();
        Http.call(Http.authorized(), "DELETE", item(), null, s.id).expectStatus(200).expectEmptyObject();
        s.deleted = true;
        ScenarioContext.get().forgetCreated(collection(), s.id);
    }

    @Override
    public void validateDeletion() {
        State s = state();
        if (!s.deleted) {
            throw new AssertionError("DELETE " + item() + " was not confirmed before validating deletion");
        }
        Http.call(Http.authorized(), "GET", item(), null, s.id).expectStatus(404).expectEmptyObject();
        JsonNode list = Http.call(Http.authorized().queryParam("id", s.id), "GET", collection(), null)
                .expectStatus(200).json();
        if (!list.isArray() || list.size() != 0) {
            throw new AssertionError("GET " + collection() + "?id=" + s.id + " still lists the deleted record: " + list);
        }
    }

    private State state() {
        State s = STATE.get().get(collection());
        if (s == null) {
            throw new IllegalStateException("No " + collection() + " record was created in this scenario (POST step missing)");
        }
        return s;
    }

    public static void clearThreadContext() {
        STATE.remove();
    }
}
