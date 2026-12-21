# Coverage and integrity audit (Task 1)

Scope: Task 1 only (baseline audit, repairs, regression proofs). The OpenAPI contract validation, seeded
response drift and AI proposal gate are Task 2 and are documented in `docs/demo/DEMO.md` and the README.

| Item | Value |
|---|---|
| Repository | https://github.com/xvedesh/RestAssuredApi |
| Baseline commit | `79ef9514a39f` (master, fresh clone, 2026-12-21) |
| Branch | `feature/openapi-contract-tests` |
| Machine | Windows 11, Java 18.0.1.1 (Maven 3.9.9 via `./mvnw`), Node 24.13, Python 3.14 |
| Sandbox | `server/` (json-server 0.16.3, express 4.18.3, jsonwebtoken 9.0.2), run on **port 3200** |
| Data | Synthetic only (seed file + Faker-generated records). No credentials beyond the mock users `user1`/`user2`. |
| Results label | All results below are **local** runs. Nothing here is remote CI. |

## 1. Commands run (baseline) and exit codes

The baseline server hard-codes `listen(3000)`, and port 3000 is reserved for other sandboxes on this machine.
For the baseline the **unmodified** `server/` was run out-of-tree with a Node preload that only redirects
`listen(3000)` to 3200, so the repo's `clients.json` was not touched.

| # | Command (baseline 79ef951) | Exit | Result |
|---|---|---|---|
| B1 | `./mvnw clean test -Dtestng.suite.file=testng.xml -DbaseURI=http://localhost:3200` | 0 | Tests run 4, failures 0 (`BUILD SUCCESS`) |
| B2 | same, `-DbaseURI=http://localhost:3209` (no server listening) | **0** | Tests run 4, **failures 4**, still `BUILD SUCCESS` |
| B3 | `python docs/quality/artifacts/baseline/probe_sandbox.py http://localhost:3200` | 0 | sandbox behavior probes (section 4) |
| B4 | baseline test code against 6 seeded server faults (section 6) | 0 ×6 | 1 of 6 faults produced a failing test; 0 of 6 failed the build |

Evidence: `docs/quality/artifacts/baseline/` (`baseline-run-summary.txt`, `testng-results.xml`,
`cucumber-steps.json`, `operation-coverage.json`, `sandbox-probes.txt`).

## 2. Inventory

| Suite / lane | Discovered | Executed | Passed | Failed | Skipped | Blocked / not run |
|---|---|---|---|---|---|---|
| Baseline `testng.xml` → `CukesRunner` (`@ClientData`) | 1 Scenario Outline, 4 Examples rows | 4 | 4 | 0 | 0 | – |
| Baseline `testng-rerun.xml` → `FailedTestRunner` | reads `target/rerun.txt` | 0 (nothing failed) | – | – | – | – |
| Baseline Docker (`docker compose up ... --exit-code-from api-tests`) | 2 services | not run | – | – | – | not executed in this session: binds host port 3001, and the shared-machine rules forbid `docker compose up` here; the file was validated with `docker compose config` |
| **After Task 1** `testng.xml` (all features, `not @wip`) | 4 features, 80 scenarios | 80 | 80 | 0 | 0 | – |
| **After Task 1** `testng-rerun.xml` | 6 scenarios written to `rerun.txt` by a `delete-noop` fault run | 6 | 6 | 0 | 0 | – (healthy server) |

Counts come from `target/surefire-reports/testng-results.xml` and `target/cucumber.json` (runner output),
not from grep. After Task 1, per feature: `ClientService` 4, `Authentication` 35, `ResourceErrors` 20,
`StatefulBehavior` 21.

## 3. Integrity findings

Every finding was reproduced by executing code, not only by reading it.

