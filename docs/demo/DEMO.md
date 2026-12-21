# Demo: OpenAPI contract checks, seeded response drift and an AI proposal gate

Everything in this demo is local and synthetic: a json-server sandbox started on port **3200** with an
in-memory copy of `server/clients.json`, mock users `user1`/`user2`, and generated records. No external
service, account or AI model is used. The results below come from local runs on Windows 11 (Java 18.0.1 and
JDK 11.0.12, Node 24.13) at code commit `0c98b93`. Nothing here was observed in remote CI.

## 0. Setup (once)

```bash
cd server && npm ci && cd ..
```

Requirements: Java 11+ and Node 20+. Maven comes from the wrapper. Port 3200 must be free: the script refuses a
busy port and never stops a server it did not start. Use `--port <n>` for another port. Each run uses a fresh
random JWT key for the sandbox and the tests. It is passed by environment and never printed.

## 1. Clean run (expected: green)

```bash
node scripts/run-suite.mjs
```

Expected summary lines, from `target/surefire-reports/testng-results.xml` and `target/contract/`:

```text
TestNG results  : total=92 passed=91 failed=0 skipped=0 ignored=1 (excluded by the suite file, e.g. opt-in tests)
contract        : operations 25/25, documented responses 70/70, requests 445, outside spec 0, violations 0
leftover records: none (every created record was cleaned up)
maven exit code : 0
RESULT: PASS
```

- `total=92 passed=91`: 86 Cucumber scenarios plus 5 offline AI-gate tests. `ignored=1`
  is the opt-in external-file gate test, which `testng.xml` excludes.
- `operations 25/25, documented responses 70/70`: every operation and every documented status code of
  `contract/openapi.yaml` was exercised, and every request and response matched the contract.
- PASS also requires zero contract violations, cleanup included, and no leftover records. Running with
  the contract switched off through `--mvn "-Dcontract.validate=false"` fails with
  `RESULT: FAIL (no contract report ...)`. Comparison runs use `--no-contract`.
- Artifacts:
  - `target/contract/operation-coverage.md`
  - `target/contract/violations.json` (empty)
  - `target/ai-proposals/gate-report.md`
  - `target/run-suite/summary.json`

## 2. Controlled failing run: seeded response drift (expected: exit 1)

The server has a test-only switch, `CONTRACT_DRIFT`, that changes what clients receive while the data is
stored correctly. The normal run never sets it.

```bash
node scripts/run-suite.mjs --drift account-balance-string
echo $?        # 1
```

Expected lines show the failing method + path template and expected vs actual:

```text
TestNG results  : total=92 passed=64 failed=27 skipped=0 ignored=1 (excluded by the suite file, e.g. opt-in tests)
contract violations (3 distinct):
  GET /accounts/{id} (getAccount) -> HTTP 200  [8x]
      /balance: expected type number, actual string "890000.00"
  POST /accounts (createAccount) -> HTTP 201  [18x]
      /balance: expected type number, actual string "554340.72"
  GET /accounts (listAccounts) -> HTTP 200  [1x]
      /0/balance: expected type number, actual string "890000.00"
      /1/balance: expected type number, actual string "50000.00"
      /2/balance: expected type number, actual string "350000.00"
      /3/balance: expected type number, actual string "60000.00"
RESULT: FAIL (maven exit code 1; 27 failed test(s); 27 contract violation(s), cleanup included)
```

`27 contract violation(s)` counts occurrences (8 + 18 + 1). `3 distinct` groups them by operation and status.
The sample value per operation is the first occurrence recorded. With parallel threads it can differ between
runs, but the operation, pointer and types do not. The same findings appear in each failing step as
`CONTRACT VIOLATION GET /accounts/{id} (getAccount) -> HTTP 200 ... expected type number, actual string "890000.00"`.

### All four drifts, with and without the contract layer

`--expect-drift` is the CI form. It exits 0 only if the suite failed and the reported violations match the
drift's signature in `scripts/run-suite.mjs`: each expected operation with its validator key and JSON pointer,
and no finding outside the drift's scope.

