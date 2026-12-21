package com.utils;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.TreeSet;

/**
 * JSON helpers with exact number handling.
 *
 * <p>RestAssured's JsonPath parses decimals as {@code float} by default, which silently changes values such as
 * 1234.56. All body comparisons in this framework therefore parse with BigDecimal/BigInteger and compare
 * numbers by value ({@code 1.50 == 1.5}), objects by key set and arrays by position.</p>
 */
public final class Json {

    public static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.USE_BIG_INTEGER_FOR_INTS)
            .enable(com.fasterxml.jackson.core.JsonGenerator.Feature.WRITE_BIGDECIMAL_AS_PLAIN);

    private Json() {
    }

    public static JsonNode parse(String body) {
        try {
            return MAPPER.readTree(body == null || body.isEmpty() ? "null" : body);
        } catch (JsonProcessingException e) {
            throw new AssertionError("Response body is not valid JSON: " + abbreviate(body), e);
        }
    }

    public static ObjectNode object() {
        return MAPPER.createObjectNode();
    }

    public static ArrayNode array() {
        return MAPPER.createArrayNode();
    }

    public static String write(JsonNode node) {
        try {
            return MAPPER.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Returns human-readable differences ("/path: expected X but was Y"); empty when equal. */
    public static List<String> diff(JsonNode expected, JsonNode actual) {
        List<String> out = new ArrayList<>();
        diff("", expected, actual, out);
        return out;
    }

    public static boolean equivalent(JsonNode expected, JsonNode actual) {
        return diff(expected, actual).isEmpty();
    }

    private static void diff(String path, JsonNode expected, JsonNode actual, List<String> out) {
        String here = path.isEmpty() ? "/" : path;
        if (expected == null || actual == null || expected.isMissingNode() || actual.isMissingNode()) {
            if (!(isAbsent(expected) && isAbsent(actual))) {
                out.add(here + ": expected " + describe(expected) + " but was " + describe(actual));
            }
            return;
        }
        if (expected.isNumber() && actual.isNumber()) {
            if (expected.decimalValue().compareTo(actual.decimalValue()) != 0) {
                out.add(here + ": expected " + expected + " but was " + actual);
            }
            return;
        }
        if (expected.getNodeType() != actual.getNodeType()) {
            out.add(here + ": expected " + describe(expected) + " but was " + describe(actual));
            return;
        }
        if (expected.isObject()) {
            TreeSet<String> keys = new TreeSet<>();
            expected.fieldNames().forEachRemaining(keys::add);
            actual.fieldNames().forEachRemaining(keys::add);
            for (String key : keys) {
                diff(path + "/" + key, expected.get(key), actual.get(key), out);
            }
            return;
        }
        if (expected.isArray()) {
            if (expected.size() != actual.size()) {
                out.add(here + ": expected array of " + expected.size() + " items but was " + actual.size());
            }
            Iterator<JsonNode> e = expected.elements();
            Iterator<JsonNode> a = actual.elements();
            int i = 0;
            while (e.hasNext() && a.hasNext()) {
                diff(path + "/" + i++, e.next(), a.next(), out);
            }
            return;
        }
        if (!expected.equals(actual)) {
            out.add(here + ": expected " + expected + " but was " + actual);
        }
    }

    private static boolean isAbsent(JsonNode node) {
        return node == null || node.isMissingNode();
    }

    private static String describe(JsonNode node) {
        if (isAbsent(node)) {
            return "<absent>";
        }
        return node.getNodeType().name().toLowerCase() + " " + abbreviate(node.toString());
    }

    public static String abbreviate(String text) {
        if (text == null) {
            return "null";
        }
        return text.length() <= 300 ? text : text.substring(0, 300) + "...(" + text.length() + " chars)";
    }
}
