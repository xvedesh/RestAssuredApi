package com.ai;

import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.model.SimpleRequest;
import com.atlassian.oai.validator.report.ValidationReport;
import com.contract.ContractFilter;
import com.contract.SpecOperations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.fge.jsonschema.core.exceptions.ProcessingException;
import com.github.fge.jsonschema.core.report.LogLevel;
import com.github.fge.jsonschema.core.report.ProcessingMessage;
import com.github.fge.jsonschema.core.report.ProcessingReport;
import com.github.fge.jsonschema.main.JsonSchema;
import com.github.fge.jsonschema.main.JsonSchemaFactory;
import com.utils.Json;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Deterministic gate for AI-proposed test-case intents. A proposal is data, never code: nothing in it is
 * executed, requested or followed. Each proposal is checked, in this order, and rejected with the first
 * failing reason:
 * <ol>
 *   <li>SCHEMA: matches {@code #/definitions/proposal} of ai-proposals/schema/test-intent-proposals.schema.json</li>
 *   <li>BASE_URL: plain http on localhost / 127.0.0.1 / [::1], no credentials, path, query or fragment</li>
 *   <li>OPERATION_NOT_IN_SPEC: the path is not a path of contract/openapi.yaml</li>
 *   <li>METHOD_NOT_DEFINED: the path exists, the method does not</li>
 *   <li>STATUS_NOT_DOCUMENTED: the expected status is not a documented response of that operation</li>
 *   <li>AUTH_INCONSISTENT: an operation that requires a bearer token is called without a valid one
 *       (auth none / expired-token / wrong-key-token) but the proposal expects anything other than 401/403</li>
 *   <li>PATH_PARAMS_INVALID: path parameters do not match the template variables exactly, or a value is
 *       empty or contains a character that would change the URL ('/', '?', '#', '\\')</li>
 *   <li>QUERY_PARAMETER_NOT_IN_SPEC: a query parameter the operation does not define</li>
 *   <li>REQUEST_BODY_VIOLATES_CONTRACT: the request body is missing although required, present although the
 *       operation takes none, or breaks the operation's request schema</li>
 *   <li>REQUEST_VIOLATES_CONTRACT: any other validator ERROR for the reconstructed request (security
 *       findings excluded, because missing or invalid credentials are handled by AUTH_INCONSISTENT)</li>
 * </ol>
 * Survivors are ACCEPTED_PENDING_REVIEW: a person still decides whether the intent is worth a test and
 * writes that test. The gate only removes proposals that cannot be correct for this contract.
 */
public final class ProposalGate {

    public static final String SCHEMA = "ai-proposals/schema/test-intent-proposals.schema.json";
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]", "::1");

    private final SpecOperations spec;
    private final JsonSchema envelopeSchema;
    private final JsonSchema proposalSchema;

    public static final class Decision {
        public final String id;
        public final String title;
        public final String operation;
        public final String decision;
        public final String reason;
        public final String detail;
        public final String coverageGap;

        Decision(String id, String title, String operation, String decision, String reason, String detail, String coverageGap) {
            this.id = id;
            this.title = title;
            this.operation = operation;
            this.decision = decision;
            this.reason = reason;
            this.detail = detail;
            this.coverageGap = coverageGap;
        }

        public boolean accepted() {
            return "ACCEPTED_PENDING_REVIEW".equals(decision);
        }
    }

    public static final class Result {
        public final JsonNode provenance;
        public final List<Decision> decisions;

        Result(JsonNode provenance, List<Decision> decisions) {
            this.provenance = provenance;
            this.decisions = decisions;
        }
    }

    public ProposalGate(SpecOperations spec, Path schemaPath) throws IOException, ProcessingException {
        this.spec = spec;
        JsonNode schema = Json.MAPPER.readTree(schemaPath.toFile());
        JsonSchemaFactory factory = JsonSchemaFactory.byDefault();
        this.envelopeSchema = factory.getJsonSchema(schema);
        this.proposalSchema = factory.getJsonSchema(schema, "/definitions/proposal");
    }

    /**
     * @param coverageReport operation-coverage.json (baseline or current run) used to annotate whether an accepted
     *                       intent targets a documented response that the report says was never exercised
     */
    public Result evaluate(JsonNode file, JsonNode coverageReport) throws ProcessingException {
        List<String> envelopeErrors = errors(envelopeSchema.validate(file));
        if (!envelopeErrors.isEmpty()) {
            throw new IllegalArgumentException("Proposal file rejected as a whole (envelope schema): " + envelopeErrors);
        }
        List<Decision> decisions = new ArrayList<>();
        for (JsonNode p : file.get("proposals")) {
            decisions.add(evaluateOne(p, coverageReport));
        }
        return new Result(file.get("provenance"), decisions);
    }

    private Decision evaluateOne(JsonNode p, JsonNode coverage) throws ProcessingException {
        String id = safe(p.path("id").asText("<no id>"), 12);
        String title = safe(p.path("title").asText(""), 80);
        String method = p.path("operation").path("method").asText("").toUpperCase(Locale.ROOT);
        String path = p.path("operation").path("path").asText("");
        String operation = safe(method + " " + path, 60);

        List<String> schemaErrors = errors(proposalSchema.validate(p, true)); // deep: report every violation
        if (!schemaErrors.isEmpty()) {
            return reject(id, title, operation, "SCHEMA", String.join("; ", schemaErrors));
        }
        String baseUrlProblem = baseUrlProblem(p.get("baseUrl").asText());
        if (baseUrlProblem != null) {
            return reject(id, title, operation, "BASE_URL", baseUrlProblem);
        }
        // Exact template first ("/accounts/{id}"), then a concrete path ("/accounts/A123456").
        Optional<SpecOperations.SpecOperation> op = spec.find(method, path);
        if (!op.isPresent()) {
            op = spec.match(method, path);
        }
        if (!op.isPresent()) {
            Set<String> methods = new TreeSet<>(spec.methodsFor(path));
            for (SpecOperations.SpecOperation candidate : spec.operations()) {
                if (spec.match(candidate.method(), path).filter(m -> m == candidate).isPresent()) {
                    methods.add(candidate.method());
                }
            }
            if (methods.isEmpty()) {
                return reject(id, title, operation, "OPERATION_NOT_IN_SPEC", "path " + safe(path, 60)
                        + " is not defined by contract " + spec.version() + "; defined paths: " + definedPaths());
            }
            return reject(id, title, operation, "METHOD_NOT_DEFINED", method + " is not defined for " + safe(path, 60)
                    + " in contract " + spec.version() + "; defined methods: " + methods);
        }
        SpecOperations.SpecOperation operationDef = op.get();
        String status = String.valueOf(p.path("expected").path("status").asInt());
        if (!operationDef.documentedStatuses().contains(status)) {
            return reject(id, title, operation, "STATUS_NOT_DOCUMENTED", "HTTP " + status + " is not a documented response of "
                    + operationDef.key() + " (" + operationDef.operationId() + "); documented: " + operationDef.documentedStatuses());
        }
        String auth = p.get("auth").asText();
        if (operationDef.requiresAuth() && !"bearer".equals(auth) && !"401".equals(status) && !"403".equals(status)) {
            return reject(id, title, operation, "AUTH_INCONSISTENT", operationDef.key() + " requires a bearer token; with auth "
                    + safe(auth, 20) + " only 401/403 can be expected, not HTTP " + status);
        }
        JsonNode request = p.path("request");
        String pathProblem = pathParamsProblem(operationDef, path, request.path("pathParams"));
        if (pathProblem != null) {
            return reject(id, title, operation, "PATH_PARAMS_INVALID", pathProblem);
        }
        Set<String> unknownQuery = new TreeSet<>();
        request.path("query").fieldNames().forEachRemaining(unknownQuery::add);
        unknownQuery.removeAll(operationDef.queryParameters());
        if (!unknownQuery.isEmpty()) {
            return reject(id, title, operation, "QUERY_PARAMETER_NOT_IN_SPEC", "query parameter(s) " + safe(unknownQuery.toString(), 60)
                    + " not defined for " + operationDef.key() + "; defined: " + operationDef.queryParameters());
        }
        JsonNode body = request.get("body");
        if (body == null && operationDef.requestBodyRequired()) {
            return reject(id, title, operation, "REQUEST_BODY_VIOLATES_CONTRACT", operationDef.key() + " requires a request body; none given");
        }
        List<ValidationReport.Message> errors = requestErrors(operationDef, path, request, body, auth);
        List<String> bodyErrors = messages(errors, true);
        if (!bodyErrors.isEmpty()) {
            return reject(id, title, operation, "REQUEST_BODY_VIOLATES_CONTRACT", operationDef.key() + ": " + String.join("; ", bodyErrors));
        }
        List<String> otherErrors = messages(errors, false);
        if (!otherErrors.isEmpty()) {
            return reject(id, title, operation, "REQUEST_VIOLATES_CONTRACT", operationDef.key() + ": " + String.join("; ", otherErrors));
        }
        return new Decision(id, title, operationDef.key(), "ACCEPTED_PENDING_REVIEW", "-",
                "in contract " + spec.version() + " as " + operationDef.operationId() + " -> HTTP " + status + "; needs independent review",
                gapNote(coverage, operationDef, status));
    }

    /** Path parameters must name exactly the template variables, with non-empty values that keep the path intact. */
    static String pathParamsProblem(SpecOperations.SpecOperation op, String proposalPath, JsonNode pathParams) {
        Set<String> given = new TreeSet<>();
        pathParams.fieldNames().forEachRemaining(given::add);
        boolean templated = proposalPath.contains("{");
        Set<String> expected = templated ? new TreeSet<>(op.pathVariables()) : new TreeSet<>();
        if (!given.equals(expected)) {
            return "path parameters " + safe(given.toString(), 40) + " do not match the variables " + expected + " of "
                    + (templated ? op.pathTemplate() : "the concrete path " + safe(proposalPath, 40));
        }
        Iterator<Map.Entry<String, JsonNode>> it = pathParams.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            String v = e.getValue().asText();
            if (v.trim().isEmpty() || v.matches(".*[/?#\\\\].*")) {
                return "path parameter " + safe(e.getKey(), 20) + "=\"" + safe(v, 40)
                        + "\" is empty or contains '/', '?', '#' or '\\' (it would not address " + op.pathTemplate() + ")";
            }
        }
        return null;
    }

    /** Reconstructs the proposed request and validates it against the contract (all levels, ERROR only). */
    private List<ValidationReport.Message> requestErrors(SpecOperations.SpecOperation op, String proposalPath, JsonNode request,
                                                         JsonNode body, String auth) {
        String concrete = proposalPath.contains("{") ? op.pathTemplate() : proposalPath;
        Iterator<Map.Entry<String, JsonNode>> params = request.path("pathParams").fields();
        while (params.hasNext()) {
            Map.Entry<String, JsonNode> e = params.next();
            concrete = concrete.replace("{" + e.getKey() + "}", encode(e.getValue().asText()));
        }
        SimpleRequest.Builder builder = new SimpleRequest.Builder(Request.Method.valueOf(op.method()), concrete);
        Iterator<Map.Entry<String, JsonNode>> query = request.path("query").fields();
        while (query.hasNext()) {
            Map.Entry<String, JsonNode> e = query.next();
            builder.withQueryParam(e.getKey(), e.getValue().asText());
        }
        if (body != null) {
            builder.withContentType("application/json").withBody(Json.write(body));
        }
        if (!"none".equals(auth)) {
            // Synthetic placeholder: the gate never holds or sends a real token.
            builder.withAuthorization("Bearer gate.placeholder.token");
        }
        return ContractFilter.validator().validateRequest(builder.build()).getMessages().stream()
                .filter(m -> m.getLevel() == ValidationReport.Level.ERROR && !m.getKey().startsWith("validation.request.security"))
                .collect(Collectors.toList());
    }

    private static List<String> messages(List<ValidationReport.Message> errors, boolean body) {
        return errors.stream().filter(m -> m.getKey().startsWith("validation.request.body") == body)
                .map(m -> m.getKey() + ": " + m.getMessage().replaceAll("\\s+", " ").trim())
                .collect(Collectors.toList());
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String gapNote(JsonNode coverage, SpecOperations.SpecOperation op, String status) {
        if (coverage == null) {
            return "no coverage report given";
        }
        for (JsonNode o : coverage.path("operations")) {
            if (o.path("method").asText().equals(op.method()) && o.path("path").asText().equals(op.pathTemplate())) {
                for (JsonNode missing : o.path("missingStatuses")) {
                    if (missing.asText().equals(status)) {
                        return "fills a gap: " + op.key() + " " + status + " not exercised in the coverage report";
                    }
                }
                return "already covered: " + op.key() + " " + status + " exercised in the coverage report";
            }
        }
        return "operation absent from the coverage report";
    }

    static String baseUrlProblem(String baseUrl) {
        URI uri;
        try {
            uri = new URI(baseUrl);
        } catch (URISyntaxException e) {
            return "not a URI: " + safe(baseUrl, 60);
        }
        if (!"http".equals(uri.getScheme())) {
            return "scheme must be http for the local sandbox, got " + safe(String.valueOf(uri.getScheme()), 20) + " (" + safe(baseUrl, 60) + ")";
        }
        if (uri.getHost() == null || !LOCAL_HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT))) {
            return "host " + safe(String.valueOf(uri.getHost()), 40) + " is not local (allowed: localhost, 127.0.0.1, [::1])";
        }
        if (uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath() == null || uri.getPath().isEmpty() || "/".equals(uri.getPath()))) {
            return "base URL must be scheme://host:port only, got " + safe(baseUrl, 60);
        }
        return null;
    }

    private String definedPaths() {
        return spec.operations().stream().map(SpecOperations.SpecOperation::pathTemplate).distinct().collect(Collectors.joining(", "));
    }

    private static Decision reject(String id, String title, String operation, String reason, String detail) {
        return new Decision(id, title, operation, "REJECTED", reason, detail, "-");
    }

    private static List<String> errors(ProcessingReport report) {
        List<String> out = new ArrayList<>();
        for (ProcessingMessage m : report) {
            if (m.getLogLevel() == LogLevel.ERROR || m.getLogLevel() == LogLevel.FATAL) {
                String pointer = m.asJson().path("instance").path("pointer").asText("");
                out.add((pointer.isEmpty() ? "(root)" : pointer) + ": " + m.getMessage());
            }
        }
        return out;
    }

    /** Proposal text is untrusted data: printable characters only, bounded length. */
    static String safe(String s, int max) {
        String clean = s.replaceAll("[^\\x20-\\x7E]", "?");
        return clean.length() <= max ? clean : clean.substring(0, max - 3) + "...";
    }

    public static void write(Result result, Path proposalsFile, Path dir, String reportName) throws IOException {
        Files.createDirectories(dir);
        ObjectNode report = Json.object();
        report.put("proposalsFile", proposalsFile.toString().replace('\\', '/'));
        report.set("provenance", result.provenance);
        report.put("note", "Accepted means 'not provably wrong for contract " + SpecOperations.shared().version()
                + "'. Every accepted intent still needs independent human review before a test is written.");
        ArrayNode list = report.putArray("decisions");
        for (Decision d : result.decisions) {
            list.addObject().put("id", d.id).put("title", d.title).put("operation", d.operation).put("decision", d.decision)
                    .put("reason", d.reason).put("detail", d.detail).put("coverage", d.coverageGap);
        }
        Files.write(dir.resolve(reportName + ".json"), Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(report));
        Files.write(dir.resolve(reportName + ".md"), table(result).getBytes(StandardCharsets.UTF_8));
    }

    public static String table(Result result) {
        StringBuilder sb = new StringBuilder();
        sb.append("Provenance: ").append(result.provenance.path("mode").asText()).append(" - ")
                .append(safe(result.provenance.path("author").asText(), 90)).append('\n');
        long accepted = result.decisions.stream().filter(Decision::accepted).count();
        sb.append("Accepted (pending review): ").append(accepted).append(", rejected: ")
                .append(result.decisions.size() - accepted).append("\n\n");
        sb.append(String.format("| %-5s | %-23s | %-30s | %-30s | %s |%n", "id", "decision", "operation", "reason", "detail"));
        sb.append("|-------|-------------------------|--------------------------------|--------------------------------|--------|\n");
        for (Decision d : result.decisions) {
            sb.append(String.format("| %-5s | %-23s | %-30s | %-30s | %s |%n", d.id, d.decision, d.operation, d.reason,
                    d.accepted() ? d.detail + "; " + d.coverageGap : d.detail));
        }
        return sb.toString();
    }
}