`--no-contract` runs the same functional assertions without the contract filter. In those runs the five
contract-only scenarios are skipped: the four "every stored record conforms" rows and the oracle self-check.
Without the filter they would check nothing.

| Drift (`--drift`) | What changes | Contract on: failed tests, distinct violations (operations) | Contract off: failed / skipped |
|---|---|---|---|
| `account-balance-string` | accounts: `balance` sent as a string (`"1500.00"`) | 27 failed, 3 distinct (`GET /accounts`, `GET /accounts/{id}`, `POST /accounts`) | 18 / 5 (Maven exit 1) |
| `client-email-renamed` | clients: `email` renamed to `emailAddress` | 35 failed, 3 distinct (`GET /clients`, `GET /clients/{id}`, `POST /clients`) | 29 / 5 (Maven exit 1) |
| `transaction-create-200` | `POST /transactions` answers 200 instead of 201 | 6 failed, 1 distinct (`POST /transactions`) | 6 / 5 (Maven exit 1) |
| `portfolio-content-type-text` | portfolios: JSON sent as `text/plain` | 13 failed, 4 distinct (`DELETE /portfolios/{id}` *(cleanup)*, `GET /portfolios`, `GET /portfolios/{id}`, `POST /portfolios`) | 0 / 5 (Maven exit 0) |

Violations marked *(cleanup)* came from the `@After` cleanup of records, not from a scenario step. Example:
`DELETE /portfolios/{id}` under the content-type drift. A cleanup that breaks the contract fails its scenario.

`portfolio-content-type-text` is the case for the contract layer. The functional tests parse the body whatever
its Content-Type, so the whole functional suite passes. The contract filter reports each portfolio operation
the scenarios reached (`expected Content-Type [application/json], actual Content-Type text/plain; charset=utf-8`).
PUT and PATCH are never reached once the POST step fails.

In the other three drifts the strict functional assertions also fail. There the contract adds the
spec-anchored message (operation id, path template, JSON pointer, expected vs actual). It also checks records
that no functional test asserts, such as the full seed collections.

## 3. AI proposal gate (offline, replay)

```bash
./mvnw test -Dtestng.suite.file=testng-ai-gate.xml
```

Inputs are two **replay** fixtures, hand-authored in this session. They are not output of a model call and
say nothing about any model's quality:
- `ai-proposals/fixtures/replay-2026-12-21.json`: 12 proposals.
- `ai-proposals/fixtures/review-probes-2026-12-21.json`: 11 cases from an independent review of an earlier gate
  version. 8 of them were wrongly accepted by that version; 3 are accepted controls.

The expected decisions sit in separate files that the gate never reads. They were written by the same author
as the gate, and each bad proposal targets one rule. So agreement shows the gate does what its author
intended; it is not an accuracy measurement.

Replay fixture (`target/ai-proposals/gate-report.md`):

