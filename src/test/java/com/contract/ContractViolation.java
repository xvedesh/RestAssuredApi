package com.contract;

import com.atlassian.oai.validator.report.ValidationReport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utils.Json;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One failed contract check of one interaction, rendered as
 * {@code CONTRACT VIOLATION <METHOD> <path template> (<operationId>) -> HTTP <status>} followed by one
 * "expected ... / actual ..." line per validator finding.
 */
final class ContractViolation {

    private static final Pattern TYPE = Pattern.compile("Instance type \\((\\w+)\\) does not match any allowed primitive type \\(allowed: (\\[[^]]*])\\)");
    private static final Pattern REQUIRED = Pattern.compile("missing required properties \\((\\[[^]]*])\\)");
    private static final Pattern ADDITIONAL = Pattern.compile("not allowed by the schema: (\\[[^]]*])");
    private static final Pattern STATUS = Pattern.compile("Response status (\\d{3}) not defined");
    private static final Pattern CONTENT_TYPE = Pattern.compile("Content-Type header '([^']*)' does not match any allowed types\\. Must be one of: (\\[[^]]*])");

    private final String origin;
    private final String method;
    private final String path;
    private final String template;
    private final String operationId;
    private final int status;
    private final List<Finding> findings = new ArrayList<>();

    static final class Finding {
        final String key;
        final String pointer;
        final String expected;
        final String actual;
        final String detail;

        Finding(String key, String pointer, String expected, String actual, String detail) {
            this.key = key;
            this.pointer = pointer;
            this.expected = expected;
            this.actual = actual;
            this.detail = detail;
        }
    }

    /** @param origin "test" for steps, "cleanup" for After-hook deletes */
    ContractViolation(String origin, String method, String path, SpecOperations.SpecOperation op, int status,
                      List<ValidationReport.Message> messages, String requestBody, String responseBody) {
        this.origin = origin;
        this.method = method;
        this.path = path;
        this.template = op != null ? op.pathTemplate() : path;
        this.operationId = op != null ? op.operationId() : "<not in contract>";
        this.status = status;
        for (ValidationReport.Message m : messages) {
            String pointer = m.getContext().flatMap(ValidationReport.MessageContext::getPointers)
                    .map(ValidationReport.MessageContext.Pointers::getInstance).orElse("");
            if ("/".equals(pointer)) {
                pointer = ""; // the validator's name for the document root
            }
            String body = m.getKey().startsWith("validation.request") ? requestBody : responseBody;
            String text = m.getMessage().replaceAll("\\s+", " ").trim();
            findings.add(describe(m.getKey(), pointer, text, body, op));
        }
    }

    private Finding describe(String key, String pointer, String text, String body, SpecOperations.SpecOperation op) {
        String actualValue = valueAt(body, pointer);
        Matcher t = TYPE.matcher(text);
        if (t.find()) {
            String allowed = t.group(2).replace("\"", "").replace("[integer,number]", "number");
            return new Finding(key, pointer, "type " + allowed,
                    t.group(1) + " " + actualValue, text);
        }
        Matcher r = REQUIRED.matcher(text);
        if (r.find()) {
            return new Finding(key, pointer, "required properties " + r.group(1).replace("\"", "") + " present",
                    "absent; object has " + fieldNames(body, pointer), text);
        }
        Matcher a = ADDITIONAL.matcher(text);
        if (a.find()) {
            return new Finding(key, pointer, "only properties defined by the schema",
                    "unexpected properties " + a.group(1).replace("\"", ""), text);
        }
        Matcher c = CONTENT_TYPE.matcher(text);
        if (c.find()) {
            return new Finding(key, pointer, "Content-Type " + c.group(2), "Content-Type " + c.group(1), text);
        }
        Matcher s = STATUS.matcher(text);
        if (s.find()) {
            return new Finding(key, pointer, "HTTP " + (op != null ? String.join(" | ", op.documentedStatuses()) : "?"),
                    "HTTP " + s.group(1), text);
        }
        return new Finding(key, pointer, "conforms to the contract", pointer.isEmpty() ? "see validator message" : actualValue, text);
    }

    private static String valueAt(String body, String pointer) {
        if (body == null || body.isEmpty()) {
            return "<no body>";
        }
        try {
            JsonNode node = Json.parse(body).at(pointer.isEmpty() ? "" : pointer);
            return node.isMissingNode() ? "<absent>" : Json.abbreviate(node.toString());
        } catch (AssertionError | IllegalArgumentException e) {
            return "<non-JSON body>";
        }
    }

    private static String fieldNames(String body, String pointer) {
        try {
            JsonNode node = Json.parse(body).at(pointer.isEmpty() ? "" : pointer);
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            return names.toString();
        } catch (AssertionError | IllegalArgumentException e) {
            return "<non-JSON body>";
        }
    }

    String operationKey() {
        return method + " " + template;
    }

    int status() {
        return status;
    }

    /** Stable identity of the finding set, for de-duplication across the run. */
    String signature() {
        StringBuilder sb = new StringBuilder(origin).append(':');
        findings.forEach(f -> sb.append(f.key).append('@').append(f.pointer).append(';'));
        return sb.toString();
    }

    String describe() {
        StringBuilder sb = new StringBuilder("CONTRACT VIOLATION ").append(method).append(' ').append(template)
                .append(" (").append(operationId).append(") -> HTTP ").append(status);
        if ("cleanup".equals(origin)) {
            sb.append("  [during scenario cleanup]");
        }
        if (!template.equals(path)) {
            sb.append("  [request path ").append(path).append(']');
        }
        for (Finding f : findings) {
            sb.append("\n  - ").append(f.key).append(f.pointer.isEmpty() ? "" : " at " + f.pointer)
                    .append(": expected ").append(f.expected).append(", actual ").append(f.actual)
                    .append("\n      validator: ").append(f.detail);
        }
        return sb.toString();
    }

    ObjectNode toJson() {
        ObjectNode node = Json.object();
        node.put("origin", origin).put("method", method).put("path", template).put("requestPath", path).put("operationId", operationId)
                .put("status", status);
        ArrayNode list = node.putArray("findings");
        for (Finding f : findings) {
            list.addObject().put("key", f.key).put("pointer", f.pointer).put("expected", f.expected)
                    .put("actual", f.actual).put("validatorMessage", f.detail);
        }
        return node;
    }
}
