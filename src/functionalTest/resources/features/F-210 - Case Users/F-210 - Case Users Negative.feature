@F-210 @CCD-4721
Feature: F-210: Reject invalid case-user requests and preserve existing assignments

  # The @F-210 After hook cleans roles on fresh cases, including when a scenario fails.

  Background:
    Given an appropriate test context as detailed in the test data source
      And a user [the invoking user of the case-user request],
      And a user [the assignee of the case-user roles],

  @S-210.4
  Scenario: GET rejects a missing user authentication token
    When a request is prepared with appropriate values,
      And it is submitted to call the [Get Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.5
  Scenario: POST rejects a missing user authentication token
    When a request is prepared with appropriate values,
      And it is submitted to call the [Add Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.6
  Scenario: DELETE rejects a missing user authentication token
    When a request is prepared with appropriate values,
      And it is submitted to call the [Remove Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.7
  Scenario: GET rejects a missing service authentication token
    When a request is prepared with appropriate values,
      And it is submitted to call the [Get Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.8
  Scenario: POST rejects a missing service authentication token
    When a request is prepared with appropriate values,
      And it is submitted to call the [Add Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.9
  Scenario: DELETE rejects a missing service authentication token
    When a request is prepared with appropriate values,
      And it is submitted to call the [Remove Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.10
  Scenario: GET rejects another user's roles without permission
    Given a case [created by Becky for the query] created as in [F-210_Case_Creation],
      And a successful call [by Becky to assign a role to Benjamin through AAC] as in [F-210_Add_Case_User],

    When a request is prepared with appropriate values,
      And it is submitted to call the [Get Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected,
      And a call [by Benjamin to verify his assigned role through AAC] will get the expected response as in [F-210_Get_Case_User].

  @S-210.11
  Scenario: POST rejects an empty assignments list
    When a request is prepared with appropriate values,
      And it is submitted to call the [Add Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.12
  Scenario: DELETE rejects an empty assignments list
    When a request is prepared with appropriate values,
      And it is submitted to call the [Remove Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.13
  Scenario: GET rejects an invalid case ID
    When a request is prepared with appropriate values,
      And it is submitted to call the [Get Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.14
  Scenario: POST rejects an invalid case ID
    When a request is prepared with appropriate values,
      And it is submitted to call the [Add Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.15
  Scenario: DELETE rejects an invalid case ID
    When a request is prepared with appropriate values,
      And it is submitted to call the [Remove Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.16
  Scenario: GET rejects a blank user ID
    When a request is prepared with appropriate values,
      And it is submitted to call the [Get Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.17
  Scenario: POST rejects a blank user ID
    When a request is prepared with appropriate values,
      And it is submitted to call the [Add Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.18
  Scenario: DELETE rejects a blank user ID
    When a request is prepared with appropriate values,
      And it is submitted to call the [Remove Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.19
  Scenario: POST rejects a malformed case role
    When a request is prepared with appropriate values,
      And it is submitted to call the [Add Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.20
  Scenario: DELETE rejects a malformed case role
    When a request is prepared with appropriate values,
      And it is submitted to call the [Remove Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.21
  Scenario: POST rejects an unknown case
    When a request is prepared with appropriate values,
      And it is submitted to call the [Add Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.22
  Scenario: DELETE rejects an unknown case
    When a request is prepared with appropriate values,
      And it is submitted to call the [Remove Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a negative response is received,
      And the response has all the details as expected.

  @S-210.23
  Scenario: DELETE of an absent role preserves the existing assignment
    Given a case [created by Becky for the query] created as in [F-210_Case_Creation],
      And a successful call [by Becky to assign a role to Benjamin through AAC] as in [F-210_Add_Case_User],
      And a call [by Benjamin to confirm the role exists before removal] will get the expected response as in [F-210_Get_Case_User],

    When a request is prepared with appropriate values,
      And it is submitted to call the [Remove Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a positive response is received,
      And the response has all the details as expected,
      And a call [by Benjamin to verify the existing assignment is unchanged] will get the expected response as in [F-210_Verify_Unchanged_Case_User].