| ID | Finding | How it was shown | Severity |
|---|---|---|---|
| F1 | **The build gate was open.** `maven-surefire-plugin` had `<testFailureIgnore>true</testFailureIgnore>`. `mvn test`, the Docker command (`--exit-code-from api-tests`) and the README's CI example all exit 0 when tests fail. So the README claim "exit code 0 means tests passed" was false. | B2: 4 of 4 tests failed (connection refused), `BUILD SUCCESS`, exit 0. B4: a fault that failed a baseline test still exited 0. | Critical |
| F2 | **Three of four Examples rows were no-ops.** `AccountAPI`, `PortfolioAPI` and `TransactionAPI` had only empty methods; `get()` returned `null` and `validatePayload(null)` did nothing. The rows `account`, `portfolio` and `transaction` "passed" every CRUD step. | RestAssured request log of B1: those rows sent only `POST /auth/login`. Zero requests reached `/accounts`, `/portfolios` or `/transactions`. Their CRUD steps took 0–13 ms (`cucumber-steps.json`). | Critical |
| F3 | **Weak assertions in the one real row (`client`).** POST/PUT/PATCH statuses were never asserted. DELETE asserted only `status == 200`, with no read-after-delete. The response property set was not checked, so missing or extra fields went undetected. Faker values were unseeded, so failures could not be reproduced. | The `delete-noop` fault (DELETE answers 200 but keeps the record) passes the baseline suite (section 6). | High |
| F4 | **Auth fixture without assertions, and no negative auth coverage.** `generateToken()` stored `"Bearer null"` when login failed, so later steps failed far from the cause, or passed for the no-op rows. There were 0 tests for the 401 login failure and 0 of the 24 protected-operation 403s. Expired and wrong-key tokens were never tried. | `auth-bypass-item-get` and `expired-token-accepted` faults pass the baseline suite. | High |
| F5 | **Test runs mutated the checked-in seed.** In its default mode json-server writes into `server/clients.json`, and `docker-compose.yml` mounted that file read-write. 8 of 10 committed clients (ids 3, 6 and six UUIDs) have Faker-style values and UUID ids shaped exactly like `ClientAPI` generates. This fits leftovers of earlier test runs. Only clients 1 and 2 are referenced by other records. | `server/clients.json` at 79ef951; `ClientAPI.returnBody()`. | Medium |
| F6 | **Parallel-interference hazard in the sandbox.** On *every* DELETE, json-server removes records whose `clientId`/`accountId` points to a missing parent. A test that attaches children to a missing or shared parent becomes nondeterministic when scenarios run in parallel: an unrelated DELETE in another thread removes its record. Unfiltered list assertions would also see other scenarios' records. | `sandbox-probes.txt`: `probe-t2` survives its parent's delete, then disappears after an unrelated `DELETE /clients/probe-x`. Source: `json-server/lib/server/router/plural.js` `destroy()`. | Medium (latent; the baseline avoided it only because 3 rows did nothing) |
| F7 | **Sandbox defect: duplicate id answered 500 with a stack trace.** `POST` with an existing id returned HTTP 500 and the raw stack trace, which includes local file paths. | `sandbox-probes.txt` (path masked). The first repaired run failed 4 duplicate-id scenarios with `expected HTTP 409 but was 500`. | Medium |
| F8 | **The sandbox has no field validation and some lossy semantics** (product behavior, documented rather than "fixed"): any JSON body is stored (`POST /accounts {"id":…}` → 201); PATCH merges top-level keys only, so a partial `address` drops fields; integers above 2^53 are silently rounded (`9007199254740993` → `…992`); the unadvertised nested route `POST /clients/1/accounts` stores `clientId` as the string `"1"`. | `sandbox-probes.txt` | Info / product risk |
| F9 | The sandbox port was hard-coded to 3000, with no override. | `server/index.js` at 79ef951 | Low |
| F10 | `mvnw` was committed without the executable bit (`100644`), so the README's `./mvnw …` fails with "Permission denied" on a fresh Linux/macOS clone. | `git ls-files -s mvnw` | Low |
| F11 | The runner hard-coded `tags = "@ClientData"`, so any new feature without that tag would never run, silently. | `CukesRunner.java` | Low |

Not found: no disabled tests, no retries/rerun-on-failure inside the normal run, no mocks of assertions.

## 4. Sandbox contract as implemented (input to the coverage matrix)

The README advertises `POST /auth/login` plus CRUD on `/clients`, `/accounts`, `/portfolios` and `/transactions`.
Probing the running server (`sandbox-probes.txt`) gives **25 operations with 70 documented responses**. These were
written down as `contract/openapi.yaml` during Task 1, because the coverage denominator needed an authoritative
list; Task 2 turns the same file into an executable contract.

- Auth: `200 {accessToken}` / `401 {"message":"Authentication failed"}`; protected routes answer
  `403 {"message":"Not authorized"}` without a valid, unexpired HS256 token (never 401).
- Items: unknown id → `404 {}` for GET/PUT/PATCH/DELETE; DELETE → `200 {}`; PUT keeps the id from the path.
- **Ownership:** the sandbox defines **no** ownership or tenancy rules. Any authenticated user can read and write
  every record, so no ownership tests were invented.
- **Relationships:** the only implemented rules are the `clientId`/`accountId` list filters and json-server's
  dependent removal on DELETE (F6). Both are now pinned by tests.
- **Validation errors:** none exist beyond auth (401/403), unknown id (404) and, after the repair, duplicate id (409).
  There is no 400/422 to test.

