@Contract
Feature: The sandbox conforms to its versioned OpenAPI contract (contract/openapi.yaml)
  Every request in every feature passes through the contract filter, which validates the request and the
  response against the contract and fails the step with the method, path template, status and expected vs
  actual value. This feature additionally reads complete collections, so every stored record (seed data
  included) is validated against its schema, and pins the contract's scope to the advertised operations.

  Scenario Outline: Every stored record in <collection> conforms to the contract
    When I list every record in "<collection>"
    Then the list contains the seeded ids "<seededIds>"

    Examples:
      | collection    | seededIds                                      |
      | /clients      | 1, 2                                           |
      | /accounts     | A123456, A654321, A123457, A654323             |
      | /portfolios   | P123456, P123458                               |
      | /transactions | T123456789, T987654321, T123456778, T987654397 |

  Scenario: The contract filter fails a request that breaks the contract (oracle self-check)
    When I create an account whose balance is the string "100.00" through the contract filter
    Then the call fails with a contract violation naming "POST /accounts" at "/balance"

  Scenario: The contract describes exactly the advertised operations
    Then the contract version is "1.0.0" and defines 70 documented responses for these operations:
      | POST   /auth/login         |
      | GET    /clients            |
      | POST   /clients            |
      | GET    /clients/{id}       |
      | PUT    /clients/{id}       |
      | PATCH  /clients/{id}       |
      | DELETE /clients/{id}       |
      | GET    /accounts           |
      | POST   /accounts           |
      | GET    /accounts/{id}      |
      | PUT    /accounts/{id}      |
      | PATCH  /accounts/{id}      |
      | DELETE /accounts/{id}      |
      | GET    /portfolios         |
      | POST   /portfolios         |
      | GET    /portfolios/{id}    |
      | PUT    /portfolios/{id}    |
      | PATCH  /portfolios/{id}    |
      | DELETE /portfolios/{id}    |
      | GET    /transactions       |
      | POST   /transactions       |
      | GET    /transactions/{id}  |
      | PUT    /transactions/{id}  |
      | PATCH  /transactions/{id}  |
      | DELETE /transactions/{id}  |
