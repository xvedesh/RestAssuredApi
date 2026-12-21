# Task 2: seeded response drift, contract on vs off

Local runs at code commit `0c98b939e103`, Windows 11, Java 18.0.1, synthetic sandbox on port 3200.
Commands: `node scripts/run-suite.mjs --drift <name> --expect-drift` (contract on; exit 0 only if the suite failed and the violations match the drift's signature) and `node scripts/run-suite.mjs --drift <name> --no-contract` (contract off). 92 TestNG tests per run (1 opt-in test excluded). With the contract off, the 5 contract-only scenarios (4 conformance rows and the oracle self-check) are skipped.

Operations marked *(cleanup)* were reported only from the `@After` cleanup of created records, not from a scenario step.

| Drift | Change | Contract on: failed / distinct violations | Operations reported | Signature check exit | Contract off: failed / skipped |
|---|---|---|---|---|---|
| `account-balance-string` | accounts: `balance` sent as a string (`"1500.00"`) | 27 / 3 | `GET /accounts`, `GET /accounts/{id}`, `POST /accounts` | 0 | 18 / 5 |
| `client-email-renamed` | clients: `email` renamed to `emailAddress` | 35 / 3 | `GET /clients`, `GET /clients/{id}`, `POST /clients` | 0 | 29 / 5 |
| `transaction-create-200` | `POST /transactions` answers 200 instead of 201 | 6 / 1 | `POST /transactions` | 0 | 6 / 5 |
| `portfolio-content-type-text` | portfolios: JSON sent as `text/plain` | 13 / 4 | `DELETE /portfolios/{id}` *(cleanup)*, `GET /portfolios`, `GET /portfolios/{id}`, `POST /portfolios` | 0 | 0 / 5 |

## Seeded server faults (Task 1 faults, re-run with failure signatures)

Command: `node scripts/run-suite.mjs --fault <name> --expect-failure` (exit 0 only if a failure matches the fault's signature).

| Fault | Signature | Failed tests | Exit |
|---|---|---|---|
| `delete-noop` | `/expected HTTP 404 but was 200/` | 6 of 92 | 0 (Maven exit 1) |
| `patch-lost-update` | `/persisted state differs from the last write\|Value mismatch for attribute/` | 5 of 92 | 0 (Maven exit 1) |
| `auth-bypass-item-get` | `/GET \/\w+\/\S+ expected HTTP 403 but was 200/` | 8 of 92 | 0 (Maven exit 1) |
| `expired-token-accepted` | `/expected HTTP 403 but was 200/` | 1 of 92 | 0 (Maven exit 1) |
| `list-filter-ignored` | `/still lists the deleted record\|GET \/\w+\?(clientId\|accountId)=/` | 7 of 92 | 0 (Maven exit 1) |
| `amount-rounding` | `/response body mismatch[\s\S]*(balance\|amount)/` | 15 of 92 | 0 (Maven exit 1) |

Exit codes of the whole matrix:

```text
HEAD 0c98b939e103bbea44a29e3a3fc7f961316766ec
normal exit=0
drift account-balance-string plain exit=1
drift account-balance-string --expect-drift exit=0
drift account-balance-string --no-contract exit=1
drift client-email-renamed --expect-drift exit=0
drift client-email-renamed --no-contract exit=1
drift transaction-create-200 --expect-drift exit=0
drift transaction-create-200 --no-contract exit=1
drift portfolio-content-type-text --expect-drift exit=0
drift portfolio-content-type-text --no-contract exit=0
fault delete-noop --expect-failure exit=0
fault patch-lost-update --expect-failure exit=0
fault auth-bypass-item-get --expect-failure exit=0
fault expired-token-accepted --expect-failure exit=0
fault list-filter-ignored --expect-failure exit=0
fault amount-rounding --expect-failure exit=0
fault delete-noop wrong --expect-match exit=1 (expected 1)
ai-gate exit=0
normal jdk11 exit=0
done
```
