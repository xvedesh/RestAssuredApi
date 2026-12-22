@Negative
Feature: Documented error responses of the sandbox resources
  Unknown ids answer 404 with an empty JSON object for every item operation, and PUT/PATCH on an unknown id
  must not create the record. Creating a record with an id that already exists answers
  409 {"message":"Duplicate id"} and leaves the original untouched (before the Task 1 sandbox repair this
  was HTTP 500 with an HTML stack trace).
  The sandbox performs no field-level validation, so no 400/422 responses exist to test (see coverage audit).

  Scenario Outline: <method> on an unknown <resource> id answers 404 {} and creates nothing
    When I send "<method>" for an unknown "<resource>" id
    Then the response is HTTP 404 with an empty object
    And the unknown "<resource>" id still does not exist

    Examples:
      | resource    | method |
      | client      | GET    |
      | client      | PUT    |
      | client      | PATCH  |
      | client      | DELETE |
      | account     | GET    |
      | account     | PUT    |
      | account     | PATCH  |
      | account     | DELETE |
      | portfolio   | GET    |
      | portfolio   | PUT    |
      | portfolio   | PATCH  |
      | portfolio   | DELETE |
      | transaction | GET    |
      | transaction | PUT    |
      | transaction | PATCH  |
      | transaction | DELETE |

  Scenario Outline: Creating a <resource> with an existing id answers 409 and keeps the original
    Given I have created a "<resource>" record
    When I POST a different "<resource>" body that reuses the same id
    Then the response is HTTP 409 with message "Duplicate id"
    And the "<resource>" record still has its original content

    Examples:
      | resource    |
      | client      |
      | account     |
      | portfolio   |
      | transaction |