## 5. Coverage matrix

The primary metric is operation × documented-response coverage. Before = baseline log-derived
(`artifacts/baseline/operation-coverage.json`); after = the same log-derived method on a serial
`-Dhttp.log=true` run (`artifacts/after/task1-operation-coverage.json`).

| Metric | Baseline | After Task 1 |
|---|---|---|
| Advertised operations exercised | **6 / 25** | **25 / 25** |
| Documented responses exercised (operation × status) | **6 / 70** | **70 / 70** |
| HTTP requests per run | 11 | 517 |
| Operations whose status was asserted | 1 (DELETE /clients/{id}) | 25 |
| Resources with real CRUD | 1 of 4 | 4 of 4 |

| Area | Operation(s) | Expected assertions | Baseline test | Gap | Repair (scenario / code) |
|---|---|---|---|---|---|
| Login success | POST /auth/login 200 | status; exactly `{accessToken}`; JWT `sub`; `exp-iat = 3600`; token usable | called in every row, no assertion | F4 | `BaseTest.generateToken` asserts 200 + JWT; *Synthetic user … receives a one-hour JWT* (2) |
| Login failure | POST /auth/login 401 | status + exact message, 4 cases | none | F4 | *Login is rejected for …* (4) |
| Anonymous access | 24 protected ops → 403 | status + message, and **state unchanged** (authorized GET before/after) | none | F4 | *Anonymous <method> <path> is rejected with 403 and changes nothing* (24) |
| Token validity | GET with expired / wrong-key / malformed / no-scheme token → 403; locally signed valid token → 200 | status + message; control proves the fixture generator | none | F4 | 5 scenarios, `auth/JwtFixtures` (HS256 via `javax.crypto`) |
| Client CRUD | POST 201, GET 200, PUT 200, PATCH 200, DELETE 200, GET 404, list `?id=` → [] | status for every call, exact property set, every value, read-after-write, read-after-delete | client row; statuses mostly unasserted | F3 | `ClientAPI` strengthened; `ClientService` row `client` |
| Account / Portfolio / Transaction CRUD | same 6 operations × 3 | as above, exact body equality (BigDecimal numbers) | **no-op rows** | F2 | `ResourceAPI` + `AccountAPI`/`PortfolioAPI`/`TransactionAPI`; rows `account`/`portfolio`/`transaction` |
| Unknown ids | GET/PUT/PATCH/DELETE × 4 resources → 404 `{}` | status, empty body, PUT/PATCH did not create | none | – | *<method> on an unknown <resource> id …* (16) |
| Duplicate id | POST × 4 → 409 | status + message, original unchanged | none (sandbox answered 500) | F7 | server repair; *Creating a <resource> with an existing id …* (4) |
| Identity | PUT/PATCH with another id in the body | id unchanged, other id absent | none | – | *PUT and PATCH cannot change the id of a <resource>* (4) |
| Relationships | list filters `clientId`/`accountId`; DELETE client cascades | exact membership and bodies; children 404 after cascade | none | F6 | *List filters return exactly …*, *Deleting a client also deletes …* |
| Boundary values | 12 values (0, 0.01, −250.75, 1e-7, 2^53−1, unicode, empty, 300 chars, [] and 50 assets, …) | create response and fresh GET equal the sent body | none | – | *<resource>.<field> = <value> round-trips exactly …* (12) |
| Seeded random data | 25 accounts with seeded balances/types/currencies/dates | exact round-trip | none | – | *25 seeded random accounts round-trip exactly* |
| Stateful sequence | 40 seeded create/get/put/patch/delete/get-deleted ops vs a local model | server equals model after every op; final filtered list equals model | none | – | *A seeded random sequence of 40 account operations …* |
| Precision limit | balance 2^53+1 | stored value is the documented rounded value | none | F8 | `@characterization` scenario |
| Ownership rules | – | not defined by the sandbox | – | – | none: not invented (section 4) |
| Field validation (400/422) | – | not implemented by the sandbox | – | – | none possible; documented (F8) |

**Line/branch coverage: unmeasured, on purpose.** The system under test is a separate Node process
(json-server), and the Java code is the test client itself. JaCoCo would only measure the test code, and its
denominator would be the tests themselves. Node V8 coverage of `server/index.js` would cover ~150 lines of glue while the
behavior under test lives in the json-server library. Either percentage would mislead, so operation/response
coverage above is the reported metric.

## 6. Repairs and regression proofs

