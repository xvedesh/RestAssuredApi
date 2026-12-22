# RestAssured API Sandbox

**Integrated JSON Server + Java (RestAssured + Cucumber) Test Framework**

## Overview
This repository provides a self-contained API testing ecosystem. It includes a mock backend and a modern Java-based test suite, designed for local development, containerized execution, and CI/CD integration.

* **Mock API Server:** Node.js, json-server, JWT-based authentication
* **Java Test Framework:** Java 11, Maven, RestAssured, Cucumber + TestNG
* **API contract:** versioned OpenAPI 3 contract (`contract/openapi.yaml`), validated on every request and response
* **AI proposal gate:** offline, schema-validated check of AI-proposed test intents against the contract

What the suite verifies, and how it was measured, is documented in
[`docs/quality/coverage-audit.md`](docs/quality/coverage-audit.md) (baseline audit) and
[`docs/demo/DEMO.md`](docs/demo/DEMO.md) (contract, drift and AI-gate demo).

---

## Architecture

### 1. Mock API (json-server)
* **Authentication:** `POST /auth/login`
* **Protected Resources:** `/clients`, `/accounts`, `/transactions`, `/portfolios`
* **Data Persistence:** `server/clients.json` (seed data). With the default `DB_MODE=file` json-server writes
  changes back into this file; `DB_MODE=memory` (used by `scripts/run-suite.mjs` and Docker Compose) loads it
  once and keeps all writes in memory, so test runs never modify the seed.

### 2. Test Suite (api-tests)
* **Engine:** RestAssured for fluent API assertions
* **BDD:** Cucumber for Gherkin-style scenario management
* **Configuration:** Dynamic Base URI resolution via:
    * Java System Properties
    * Environment Variables
    * `config.properties`
* **Features:** `ClientService` (CRUD for all four resources), `Authentication` (login, 403 on every protected
  operation, expired/forged tokens), `ResourceErrors` (unknown and duplicate ids), `StatefulBehavior`
  (identity, filters, cascade delete, boundary values, a seeded model-based sequence), `ContractConformance`
* **Reproducible data:** every scenario derives its random seed from the run seed (`-Dtest.seed`, default
  `20261221`) and its feature file + line, independent of thread scheduling

### 3. OpenAPI contract (`contract/openapi.yaml`)
* OpenAPI 3.0.3, contract version `1.0.0`: 25 operations, 70 documented responses, derived from the running
  sandbox (see `docs/quality/coverage-audit.md` section 4 for the observed semantics)
* `com.contract.ContractFilter` validates every request and response of the suite with the Atlassian
  swagger-request-validator and fails the step with
  `CONTRACT VIOLATION <METHOD> <path template> (<operationId>) -> HTTP <status>` and expected vs actual values
* Run report: `target/contract/operation-coverage.json|md` and `target/contract/violations.json`