```text
Provenance: replay - Claude (coding agent), hand-authored in the 2026-12-21 session
Accepted (pending review): 6, rejected: 6

| id    | decision                | operation                      | reason                         | detail |
|-------|-------------------------|--------------------------------|--------------------------------|--------|
| P-001 | ACCEPTED_PENDING_REVIEW | GET /accounts/{id}             | -                              | in contract 1.0.0 as getAccount -> HTTP 404; needs independent review; fills a gap: GET /accounts/{id} 404 not exercised in the coverage report |
| P-002 | ACCEPTED_PENDING_REVIEW | GET /transactions              | -                              | in contract 1.0.0 as listTransactions -> HTTP 200; needs independent review; fills a gap: GET /transactions 200 not exercised in the coverage report |
| P-003 | ACCEPTED_PENDING_REVIEW | DELETE /clients/{id}           | -                              | in contract 1.0.0 as deleteClient -> HTTP 200; needs independent review; already covered: DELETE /clients/{id} 200 exercised in the coverage report |
| P-004 | ACCEPTED_PENDING_REVIEW | POST /portfolios               | -                              | in contract 1.0.0 as createPortfolio -> HTTP 201; needs independent review; fills a gap: POST /portfolios 201 not exercised in the coverage report |
| P-005 | REJECTED                | POST /accounts/{id}/transfer   | OPERATION_NOT_IN_SPEC          | path /accounts/{id}/transfer is not defined by contract 1.0.0; defined paths: /auth/login, /clients, /clients/{id}, /accounts, /accounts/{id}, /portfolios, /portfolios/{id}, /transactions, /transactions/{id} |
| P-006 | REJECTED                | GET /accounts                  | BASE_URL                       | scheme must be http for the local sandbox, got https (https://sandbox.example-bank.test) |
| P-007 | REJECTED                | DELETE /auth/login             | METHOD_NOT_DEFINED             | DELETE is not defined for /auth/login in contract 1.0.0; defined methods: [POST] |
| P-008 | REJECTED                | PATCH /accounts/{id}           | STATUS_NOT_DOCUMENTED          | HTTP 422 is not a documented response of PATCH /accounts/{id} (updateAccount); documented: [200, 403, 404] |
| P-009 | REJECTED                | POST /accounts                 | REQUEST_BODY_VIOLATES_CONTRACT | POST /accounts: validation.request.body.schema.type: [Path '/balance'] Instance type (string) does not match any allowed primitive type (allowed: ["integer","number"]) |
| P-10  | REJECTED                | GET /portfolios/{id}           | SCHEMA                         | (root): object has missing required properties (["expected"]); /id: ECMA 262 regex "^P-[0-9]{3}$" does not match input string "P-10"; /intent: instance value ("exploratory") not found in enum (possible values: ["happy-path","negative","boundary","stateful","relationship","security"]); /title: string "Portfolio" is too short (length: 9, required minimum: 10) |
| P-011 | ACCEPTED_PENDING_REVIEW | POST /auth/login               | -                              | in contract 1.0.0 as login -> HTTP 401; needs independent review; fills a gap: POST /auth/login 401 not exercised in the coverage report |
| P-012 | ACCEPTED_PENDING_REVIEW | GET /portfolios/{id}           | -                              | in contract 1.0.0 as getPortfolio -> HTTP 403; needs independent review; fills a gap: GET /portfolios/{id} 403 not exercised in the coverage report |
```

Review probes (`target/ai-proposals/gate-report-review-probes.md`):

```text
Provenance: replay - Claude (coding agent), written in the 2026-12-21 session from an independent review's p...
Accepted (pending review): 3, rejected: 8

| id    | decision                | operation                      | reason                         | detail |
|-------|-------------------------|--------------------------------|--------------------------------|--------|
| P-101 | REJECTED                | PUT /accounts/{id}             | PATH_PARAMS_INVALID            | path parameter id="A1/x" is empty or contains '/', '?', '#' or '\' (it would not address /accounts/{id}) |
| P-102 | REJECTED                | PUT /accounts/{id}             | PATH_PARAMS_INVALID            | path parameter id="" is empty or contains '/', '?', '#' or '\' (it would not address /accounts/{id}) |
| P-103 | REJECTED                | PUT /accounts/{id}             | REQUEST_BODY_VIOLATES_CONTRACT | PUT /accounts/{id}: validation.request.body.schema.type: [Path '/balance'] Instance type (string) does not match any allowed primitive type (allowed: ["integer","number"]) |
| P-104 | REJECTED                | PUT /accounts/{id}             | PATH_PARAMS_INVALID            | path parameters [accountId] do not match the variables [id] of /accounts/{id} |
| P-105 | REJECTED                | GET /clients                   | AUTH_INCONSISTENT              | GET /clients requires a bearer token; with auth none only 401/403 can be expected, not HTTP 200 |
| P-106 | REJECTED                | GET /portfolios/{id}           | AUTH_INCONSISTENT              | GET /portfolios/{id} requires a bearer token; with auth expired-token only 401/403 can be expected, not HTTP 200 |
| P-107 | REJECTED                | POST /clients                  | REQUEST_BODY_VIOLATES_CONTRACT | POST /clients requires a request body; none given |
| P-108 | REJECTED                | GET /clients                   | QUERY_PARAMETER_NOT_IN_SPEC    | query parameter(s) [drop] not defined for GET /clients; defined: [id] |
| P-109 | ACCEPTED_PENDING_REVIEW | GET /clients                   | -                              | in contract 1.0.0 as listClients -> HTTP 403; needs independent review; fills a gap: GET /clients 403 not exercised in the coverage report |
| P-110 | ACCEPTED_PENDING_REVIEW | PUT /accounts/{id}             | -                              | in contract 1.0.0 as replaceAccount -> HTTP 200; needs independent review; fills a gap: PUT /accounts/{id} 200 not exercised in the coverage report |
| P-111 | ACCEPTED_PENDING_REVIEW | POST /clients                  | -                              | in contract 1.0.0 as createClient -> HTTP 201; needs independent review; already covered: POST /clients 201 exercised in the coverage report |
```