| Gap | Repair | Regression proof |
|---|---|---|
| F1 build gate | removed `testFailureIgnore` (still available explicitly via `-Dmaven.test.failure.ignore=true`) | Each of the 6 fault runs below exits Maven **1** (baseline: 0) |
| F2 no-op rows | `ResourceAPI` base class with real CRUD, status, exact-body, read-after-write and read-after-delete; concrete Account/Portfolio/Transaction APIs that create their own parent records | faults `delete-noop`, `patch-lost-update`, `amount-rounding` fail the account/portfolio/transaction rows |
| F3 weak client assertions | status on every call, exact property sets, read-after-delete (`404` + empty filtered list), seeded Faker | `delete-noop` now fails the `client` row (`expected HTTP 404 but was 200`) |
| F4 auth | asserted login; `Authentication.feature` (35 scenarios); `JwtFixtures` | `auth-bypass-item-get` (8 failures), `expired-token-accepted` (1 failure) |
| F5 seed mutation | `DB_MODE=memory` (seed loaded once, writes kept in memory) used by `scripts/run-suite.mjs` and Docker Compose (`:ro` mount); default `npm start` unchanged | `git status` stays clean after every run; the script checks record counts before and after the run (`leftover records: none`) |
| F6 parallel interference | each scenario creates its own client (and account); lists are always filtered by owned ids; reverse-order cleanup in `@After`; per-scenario seed = f(run seed, feature file, line) | serial (1 thread), default (4) and 8 threads all 80/80 green; the seeded 40-step model sequence is identical in serial and 8-thread runs; `list-filter-ignored` fault caught |
| F7 duplicate id 500 | server answers `409 {"message":"Duplicate id"}` before the router | 4 duplicate-id scenarios (failed with `expected 409 but was 500` before the fix) |
| F9 port | `PORT` env (default 3000) | the whole session ran on 3200 |
| F10 `mvnw` mode | `100755` | `git ls-files -s mvnw` (Linux execution not verified on this Windows machine; `scripts/run-suite.mjs` invokes `sh mvnw` anyway) |
| F11 tag filter | `tags = "not @wip"`; narrow with `-Dcucumber.filter.tags=…` | 4 features / 80 scenarios discovered |

### Seeded server faults (test-only, `SANDBOX_FAULT`, `server/test-faults.js`)

Full table: `artifacts/after/task1-fault-matrix.md`.

| Fault | Baseline suite | Baseline build | Repaired suite | Repaired build |
|---|---|---|---|---|
| `delete-noop` | 0 of 4 failed | exit 0 | 6 of 80 failed | exit 1 |
| `patch-lost-update` | 1 of 4 failed | exit 0 | 5 of 80 failed | exit 1 |
| `auth-bypass-item-get` | 0 of 4 failed | exit 0 | 8 of 80 failed | exit 1 |
| `expired-token-accepted` | 0 of 4 failed | exit 0 | 1 of 80 failed | exit 1 |
| `list-filter-ignored` | 0 of 4 failed | exit 0 | 6 of 80 failed | exit 1 |
| `amount-rounding` | 0 of 4 failed | exit 0 | 15 of 80 failed | exit 1 |

Command at the time: `node scripts/run-suite.mjs --fault <name> --expect-failure` (exit 0 only if the suite failed).
Since the review in section 9, `--expect-failure` also requires the fault's own failure signature, e.g.
`node scripts/run-suite.mjs --fault delete-noop --expect-failure --expect-match "expected HTTP 404 but was 200"`.
The re-run of all six faults with signatures is in `artifacts/after/task2-drift-matrix.md`.

## 7. Before vs after (Task 1)

| | Baseline 79ef951 | After Task 1 |
|---|---|---|
| Normal suite | 4 run / 4 passed (3 of them no-ops) | 80 run / 80 passed |
| Failing tests fail the build | no | yes |
| Operations / documented responses exercised | 6/25, 6/70 | 25/25, 70/70 |
| Seeded server faults detected (build red) | 0 / 6 | 6 / 6 |
| Seed file modified by a run | yes (file mode, rw Docker mount) | no (memory mode; leftover check) |
| Reproducible generated data | no | yes (`-Dtest.seed`, default 20261221) |
| Parallel modes verified | 4 threads (3 rows idle) | 1, 4 and 8 threads |

Evidence after Task 1: `artifacts/after/task1-run-summary.txt`, `task1-operation-coverage.json`,
`task1-fault-matrix.md`.

## 8. Blocked or not-run lanes

