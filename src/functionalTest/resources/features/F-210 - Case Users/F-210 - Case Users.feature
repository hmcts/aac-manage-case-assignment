@F-210 @CCD-4721
Feature: F-210: (Happy Path) Manage case-assigned users and roles through AAC

  # The @F-210 After hook cleans roles on fresh cases, including when a scenario fails.

  Background:
    Given an appropriate test context as detailed in the test data source
      And a user [the invoking user of the case-user request],
      And a user [the assignee of the case-user roles],

  @S-210.1
  Scenario: Add a case-user role through AAC
    Given a case [created by Becky for the assignment] created as in [F-210_Case_Creation],

    When a request is prepared with appropriate values,
      And it is submitted to call the [Add Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a positive response is received,
      And the response has all the details as expected,
      And a call [by Benjamin to verify his assigned role through AAC] will get the expected response as in [F-210_Get_Case_User].

  @S-210.2
  Scenario: Get the invoking user's assigned case role through AAC
    Given a case [created by Becky for the query] created as in [F-210_Case_Creation],
      And a successful call [by Becky to assign a role to Benjamin through AAC] as in [F-210_Add_Case_User],

    When a request is prepared with appropriate values,
      And it is submitted to call the [Get Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a positive response is received,
      And the response has all the details as expected.

  @S-210.3
  Scenario: Remove a case-user role through AAC
    Given a case [created by Becky for the removal] created as in [F-210_Case_Creation],
      And a successful call [by Becky to assign a role to Benjamin through AAC] as in [F-210_Add_Case_User],
      And a call [by Benjamin to confirm the role exists before removal] will get the expected response as in [F-210_Get_Case_User],

    When a request is prepared with appropriate values,
      And it is submitted to call the [Remove Case-Assigned Users and Roles] operation of [Manage Case Assignment Microservice],

    Then a positive response is received,
      And the response has all the details as expected,
      And a call [by Benjamin to verify his role was removed through AAC] will get the expected response as in [F-210_Verify_No_Case_User].