### 4. AI proposal gate (`ai-proposals/`, `com.ai.ProposalGate`)
* Proposed test-case intents are **data**. Each one is checked, in this order, against
  `ai-proposals/schema/test-intent-proposals.schema.json`, a local `http://localhost|127.0.0.1|[::1]` base URL,
  the contract's operation allowlist (method + path), its documented statuses, auth consistency (without a
  valid bearer token a protected operation can only answer 401/403), path parameters (exactly the template
  variables, no empty values, no `/ ? # \`), query parameters defined by the operation, a required request
  body, and a full contract validation of the reconstructed request. Rejections carry a reason code; accepted
  intents are only "pending review"; a person still decides and writes the test.
* The checked-in proposals are hand-authored **replay** fixtures, not model output: `replay-2026-12-21.json`
  (12 proposals) and `review-probes-2026-12-21.json` (11 probe cases from an independent review). Their
  expected decisions were written by the same author as the gate, so agreement shows the gate does what its
  author intended; it does not measure accuracy. No model is called by any command in this repository.

---

## Repository Structure

```
+-- docker-compose.yml     # Multi-container orchestration
+-- config.properties      # Default framework configuration
+-- testng.xml             # Main TestNG suite (parallel execution) + offline AI proposal gate
+-- testng-rerun.xml       # TestNG suite for failed test rerun
+-- testng-ai-gate.xml     # AI proposal gate only (no server needed)
+-- contract/openapi.yaml  # Versioned OpenAPI 3 contract of the sandbox
+-- ai-proposals/          # Proposal JSON schema + replay fixtures + author-written expected decisions
+-- scripts/run-suite.mjs  # One command: start sandbox, run suite, check leftovers, stop sandbox
+-- src/                   # Java test source code
+-- server/                # Node.js API server
|   +-- index.js           # Server logic & Auth middleware
|   +-- test-faults.js     # TEST-ONLY fault and contract-drift switches (loaded only when set)
|   +-- package.json       # Node dependencies
|   +-- clients.json       # Mock database
+-- Dockerfile             # Java test suite image definition
+-- server/Dockerfile      # API server image definition
+-- .github/workflows/     # CI: offline suite + seeded drift check
+-- docs/                  # Framework data flow, coverage audit, demo
```
---

## Setup & Prerequisites

| Environment | Requirements |
| --- | --- |
| **Local Mode** | Java 11+, Node.js 20+ (Maven wrapper included in repo) |
| **Docker Mode** | Docker Desktop & Docker Compose |

Platforms and what was actually run (branch `feature/openapi-contract-tests`):

| Platform | Status |
| --- | --- |
| Windows 11, Java 18.0.1 and JDK 11.0.12, Node 24.13 | verified locally (`node scripts/run-suite.mjs`) |
| Linux (`ubuntu-latest`, Temurin 11, Node 20) | GitHub Actions workflow added and validated locally; not yet run remotely |
| macOS | not verified |
| Docker Compose | compose file validated with `docker compose config`; not run in this session |

---

## Quick Start

### Option 0: One-command offline run (local)

Starts the sandbox on port **3200** with an in-memory database and a fresh random `JWT_SECRET` (shared with
the tests by environment, never printed), waits until `POST /auth/login` answers, runs the whole suite, prints
a summary from the TestNG XML report and the contract report, and stops the server it started. It refuses to
touch a port that is already in use.

A normal run passes only if every test passed, no record was left behind, `target/contract/` exists with zero
contract violations (cleanup traffic included) and every contract operation was exercised.

```bash
cd server && npm ci && cd ..
node scripts/run-suite.mjs                     # expected: RESULT: PASS, exit code 0
node scripts/run-suite.mjs --seed 4242         # same suite, different reproducible data
node scripts/run-suite.mjs --port 3300 --allow-partial-coverage --mvn "-Dcucumber.filter.tags=@Auth"
node scripts/run-suite.mjs --no-contract       # comparison run: functional assertions only, contract filter off
```

`--allow-partial-coverage` is needed for tag subsets. Turning the contract off through
`--mvn "-Dcontract.validate=false"` fails the run (no contract report); use `--no-contract`, which labels the
result as functional-only.

Exit codes: `0` pass, `1` test failures, an unmet PASS condition or an unmet `--expect-*`, `2` infrastructure
problem (port busy, server not ready, build error). Output: `target/run-suite/summary.json`, `maven.log`,
`server.log`.

Seeded regression proofs (separate commands; the normal run never sets these switches):

```bash
# a seeded server defect must fail the suite with the fault's own failure signature (exit 0 only if it did)
node scripts/run-suite.mjs --fault delete-noop --expect-failure
node scripts/run-suite.mjs --fault delete-noop --expect-failure --expect-match "expected HTTP 404 but was 200"
# a seeded response drift: exits 1 and prints every violated method + path with expected vs actual
node scripts/run-suite.mjs --drift account-balance-string
# CI form of the drift check: exit 0 only if the suite failed AND the violations match the drift's
# signature (expected operations, validator key and JSON pointer, nothing outside the drift's scope)
node scripts/run-suite.mjs --drift account-balance-string --expect-drift
```

The built-in signatures are in `scripts/run-suite.mjs` (`FAULT_SIGNATURES`, `DRIFT_SIGNATURES`);
`--expect-match <regex>` overrides a fault's signature.

Faults: `delete-noop`, `patch-lost-update`, `auth-bypass-item-get`, `expired-token-accepted`,
`list-filter-ignored`, `amount-rounding`. Drifts: `account-balance-string`, `client-email-renamed`,
`transaction-create-200`, `portfolio-content-type-text`.

### Option A: Docker Mode (Recommended)

Build, start the server, run tests, and exit in one command.

**Run Everything:**

```bash
docker compose up --build --abort-on-container-exit --exit-code-from api-tests

```

**Run and Save Full Log (Windows PowerShell):**

```powershell
docker compose up --build --abort-on-container-exit --exit-code-from api-tests | Tee-Object run.log

```

**Run and Save Full Log (Linux/macOS):**

```bash
docker compose up --build --abort-on-container-exit --exit-code-from api-tests | tee run.log

```

After the run:
* `api-tests` exit code `0` means tests passed. (Before the coverage audit, Surefire had
  `testFailureIgnore=true`, so failures also exited `0`; this is fixed.)
* Full console output is stored in `run.log`.
* Test artifacts are available on host under `./target` (mounted from container).

**Clean Up:**

```bash
docker compose down

```

### Docker Workflow for Remote Development

Use this when coding from another machine (for example via VS Code Remote SSH):
1. Open the repository on the remote machine.
2. Edit code normally.
3. Re-run Docker tests with one of the commands above.
4. Inspect `run.log` and `./target` after each run.
5. Repeat edit -> run -> inspect.

### Option B: Local Mode

Use this for active development and debugging.

**1. Start the API Server:**

```bash
cd server
npm install
npm start

```

*The server will run on: http://localhost:3000* (override with `PORT`, e.g. `PORT=3200 npm start`;
add `DB_MODE=memory` to keep `clients.json` unchanged)

#### Sandbox configuration (environment variables, all optional)

| Variable | Default | Effect |
| --- | --- | --- |
| `PORT` | `3000` | listen port |
| `DB_MODE` | `file` | `file` writes changes into `clients.json` (original behavior); `memory` keeps them in memory |
| `JWT_SECRET` | the sandbox-only demo key in `index.js` | HMAC key for mock tokens. The tests read `-Djwt.secret`, then `JWT_SECRET`, then that default from `server/index.js`; `scripts/run-suite.mjs` sets a random key per run |
| `SANDBOX_FAULT` | unset | TEST-ONLY: inject a server defect (see `server/test-faults.js`) |
| `CONTRACT_DRIFT` | unset | TEST-ONLY: change the response shape (see `server/test-faults.js`) |

#### Test options (Java system properties)

| Property | Default | Effect |
| --- | --- | --- |
| `baseURI` | `config.properties` | sandbox URL (also env `BASE_URI`) |
| `test.seed` | `20261221` | run seed for all generated data (also env `TEST_SEED`) |
| `cucumber.threads` | `4` | parallel scenarios |
| `cucumber.filter.tags` | `not @wip` | e.g. `@ClientData`, `@Auth`, `@Negative`, `@Stateful`, `@Contract` |
| `contract.validate` | `true` | `false` switches the OpenAPI contract filter off (with `run-suite.mjs`, use `--no-contract`) |
| `contract.spec` | `contract/openapi.yaml` | contract file |
| `http.log` | `false` | `true` logs every request and response |
| `ai.proposals.file` | unset | opt-in: gate an external proposals file (`testng-ai-gate.xml`) |

**2. Execute Tests (choose your environment):**

**IntelliJ IDEA (Bundled Maven):**

```bash
mvn clean test -Dtestng.suite.file=testng.xml -DbaseURI=http://localhost:3000

```

**Linux/macOS (Maven Wrapper):**

```bash
./mvnw clean test -Dtestng.suite.file=testng.xml -DbaseURI=http://localhost:3000

```

**Windows PowerShell (Maven Wrapper):**

```bash
.\mvnw.cmd clean test --% -Dtestng.suite.file=testng.xml -DbaseURI=http://localhost:3000

```

---

## Parallel Test Execution (TestNG)

Parallel execution is configured through TestNG suite files and Surefire properties.

### Main Parallel Run
* Suite file: `testng.xml`
* Current mode: `parallel="methods"` and `thread-count="4"`
* Command:

```bash
.\mvnw.cmd clean test --% -Dtestng.suite.file=testng.xml -DbaseURI=http://localhost:3000
```

### Failed Scenarios Rerun
* Failed scenarios list is generated to: `target/rerun.txt`
* Rerun suite file: `testng-rerun.xml`
* Command:

```bash
.\mvnw.cmd test --% -Dtestng.suite.file=testng-rerun.xml -DbaseURI=http://localhost:3000
```

### How to Change Parallelism
1. Update TestNG suite threads in `testng.xml`:
```xml
<suite name="Cucumber Main Suite" parallel="methods" thread-count="6">
```
2. Update Cucumber DataProvider thread count in `pom.xml` property:
```xml
<cucumber.threads>6</cucumber.threads>
```
3. Keep both values aligned for predictable CI behavior.

---

## CI/CD Integration

The following command is optimized for CI environments. It ensures a non-zero exit code if tests fail:

```bash
docker compose up --build --abort-on-container-exit --exit-code-from api-tests

```

### GitHub Actions Example

```yaml
jobs:
  test:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - name: Run API Tests
        run: docker compose up --build --abort-on-container-exit --exit-code-from api-tests
      - name: Rerun Failed Scenarios
        if: always()
        # the test image has Maven but no wrapper, so use mvn here
        run: docker compose run --rm api-tests mvn test -Dtestng.suite.file=testng-rerun.xml -DbaseURI=http://json-server:3000
      - name: Cleanup
        if: always()
        run: docker compose down

```

### Workflow in this repository

`.github/workflows/api-contract-tests.yml` runs the one-command offline lane on `ubuntu-latest` (sandbox on
port 3200, contract validation, AI proposal gate) and a drift-check matrix that must fail for each seeded
drift. It uses no secrets and calls no model. Status: added and validated locally (YAML parsed, commands run
on Windows); not yet run remotely.

---

## Contract testing and AI proposals

```bash
# AI proposal gate only: no server, no network, no model call
./mvnw test -Dtestng.suite.file=testng-ai-gate.xml
# opt-in: gate an external proposals file (for example one you produced by hand from target/ai-proposals/prompt.md)
./mvnw test -Dtestng.suite.file=testng-ai-gate.xml -Dai.proposals.file=path/to/proposals.json
# compare: the same drift with the contract layer switched off
node scripts/run-suite.mjs --drift portfolio-content-type-text --no-contract
```

| Lane | What runs | Status |
| --- | --- | --- |
| Offline suite | sandbox + 86 scenarios + contract filter + AI gate (replay) | verified locally |
| Seeded faults (`--fault`) | 6 server defects, each must fail the suite | verified locally |
| Seeded drift (`--drift`) | 4 response drifts, each must be reported by the contract | verified locally |
| AI gate, replay | checked-in hand-authored fixtures (replay + review probes) | verified locally |
| AI proposals, live model | not implemented as an automated call; a person may run a model by hand with the exported prompt and gate the result with `-Dai.proposals.file` | not run, awaiting the repository owner's approval for model spend |
| Docker Compose | `docker compose up ...` | not run in this session |
| GitHub Actions | `.github/workflows/api-contract-tests.yml` | added, validated locally, not yet run remotely |

---

## Reports

After test execution, the framework generates:
* Cucumber JSON: `target/cucumber.json`
* Cucumber basic HTML: `target/cucumber-report.html`
* Cucumber PrettyReports: `target/cucumber/cucumber-html-reports/overview-features.html`
* TestNG/Surefire HTML dashboard: `target/surefire-reports/index.html`
* Failed scenarios list for rerun: `target/rerun.txt`
* OpenAPI operation coverage and violations: `target/contract/operation-coverage.md`, `target/contract/violations.json`
* AI proposal gate decisions: `target/ai-proposals/gate-report.md` and `gate-report-review-probes.md` (and the opt-in prompt: `target/ai-proposals/prompt.md`)
* One-command run summary: `target/run-suite/summary.json`

### Open Reports in Browser (Windows PowerShell)

```powershell
start .\target\cucumber\cucumber-html-reports\overview-features.html
start .\target\surefire-reports\index.html
```

If `start` does not work in your shell:

```powershell
Invoke-Item .\target\cucumber\cucumber-html-reports\overview-features.html
Invoke-Item .\target\surefire-reports\index.html
```

### Open Reports in Browser (Linux)

```bash
xdg-open ./target/cucumber/cucumber-html-reports/overview-features.html
xdg-open ./target/surefire-reports/index.html
```

### Open Reports in Browser (macOS)

```bash
open ./target/cucumber/cucumber-html-reports/overview-features.html
open ./target/surefire-reports/index.html
```

---

## Troubleshooting

### Connection Refused

* **Local Mode:** Ensure the server is running on port 3000 (or the `PORT` you chose, and pass the same port in `-DbaseURI`).
* **Docker Mode:** Use the service name inside the Docker network: `http://json-server:3000`

### Cleaning Up Logs

To reduce console noise in RestAssured, use conditional logging:

```text
RestAssured.given()
    .log().ifValidationFails()

```

---

> **Note:** This project is intended for demonstration and testing purposes. It uses mock data and simplified authentication.