| Lane | Status | Requirement to run it |
|---|---|---|
| Docker Compose (`docker compose up --build --abort-on-container-exit --exit-code-from api-tests`) | not executed in this session | A machine where host port 3001 is free and `docker compose up` is allowed. The compose file was validated with `docker compose config`. The test image now needs `contract/` and `ai-proposals/` (added to the Dockerfile in Task 2). |
| Linux/macOS `./mvnw` | not executed (Windows machine) | Any Linux runner; the GitHub Actions workflow added in Task 2 runs on `ubuntu-latest` (not yet run remotely). |
| Remote CI | none existed at baseline | Added in Task 2; not run remotely (nothing was pushed). |

## 9. Corrections after an independent review (post Task 2)

An independent review of the branch found the issues below. Each fix is a new commit; no history was rewritten.

| # | Finding | Fix |
|---|---|---|
| 1 | The AI gate kept only body-schema request errors, so a proposal whose path did not resolve (`id` "A1/x" or "") was accepted even with an invalid body | The reconstructed request is validated in full; every validator error except security rejects it. Path parameter names must equal the template variables; values must be non-empty without `/ ? # \` |
| 2 | The gate never read `auth`, ignored query parameters and missing required bodies | Without a valid bearer token a protected operation may only expect 401/403; query keys are checked against the operation; a required body must be present. 8 probe cases (`ai-proposals/fixtures/review-probes-2026-12-21.json`) are now rejected, 3 controls accepted |
| 3 | The expected gate decisions were called "human labels" | They are author-written expected decisions (same session, same commit as the gate; each bad proposal trips one rule). Agreement shows intended behavior, not accuracy |
| 4 | The oracle self-check wrote a string-balance account into the shared database while the parallel "every stored record conforms" scenarios read `/accounts` | It reuses the seeded id `A123456`; the server answers 409 and stores nothing, and the step requires that 409 |
| 5 | `run-suite.mjs` passed a run with the contract switched off (`--mvn -Dcontract.validate=false`), and cleanup violations were logged and swallowed | PASS requires `target/contract/`, zero violations (cleanup included) and all 25 operations exercised; `--no-contract` and `--allow-partial-coverage` are explicit flags. A failed cleanup fails its scenario |
| 6 | `--expect-drift` passed on any failure plus any violation | Each drift has a signature (operations, validator key, JSON pointer, allowed scope); faults have failure signatures, overridable with `--expect-match` |
| 7 | With the contract off, the 4 conformance scenarios passed without checking anything | They are skipped with the reason |
| 8 | `DELETE /portfolios/{id}` was listed as reached under the content-type drift; it came only from cleanup | Violations carry `origin` (`test` or `cleanup`); reports mark cleanup-only operations |
| 9 | The README listed a Schemathesis lane that does not exist | Removed from the lanes table |
| 10 | Committed files named the owner; `config.properties` carried a second copy of the sandbox JWT key (added in `447d840`) | Committed files say "the repository owner". The key is removed from `config.properties`; the tests read it from `server/index.js`, where it has been a hard-coded constant since the baseline. **It is a sandbox-only public demo key** for mock tokens, not a credential for any system. `run-suite.mjs` now runs each suite with a random per-run key |
| 11 | The `test-faults.js` header said it loads only for `SANDBOX_FAULT` | It says `SANDBOX_FAULT` or `CONTRACT_DRIFT` |

Correction to the `b68209f` commit message: it says the `portfolio-content-type-text` drift passes the
functional suite with the contract layer off "(89/89 green)". At `b68209f` that run was not green. The oracle
self-check, added in the same commit, failed there because its layer was switched off. That added one failure
unrelated to the drift. `ad68e9e` made the self-check skip in that mode, and since finding 7 the four
conformance rows skip there too. The current contract-off numbers are in `artifacts/after/task2-drift-matrix.md`.
The message cannot be changed without rewriting history, so the correction is recorded here.

Results after the fixes, at code commit `0c98b93` (local runs, synthetic data):
- Normal run: 92 tests, 91 passed, 1 opt-in excluded. 25/25 operations, 0 violations, `RESULT: PASS`. Same on
  JDK 11.0.12.
- All 4 drifts match their signatures. With `--no-contract`, the content-type drift passes (5 contract-only
  scenarios skipped).
- All 6 faults fail with their signatures: 6, 5, 8, 1, 7 and 15 failed tests.
- `list-filter-ignored` now fails 7 tests, against 6 in the section 6 table. The extra failure is the
  client row's filtered-list check after delete (`GET /clients?id=<deleted id> still lists the deleted
  client`). It was added to `447d840` after the Task 1 fault matrix had been recorded, so that table
  understates it by one.
- Details: `artifacts/after/task2-run-summary.txt` and `artifacts/after/task2-drift-matrix.md`.
