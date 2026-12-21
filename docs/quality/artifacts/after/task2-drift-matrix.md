# Task 2: seeded response drift, contract on vs off

Local runs at `ad68e9e0daab`, Windows 11, Java 18.0.1, synthetic sandbox on port 3200.
Command: `node scripts/run-suite.mjs --drift <name> --expect-drift` (contract on) and `node scripts/run-suite.mjs --drift <name> --mvn "-Dcontract.validate=false"` (contract off). 91 TestNG tests per run (1 opt-in test excluded). With the contract off, the oracle self-check is skipped.

| Drift | Change | Contract on: failed / distinct violations | Operations reported | Contract off: failed |
|---|---|---|---|---|
| `account-balance-string` | accounts: `balance` sent as a string (`"1500.00"`) | 27 / 3 | `GET /accounts/{id}`, `GET /accounts`, `POST /accounts` | 18 |
| `client-email-renamed` | clients: `email` renamed to `emailAddress` | 35 / 3 | `GET /clients/{id}`, `GET /clients`, `POST /clients` | 29 |
| `transaction-create-200` | `POST /transactions` answers 200 instead of 201 | 6 / 1 | `POST /transactions` | 6 |
| `portfolio-content-type-text` | portfolios: JSON sent as `text/plain` | 13 / 4 | `DELETE /portfolios/{id}`, `GET /portfolios/{id}`, `GET /portfolios`, `POST /portfolios` | 0 |

Exit codes:

```text
HEAD ad68e9e0daab3887d167d793fe942113f48b9690
normal exit=0
drift account-balance-string plain exit=1
drift account-balance-string contract-on --expect-drift exit=0
drift account-balance-string contract-off exit=1
drift client-email-renamed contract-on --expect-drift exit=0
drift client-email-renamed contract-off exit=1
drift transaction-create-200 contract-on --expect-drift exit=0
drift transaction-create-200 contract-off exit=1
drift portfolio-content-type-text contract-on --expect-drift exit=0
drift portfolio-content-type-text contract-off exit=0
ai-gate exit=0
normal jdk11 exit=0
done
```
