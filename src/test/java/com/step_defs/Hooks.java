package com.step_defs;

import com.api.BaseTest;
import com.api.ClientAPI;
import com.api.Fixtures;
import com.api.ResourceAPI;
import com.context.ScenarioContext;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.Scenario;

import java.util.Deque;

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

    /** Removes every record the scenario created (children first), then clears all thread-local state. */
    @After
    public void tearDown() {
        try {
            if (ScenarioContext.isActive()) {
                Deque<String[]> created = ScenarioContext.get().createdRecords();
                while (!created.isEmpty()) {
                    String[] record = created.pop();
                    Fixtures.deleteQuietly(record[0], record[1]);
                }
            }
        } finally {
            ClientAPI.clearThreadContext();
            ResourceAPI.clearThreadContext();
            BaseTest.clearThreadContext();
            ScenarioContext.clear();
        }
    }
}
