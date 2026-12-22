package com.contract;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utils.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Run-wide record of every validated interaction: which spec operation answered which status (operation
 * coverage) and every contract violation (method, path template, status, expected vs actual). Written to
 * target/contract/ by the Cucumber {@code @AfterAll} hook and read by scripts/run-suite.mjs.
 */
public final class ContractReport {

    private static final Map<String, Map<String, AtomicInteger>> OBSERVED = new ConcurrentHashMap<>();
    private static final List<String> OUTSIDE_SPEC = Collections.synchronizedList(new ArrayList<>());
    private static final Map<String, ObjectNode> VIOLATIONS = Collections.synchronizedMap(new LinkedHashMap<>());
    private static final Map<String, AtomicInteger> VIOLATION_COUNTS = new ConcurrentHashMap<>();
    private static final AtomicInteger REQUESTS = new AtomicInteger();

    private ContractReport() {
    }

    static void recordInteraction(String operationKey, int status) {
        REQUESTS.incrementAndGet();
        OBSERVED.computeIfAbsent(operationKey, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(String.valueOf(status), k -> new AtomicInteger()).incrementAndGet();
    }

    static void recordOutsideSpec(String methodAndPath) {
        REQUESTS.incrementAndGet();
        OUTSIDE_SPEC.add(methodAndPath);
    }

    /** One entry per distinct (operation, status, finding); repeated occurrences are counted. */
    static void recordViolation(ContractViolation v) {
        String key = v.operationKey() + "|" + v.status() + "|" + v.signature();
        VIOLATIONS.putIfAbsent(key, v.toJson());
        VIOLATION_COUNTS.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
    }

    public static synchronized void write(Path dir) throws IOException {
        SpecOperations spec = SpecOperations.shared();
        Files.createDirectories(dir);
        ObjectNode report = Json.object();
        report.put("generatedBy", "com.contract.ContractFilter (every request of the run validated against the OpenAPI contract)");
        report.putObject("spec").put("path", spec.specPath().toString().replace('\\', '/')).put("version", spec.version());
        ArrayNode ops = report.putArray("operations");
        int exercisedOps = 0;
        int exercisedResponses = 0;
        StringBuilder md = new StringBuilder("| Operation | operationId | Documented | Observed (count) | Missing |\n|---|---|---|---|---|\n");
        for (SpecOperations.SpecOperation op : spec.operations()) {
            Map<String, AtomicInteger> seen = OBSERVED.getOrDefault(op.key(), Collections.emptyMap());
            ObjectNode node = ops.addObject();
            node.put("operationId", op.operationId()).put("method", op.method()).put("path", op.pathTemplate());
            ArrayNode documented = node.putArray("documentedStatuses");
            op.documentedStatuses().forEach(documented::add);
            ObjectNode observed = node.putObject("observedStatuses");
            new TreeMap<>(seen).forEach((status, count) -> observed.put(status, count.get()));
            ArrayNode missing = node.putArray("missingStatuses");
            List<String> missingList = new ArrayList<>();
            for (String status : op.documentedStatuses()) {
                if (seen.containsKey(status)) {
                    exercisedResponses++;
                } else {
                    missing.add(status);
                    missingList.add(status);
                }
            }
            if (!seen.isEmpty()) {
                exercisedOps++;
            }
            md.append("| ").append(op.key()).append(" | ").append(op.operationId()).append(" | ")
                    .append(String.join(", ", op.documentedStatuses())).append(" | ")
                    .append(new TreeMap<>(seen).toString().replace("{", "").replace("}", "")).append(" | ")
                    .append(missingList.isEmpty() ? "-" : String.join(", ", missingList)).append(" |\n");
        }
        ObjectNode summary = Json.object();
        summary.put("operations", spec.operations().size());
        summary.put("operationsExercised", exercisedOps);
        summary.put("documentedResponses", spec.documentedResponseCount());
        summary.put("documentedResponsesExercised", exercisedResponses);
        summary.put("requests", REQUESTS.get());
        summary.put("requestsOutsideSpec", OUTSIDE_SPEC.size());
        summary.put("contractViolations", VIOLATION_COUNTS.values().stream().mapToInt(AtomicInteger::get).sum());
        summary.put("distinctContractViolations", VIOLATIONS.size());
        report.set("summary", summary);
        ArrayNode outside = report.putArray("requestsOutsideSpec");
        synchronized (OUTSIDE_SPEC) {
            OUTSIDE_SPEC.stream().distinct().forEach(outside::add);
        }
        Files.write(dir.resolve("operation-coverage.json"), Json.MAPPER.writerWithDefaultPrettyPrinter()
                .writeValueAsBytes(report));
        String header = "# Operation coverage (contract " + spec.version() + ")\n\n"
                + "Operations exercised: " + exercisedOps + "/" + spec.operations().size()
                + "; documented responses exercised: " + exercisedResponses + "/" + spec.documentedResponseCount()
                + "; requests: " + REQUESTS.get() + "; contract violations: " + summary.get("contractViolations") + "\n\n";
        Files.write(dir.resolve("operation-coverage.md"), (header + md).getBytes(StandardCharsets.UTF_8));

        ArrayNode violations = Json.array();
        synchronized (VIOLATIONS) {
            VIOLATIONS.forEach((key, v) -> violations.add(v.deepCopy().put("occurrences", VIOLATION_COUNTS.get(key).get())));
        }
        Files.write(dir.resolve("violations.json"), Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(violations));
        System.out.println("[contract] spec " + spec.version() + ": operations exercised " + exercisedOps + "/"
                + spec.operations().size() + ", documented responses exercised " + exercisedResponses + "/"
                + spec.documentedResponseCount() + ", requests " + REQUESTS.get() + ", outside spec "
                + OUTSIDE_SPEC.size() + ", contract violations " + summary.get("contractViolations")
                + " (distinct " + VIOLATIONS.size() + ")");
    }
}
