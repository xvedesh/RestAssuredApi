@Stateful
Feature: Stateful behavior, identity, relationships and boundary values
  Every scenario creates its own parent client (and account where needed), so parallel scenarios never share
  a mutable record. Generated values come from the run seed (-Dtest.seed, default 20261221) combined with the
  scenario location, so a failing case is reproducible with the seed printed in the log.

  Scenario Outline: PUT and PATCH cannot change the id of a <resource>
    Given I have created a "<resource>" record
    When I PUT a valid "<resource>" body that carries a different id
    Then the response keeps the original id and the new values
    And the original "<resource>" id returns the PUT body and the other id does not exist
    When I PATCH the "<resource>" with only a different id
    Then the "<resource>" record still has the original id

    Examples:
      | resource    |
      | client      |
      | account     |
      | portfolio   |
      | transaction |

  Scenario: List filters return exactly the records that belong to one client or account
    Given a fresh client with 2 accounts, 2 portfolios and 3 transactions on its first account
    Then GET "/accounts" filtered by "clientId" returns exactly that client's accounts
    And GET "/portfolios" filtered by "clientId" returns exactly that client's portfolios
    And GET "/transactions" filtered by "clientId" returns exactly that client's transactions
    And GET "/transactions" filtered by "accountId" returns exactly the first account's transactions

  Scenario: Deleting a client also deletes its accounts, portfolios and transactions
    Given a fresh client with 2 accounts, 2 portfolios and 3 transactions on its first account
    When I delete that client
    Then none of that client's accounts, portfolios or transactions exist any more

  Scenario Outline: <resource>.<field> = <value> round-trips exactly through POST and GET
    When I create a "<resource>" whose "<field>" is <value>
    Then the create response and a fresh GET both return exactly the body that was sent

    Examples:
      | resource  | field     | value                         |
      | account   | balance   | 0                             |
      | account   | balance   | 0.01                          |
      | account   | balance   | -250.75                       |
      | account   | balance   | 0.0000001                     |
      | account   | balance   | 9007199254740991              |
      | account   | balance   | 1234567890.12                 |
      | client    | firstName | "Zoë Ñúñez-李"                 |
      | client    | lastName  | ""                            |
      | client    | lastName  | "<300 x a>"                   |
      | portfolio | assets    | []                            |
      | portfolio | assets    | "<50 seeded assets>"          |
      | transaction | amount  | 0.5                           |

  Scenario: 25 seeded random accounts round-trip exactly (reproducible with -Dtest.seed)
    When I create 25 accounts with seeded random balances, types, currencies and dates
    Then every create response and a fresh GET of each account return exactly the body that was sent

  @characterization
  Scenario: Integers above 2^53 are silently rounded by the sandbox (documented limitation)
    When I create a "account" whose "balance" is 9007199254740993
    Then the stored "balance" is 9007199254740992 instead of the value that was sent

  Scenario: A seeded random sequence of 40 account operations keeps the server equal to a local model
    Given a fresh client for the account model
    When I run 40 seeded random create, get, put, patch and delete operations against its accounts
    Then after every operation the server agreed with the model
    And GET "/accounts" filtered by the client's id returns exactly the model's accounts
