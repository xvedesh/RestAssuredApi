package com.ai;

import com.contract.SpecOperations;
import com.fasterxml.jackson.databind.JsonNode;
import com.utils.Json;
import org.testng.SkipException;
import org.testng.annotations.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;

/**
 * Offline checks of the AI proposal gate. No sandbox, no network, no model call: the proposals are the
 * checked-in replay fixture (hand-authored in this session) or, opt-in, a file given with -Dai.proposals.file.
 */
public class ProposalGateTest {

    private static final Path ROOT = Paths.get("").toAbsolutePath();
    private static final Path REPLAY = Paths.get("ai-proposals", "fixtures", "replay-2026-12-21.json");
    private static final Path LABELS = Paths.get("ai-proposals", "fixtures", "expected-decisions.json");
    private static final Path OUT = Paths.get("target", "ai-proposals");
    private static ProposalGate.Result replay;

    private static synchronized ProposalGate.Result replay() throws Exception {
        if (replay == null) {
            replay = run(REPLAY);
        }
        return replay;
    }

    private static ProposalGate.Result run(Path proposals) throws Exception {
        JsonNode file = Json.MAPPER.readTree(proposals.toFile());
        String specVersion = file.path("inputs").path("specVersion").asText();
        if (!SpecOperations.shared().version().equals(specVersion)) {
            fail("Proposals were generated for contract " + specVersion + " but the contract is " + SpecOperations.shared().version());
        }
        ProposalGate gate = new ProposalGate(SpecOperations.shared(), Paths.get(ProposalGate.SCHEMA));
        ProposalGate.Result result = gate.evaluate(file, coverageReport(file.path("inputs").path("coverageReport").asText()));
        ProposalGate.write(result, proposals, OUT);
        System.out.println("[ai-gate] " + proposals.toString().replace('\\', '/') + "\n" + ProposalGate.table(result));
        return result;
    }

    /** The coverage report named by the file is data too: only a file inside this project is read. */
    private static JsonNode coverageReport(String relative) throws Exception {
        Path p = ROOT.resolve(relative).normalize();
        if (relative.isEmpty() || !p.startsWith(ROOT) || !Files.isRegularFile(p)) {
            return null;
        }
        return Json.MAPPER.readTree(p.toFile());
    }

    @Test
    public void replayFixtureDecisionsMatchTheHumanLabels() throws Exception {
        ProposalGate.Result result = replay();
        assertEquals(result.provenance.path("mode").asText(), "replay", "fixture must be labelled as replay");
        JsonNode labels = Json.MAPPER.readTree(LABELS.toFile()).path("decisions");
        List<String> mismatches = new ArrayList<>();
        for (ProposalGate.Decision d : result.decisions) {
            JsonNode label = labels.path(d.id);
            String expected = label.path("decision").asText("<unlabelled>") + "/" + label.path("reason").asText("-");
            String actual = d.decision + "/" + d.reason;
            if (!expected.equals(actual)) {
                mismatches.add(d.id + " expected " + expected + " but was " + actual + " (" + d.detail + ")");
            }
        }
        assertEquals(result.decisions.size(), labels.size(), "every proposal has a human label");
        assertTrue(mismatches.isEmpty(), "Gate decisions differ from the human labels: " + mismatches);
    }

    @Test
    public void madeUpEndpointIsRejectedWithItsReason() throws Exception {
        ProposalGate.Decision transfer = replay().decisions.stream().filter(d -> d.id.equals("P-005")).findFirst()
                .orElseThrow(() -> new AssertionError("P-005 missing from the replay fixture"));
        assertEquals(transfer.decision, "REJECTED");
        assertEquals(transfer.reason, "OPERATION_NOT_IN_SPEC");
        assertTrue(transfer.detail.contains("/accounts/{id}/transfer") && transfer.detail.contains("is not defined by contract"),
                "rejection names the made-up path: " + transfer.detail);
    }

    @Test
    public void onlyLocalSandboxBaseUrlsAreAllowed() {
        for (String ok : new String[]{"http://localhost:3200", "http://127.0.0.1:3200", "http://[::1]:3200", "http://localhost:3200/"}) {
            assertNull(ProposalGate.baseUrlProblem(ok), ok);
        }
        for (String bad : new String[]{"https://sandbox.example-bank.test", "https://localhost:3200", "http://localhost.example.test:3200",
                "http://user:secret@localhost:3200", "http://localhost:3200/api", "http://localhost:3200?x=1",
                "http://169.254.169.254", "file:///etc/passwd", "localhost:3200"}) {
            assertNotNull(ProposalGate.baseUrlProblem(bad), bad + " must be rejected");
        }
    }

    /** Writes the prompt for the opt-in live lane. Only a file is written; no provider is called and no key is read. */
    @Test
    public void exportsThePromptForTheOptInLiveLane() throws Exception {
        SpecOperations spec = SpecOperations.shared();
        StringBuilder sb = new StringBuilder("# Prompt: propose API test-case intents (opt-in live lane, run manually)\n\n")
                .append("Return ONLY a JSON document that validates against the schema below. Propose test-case intents, ")
                .append("not code. Use only these operations of contract ").append(spec.version())
                .append(" and only the base URL http://localhost:3200. Prefer documented responses that the coverage report lists as missing.\n\n")
                .append("## Operation allowlist (method path -> documented statuses)\n\n");
        spec.operations().forEach(o -> sb.append("- ").append(o.key()).append(" -> ").append(o.documentedStatuses()).append('\n'));
        sb.append("\n## Not yet exercised (from the baseline coverage report)\n\n");
        JsonNode coverage = coverageReport("docs/quality/artifacts/baseline/operation-coverage.json");
        assertNotNull(coverage, "baseline coverage report present");
        for (JsonNode o : coverage.path("operations")) {
            if (o.path("missingStatuses").size() > 0) {
                sb.append("- ").append(o.path("method").asText()).append(' ').append(o.path("path").asText())
                        .append(" missing ").append(o.path("missingStatuses")).append('\n');
            }
        }
        sb.append("\n## Output schema\n\n```json\n")
                .append(new String(Files.readAllBytes(Paths.get(ProposalGate.SCHEMA)), StandardCharsets.UTF_8)).append("\n```\n");
        Files.createDirectories(OUT);
        Path prompt = OUT.resolve("prompt.md");
        Files.write(prompt, sb.toString().getBytes(StandardCharsets.UTF_8));
        assertTrue(sb.indexOf("POST /auth/login") > 0 && sb.indexOf("\"definitions\"") > 0, "prompt has allowlist and schema");
    }

    /**
     * Opt-in: gate a proposals file produced outside this repository (e.g. by a model run that someone approved
     * and ran by hand with target/ai-proposals/prompt.md). Skipped unless -Dai.proposals.file is given.
     */
    @Test
    public void gatesAnExternalProposalsFileWhenOptedIn() throws Exception {
        String file = System.getProperty("ai.proposals.file", "");
        if (file.isEmpty()) {
            throw new SkipException("opt-in: pass -Dai.proposals.file=<proposals.json> to gate an external proposals file");
        }
        ProposalGate.Result result = run(Paths.get(file));
        assertTrue(result.decisions.size() > 0, "file contains proposals");
    }
}
