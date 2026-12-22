@Auth
Feature: Authentication and authorization of the sandbox API
  POST /auth/login issues an HS256 JWT (sub = username, lifetime 1 hour) for the configured synthetic users
  and answers 401 {"message":"Authentication failed"} otherwise. Every other route requires
  "Authorization: Bearer <valid, unexpired token signed with the sandbox key>" and answers
  403 {"message":"Not authorized"} otherwise. The sandbox defines no per-user ownership rules:
  any authenticated user may read and write every record.

  Scenario Outline: Synthetic user <username> receives a one-hour JWT
    When I log in as "<username>" with password "<password>"
    Then the login succeeds with a JWT for subject "<username>" valid for 3600 seconds

    Examples:
      | username | password  |
      | user1    | password1 |
      | user2    | password2 |

  Scenario Outline: Login is rejected for <case>
    When I log in as "<username>" with password "<password>"
    Then the response is HTTP 401 with message "Authentication failed"

    Examples:
      | case                         | username | password  |
      | a wrong password             | user1    | wrong     |
      | an unknown user              | mallory  | password1 |
      | another user's password      | user1    | password2 |
      | empty credentials            |          |           |

  Scenario Outline: Anonymous <method> <path> is rejected with 403 and changes nothing
    Given I remember the current state of "<target>"
    When I send "<method>" to "<path>" without a token
    Then the response is HTTP 403 with message "Not authorized"
    And "<target>" still has the remembered state

    Examples:
      | method | path                    | target                   |
      | GET    | /clients                | /clients/1               |
      | POST   | /clients                | /clients/{new}           |
      | GET    | /clients/1              | /clients/1               |
      | PUT    | /clients/1              | /clients/1               |
      | PATCH  | /clients/1              | /clients/1               |
      | DELETE | /clients/1              | /clients/1               |
      | GET    | /accounts               | /accounts/A123456        |
      | POST   | /accounts               | /accounts/{new}          |
      | GET    | /accounts/A123456       | /accounts/A123456        |
      | PUT    | /accounts/A123456       | /accounts/A123456        |
      | PATCH  | /accounts/A123456       | /accounts/A123456        |
      | DELETE | /accounts/A123456       | /accounts/A123456        |
      | GET    | /portfolios             | /portfolios/P123456      |
      | POST   | /portfolios             | /portfolios/{new}        |
      | GET    | /portfolios/P123456     | /portfolios/P123456      |
      | PUT    | /portfolios/P123456     | /portfolios/P123456      |
      | PATCH  | /portfolios/P123456     | /portfolios/P123456      |
      | DELETE | /portfolios/P123456     | /portfolios/P123456      |
      | GET    | /transactions           | /transactions/T123456789 |
      | POST   | /transactions           | /transactions/{new}      |
      | GET    | /transactions/T123456789 | /transactions/T123456789 |
      | PUT    | /transactions/T123456789 | /transactions/T123456789 |
      | PATCH  | /transactions/T123456789 | /transactions/T123456789 |
      | DELETE | /transactions/T123456789 | /transactions/T123456789 |

  Scenario Outline: A request with <token> is rejected with 403
    When I send "GET" to "/accounts/A123456" with "<token>"
    Then the response is HTTP 403 with message "Not authorized"

    Examples:
      | token                                     |
      | an expired token signed with the sandbox key |
      | a token signed with a different key       |
      | a malformed token                         |
      | a valid token without the Bearer scheme   |

  Scenario: A locally signed, unexpired sandbox token is accepted (control for the synthetic token fixtures)
    When I send "GET" to "/accounts/A123456" with "a valid locally signed token"
    Then the response is HTTP 200
