package com.context;

import com.github.javafaker.Faker;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.zip.CRC32;

/**
 * Per-scenario, per-thread test state.
 *
 * <p>Reproducibility: every scenario gets its own {@link Random} derived from the run seed
 * ({@code -Dtest.seed}, default {@value #DEFAULT_SEED}) and the scenario's feature file + line. The derived
 * seed therefore does not depend on thread scheduling, so a parallel run generates the same field values,
 * boundary cases and operation sequences as a serial run with the same seed.</p>
 *
 * <p>Isolation: identifiers are random UUIDs (not seeded) so that reruns against a persistent
 * (DB_MODE=file) sandbox never collide with records left behind by an interrupted run. Every record a
 * scenario creates is registered here and removed by the {@code @After} hook in reverse creation order.</p>
 */
public final class ScenarioContext {

    public static final long DEFAULT_SEED = 20261221L;

    private static final ThreadLocal<ScenarioContext> CURRENT = new ThreadLocal<>();

    private final String scenarioKey;
    private final long seed;
    private final Random random;
    private final Faker faker;
    private final Deque<String[]> created = new ArrayDeque<>();
    private final Map<String, Object> values = new HashMap<>();

    private ScenarioContext(String scenarioKey, long seed) {
        this.scenarioKey = scenarioKey;
        this.seed = seed;
        this.random = new Random(seed);
        this.faker = new Faker(new Random(seed ^ 0x5DEECE66DL));
    }

    public static long runSeed() {
        String configured = System.getProperty("test.seed", System.getenv("TEST_SEED"));
        return configured == null || configured.isBlank() ? DEFAULT_SEED : Long.parseLong(configured.trim());
    }

    /** Starts a scenario: {@code scenarioKey} must be stable across machines (feature file name + line). */
    public static ScenarioContext start(String scenarioKey) {
        CRC32 crc = new CRC32();
        crc.update(scenarioKey.getBytes(StandardCharsets.UTF_8));
        ScenarioContext ctx = new ScenarioContext(scenarioKey, runSeed() * 31 + crc.getValue());
        CURRENT.set(ctx);
        return ctx;
    }

    /** Current scenario context; outside Cucumber (plain TestNG) a context keyed by the thread is created. */
    public static ScenarioContext get() {
        ScenarioContext ctx = CURRENT.get();
        return ctx != null ? ctx : start("thread:" + Thread.currentThread().getName());
    }

    public static boolean isActive() {
        return CURRENT.get() != null;
    }

    public static void clear() {
        CURRENT.remove();
    }

    public String scenarioKey() { return scenarioKey; }

    public long seed() { return seed; }

    public Random random() { return random; }

    public Faker faker() { return faker; }

    /** Registers a created record ({@code collection} like "/accounts") for best-effort cleanup. */
    public void registerCreated(String collection, String id) {
        created.push(new String[]{collection, id});
    }

    public void forgetCreated(String collection, String id) {
        created.removeIf(entry -> entry[0].equals(collection) && entry[1].equals(id));
    }

    /** Records in reverse creation order (children before parents). */
    public Deque<String[]> createdRecords() { return created; }

    public void put(String key, Object value) { values.put(key, value); }

    @SuppressWarnings("unchecked")
    public <T> T value(String key) {
        if (!values.containsKey(key)) {
            throw new IllegalStateException("Scenario value '" + key + "' was never set (step order problem)");
        }
        return (T) values.get(key);
    }
}
