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
