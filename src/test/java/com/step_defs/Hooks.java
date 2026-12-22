package com.step_defs;

import com.api.BaseTest;
import com.api.ClientAPI;
import com.api.Fixtures;
import com.api.ResourceAPI;
import com.context.ScenarioContext;
import com.contract.ContractFilter;
import com.contract.ContractReport;
import io.cucumber.java.After;
import io.cucumber.java.AfterAll;
import io.cucumber.java.Before;
import io.cucumber.java.Scenario;

import java.io.IOException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public class Hooks {

    /** Derives a reproducible per-scenario seed from the run seed + feature file name + line. */
    @Before(order = 0)
    public void startScenario(Scenario scenario) {
        String uri = scenario.getUri().toString();
        String key = uri.substring(uri.lastIndexOf('/') + 1) + ":" + scenario.getLine();
        ScenarioContext ctx = ScenarioContext.start(key);
        System.out.println("[seed] " + key + " runSeed=" + ScenarioContext.runSeed() + " scenarioSeed=" + ctx.seed()
                + " :: " + scenario.getName());
    }

    /**
     * Removes every record the scenario created (children first), then clears all thread-local state. A cleanup
     * that fails (unexpected status, or a response that breaks the contract) fails the scenario after every
     * record has been attempted, so it is never silently swallowed.
     */
    @After
    public void tearDown() {
        List<String> problems = new ArrayList<>();
        try {
            if (ScenarioContext.isActive()) {
                Deque<String[]> created = ScenarioContext.get().createdRecords();
                while (!created.isEmpty()) {
                    String[] record = created.pop();
                    String problem = Fixtures.deleteQuietly(record[0], record[1]);
                    if (problem != null) {
                        problems.add(problem);
                    }
                }
            }
            if (!problems.isEmpty()) {
                throw new AssertionError("Scenario cleanup failed:\n" + String.join("\n", problems));
            }
        } finally {
            ClientAPI.clearThreadContext();
            ResourceAPI.clearThreadContext();
            BaseTest.clearThreadContext();
            ScenarioContext.clear();
        }
    }

    /** Writes target/contract/operation-coverage.{json,md} and violations.json once per run. */
    @AfterAll
    public static void writeContractReport() throws IOException {
        if (ContractFilter.enabled()) {
            ContractReport.write(Paths.get("target", "contract"));
        }
    }
}
