# Task 1 regression proofs: seeded server faults (local, synthetic data, 2026-12-21)

Each fault is a test-only server defect (server/test-faults.js, env SANDBOX_FAULT, never set by the normal suite).
Baseline suite = test code of 79ef951 (exported with git archive) run against the faulty server.
Repaired suite = this branch via `node scripts/run-suite.mjs --fault <name> --expect-failure` (script exit 0 = failure detected).
Counts come from target/surefire-reports/testng-results.xml of each run.

| Fault | Baseline suite (4 tests) | Baseline build exit | Repaired suite (80 tests) | Repaired exit (expect-failure) | First failing assertion (repaired) |
|---|---|---|---|---|---|
| `delete-noop` | 0 failed of 4 | 0 | 6 failed / 80 | 0 | GET /clients/{clientId} [fdb2cde7-d19c-4aad-bb73-9fa22d43e16c] expected HTTP 404 but was 200; body: { |
| `patch-lost-update` | 1 failed of 4 | 0 | 5 failed / 80 | 0 | Value mismatch for attribute: street expected [9739 Kunze Viaduct] but found [067 Margart Trace] |
| `auth-bypass-item-get` | 0 failed of 4 | 0 | 8 failed / 80 | 0 | GET /clients/1 expected HTTP 403 but was 200; body: { |
| `expired-token-accepted` | 0 failed of 4 | 0 | 1 failed / 80 | 0 | GET /accounts/A123456 expected HTTP 403 but was 200; body: { |
| `list-filter-ignored` | 0 failed of 4 | 0 | 6 failed / 80 | 0 | GET /portfolios?id=PRT-f1285ba2-b1f6-4a11-8ec3-fa47ea30b92b still lists the deleted record: [{"id":"P123456","clientId":1,"name":"Retirement Fund","as... |
| `amount-rounding` | 0 failed of 4 | 0 | 15 failed / 80 | 0 | POST /accounts response body mismatch: |

Baseline detection: 1 of 6 faults produced a failing test (patch-lost-update, client row only) and 0 of 6 failed the build (testFailureIgnore=true).
Repaired detection: 6 of 6 faults fail the suite and the build (nonzero Maven exit).

## Isolation and reproducibility runs (repaired suite, normal server)

```
serial exit=0 TestNG results  : total=80 passed=80 failed=0 skipped=0
threads8 exit=0 TestNG results  : total=80 passed=80 failed=0 skipped=0
seed4242 exit=0 TestNG results  : total=80 passed=80 failed=0 skipped=0
serial: [model] operations {create=4, put=9, get=14, patch=8, delete=2, getDeleted=3} final accounts 2
threads8: [model] operations {create=4, put=9, get=14, patch=8, delete=2, getDeleted=3} final accounts 2
seed4242: [model] operations {create=7, get=9, delete=5, getDeleted=10, patch=4, put=5} final accounts 2
```

serial = -Dcucumber.threads=1, threads8 = -Dcucumber.threads=8 (default 4), seed4242 = --seed 4242.
The seeded 40-step model sequence is identical in the serial and 8-thread runs (same seed) and differs for seed 4242,
so generated data does not depend on thread scheduling. Every normal run ended with 'leftover records: none'.