The made-up endpoint `POST /accounts/{id}/transfer` is rejected with `OPERATION_NOT_IN_SPEC` and the list of
real paths. "Accepted" means only "not provably wrong for contract 1.0.0". A person still reviews each
accepted intent and writes the test. The gate never executes or requests anything from a proposal. The
`REQUEST_VIOLATES_CONTRACT` reason is a fallback for request errors outside the body; no fixture reaches it
with this contract.

### Live lane (opt-in, not run)

No command in this repository calls a model, reads a model API key, or sends data to a provider. The
prompt for a manual live run is exported to `target/ai-proposals/prompt.md`. It contains the operation
allowlist, the coverage gaps from the baseline report and the output schema. Someone with approval can run a
model by hand and gate its output:

```bash
./mvnw test -Dtestng.suite.file=testng-ai-gate.xml -Dai.proposals.file=path/to/proposals.json
```

Status: not run, awaiting the repository owner's approval for model spend.

## 4. Seeded server faults (Task 1 regression proofs)

```bash
node scripts/run-suite.mjs --fault delete-noop --expect-failure --expect-match "expected HTTP 404 but was 200"
```

Each fault has a built-in failure signature (`FAULT_SIGNATURES` in `scripts/run-suite.mjs`), and
`--expect-match` overrides it. The run exits 0 only if the suite failed with a message that matches. A wrong
pattern is refused: `--expect-match "expected HTTP 403 but was 200"` on `delete-noop` exits 1.

| Fault (`--fault`) | Signature | Failed tests | Exit with `--expect-failure` |
|---|---|---|---|
| `delete-noop` | `/expected HTTP 404 but was 200/` | 6 of 92 | 0 (Maven exit 1) |
| `patch-lost-update` | `/persisted state differs from the last write\|Value mismatch for attribute/` | 5 of 92 | 0 (Maven exit 1) |
| `auth-bypass-item-get` | `/GET \/\w+\/\S+ expected HTTP 403 but was 200/` | 8 of 92 | 0 (Maven exit 1) |
| `expired-token-accepted` | `/expected HTTP 403 but was 200/` | 1 of 92 | 0 (Maven exit 1) |
| `list-filter-ignored` | `/still lists the deleted record\|GET \/\w+\?(clientId\|accountId)=/` | 7 of 92 | 0 (Maven exit 1) |
| `amount-rounding` | `/response body mismatch[\s\S]*(balance\|amount)/` | 15 of 92 | 0 (Maven exit 1) |

## 5. What is replay, synthetic or live

| Item | Label |
|---|---|
| Sandbox data, users, tokens | synthetic (seed file + seeded generators; tokens signed with a random per-run key) |
| Contract drift, server faults | synthetic, test-only switches |
| AI proposals | replay (hand-authored fixtures); live lane not run |
| All results in this file | local runs; the GitHub Actions workflow has not been run remotely yet |
