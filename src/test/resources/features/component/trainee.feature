Feature: Trainee registration and access
  Trainees can register and access their own profiles, but not other profiles.

  Scenario: Register, authenticate and retrieve a profile
    Given a registered trainee
    When the trainee signs in with their generated password
    And the trainee requests their profile
    Then the response status is 200
    And the trainee profile contains the registered first name

  Scenario: Registration rejects a missing first name
    When a trainee registers with first name "" and last name "Invalid"
    Then the response status is 400
    And no new user is stored

  Scenario: Incorrect credentials cannot authenticate
    Given a registered trainee
    When the trainee signs in with an incorrect password
    Then the response status is 401

  Scenario: A trainee cannot access another profile
    Given a registered trainee
    When the trainee signs in with their generated password
    And the trainee requests another trainee's profile
    Then the response status is 403

  Scenario: Anonymous visitors cannot access profiles
    When an anonymous visitor requests a trainee profile
    Then the response status is 401
