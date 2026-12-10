@F-210
Feature: F-210: Prepare Notice Of Change

  @S-210.1
  Scenario: A caseworker prepares a notice of change for a represented party
    Given an appropriate test context as detailed in the test data source,
    And a user [system user - with caseworker-caa IdAM role],
    When a request is prepared with appropriate values,
    And the request [contains a case with a represented applicant and an unrepresented respondent],
    And it is submitted to call the [PrepareNoticeOfChange] operation of [Manage Case Assignment Microservice],
    Then a positive response is received,
    And the response has all the details as expected,
    And the response [sets the applicant solicitor as the only selectable role and adds a request timestamp].

  @S-210.2
  Scenario: An ongoing notice of change prevents a caseworker from preparing another
    Given an appropriate test context as detailed in the test data source,
    And a user [system user - with caseworker-caa IdAM role],
    When a request is prepared with appropriate values,
    And the request [contains an existing case role selection for the notice of change],
    And it is submitted to call the [PrepareNoticeOfChange] operation of [Manage Case Assignment Microservice],
    Then a negative response is received,
    And the response has all the details as expected.
