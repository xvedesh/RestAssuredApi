# Operation coverage (contract 1.0.0)

Operations exercised: 25/25; documented responses exercised: 70/70; requests: 445; contract violations: 0

| Operation | operationId | Documented | Observed (count) | Missing |
|---|---|---|---|---|
| POST /auth/login | login | 200, 401 | 200=76, 401=4 | - |
| GET /clients | listClients | 200, 403 | 200=2, 403=1 | - |
| POST /clients | createClient | 201, 403, 409 | 201=29, 403=1, 409=1 | - |
| GET /clients/{id} | getClient | 200, 403, 404 | 200=19, 403=1, 404=11 | - |
| PUT /clients/{id} | replaceClient | 200, 403, 404 | 200=2, 403=1, 404=1 | - |
| DELETE /clients/{id} | deleteClient | 200, 403, 404 | 200=2, 403=1, 404=1 | - |
| PATCH /clients/{id} | updateClient | 200, 403, 404 | 200=2, 403=1, 404=1 | - |
| GET /accounts | listAccounts | 200, 403 | 200=5, 403=1 | - |
| POST /accounts | createAccount | 201, 403, 409 | 201=47, 403=1, 409=1 | - |
| GET /accounts/{id} | getAccount | 200, 403, 404 | 200=65, 403=5, 404=15 | - |
| PUT /accounts/{id} | replaceAccount | 200, 403, 404 | 200=11, 403=1, 404=1 | - |
| DELETE /accounts/{id} | deleteAccount | 200, 403, 404 | 200=3, 403=1, 404=1 | - |
| PATCH /accounts/{id} | updateAccount | 200, 403, 404 | 200=10, 403=1, 404=1 | - |
| GET /portfolios | listPortfolios | 200, 403 | 200=4, 403=1 | - |
| POST /portfolios | createPortfolio | 201, 403, 409 | 201=9, 403=1, 409=1 | - |
| GET /portfolios/{id} | getPortfolio | 200, 403, 404 | 200=18, 403=1, 404=12 | - |
| PUT /portfolios/{id} | replacePortfolio | 200, 403, 404 | 200=2, 403=1, 404=1 | - |
| DELETE /portfolios/{id} | deletePortfolio | 200, 403, 404 | 200=1, 403=1, 404=1 | - |
| PATCH /portfolios/{id} | updatePortfolio | 200, 403, 404 | 200=2, 403=1, 404=1 | - |
| GET /transactions | listTransactions | 200, 403 | 200=5, 403=1 | - |
| POST /transactions | createTransaction | 201, 403, 409 | 201=10, 403=1, 409=1 | - |
| GET /transactions/{id} | getTransaction | 200, 403, 404 | 200=17, 403=1, 404=13 | - |
| PUT /transactions/{id} | replaceTransaction | 200, 403, 404 | 200=2, 403=1, 404=1 | - |
| DELETE /transactions/{id} | deleteTransaction | 200, 403, 404 | 200=1, 403=1, 404=1 | - |
| PATCH /transactions/{id} | updateTransaction | 200, 403, 404 | 200=2, 403=1, 404=1 | - |
