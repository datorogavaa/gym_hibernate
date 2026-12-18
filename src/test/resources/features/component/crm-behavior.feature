Feature: CRM profiles, trainings and workload
  Trainees and trainers manage profiles, and the CRM records training and retrieves workload information.

  Scenario: Register, authenticate and retrieve a profile
    Given a registered trainee
    When the trainee signs in with their generated password
    And the trainee requests their profile
    Then the trainee can view their profile
    And the trainee profile contains the registered first name

  Scenario: Registration rejects a missing first name
    When a trainee registers with first name "" and last name "Invalid"
    Then trainee registration is declined
    And no new user is stored

  Scenario: Incorrect credentials cannot authenticate
    Given a registered trainee
    When the trainee signs in with an incorrect password
    Then sign-in is declined

  Scenario: A trainee cannot access another profile
    Given a registered trainee
    When the trainee signs in with their generated password
    And the trainee requests another trainee's profile
    Then access to the profile is denied

  Scenario: Anonymous visitors cannot access profiles
    When an anonymous visitor requests a trainee profile
    Then sign-in is required before viewing a profile

  Scenario: A trainer views and updates their own profile
    Given a training specialization exists
    When a trainer registers
    And the trainer signs in with their generated password
    And the trainer updates their profile name to "Jordan" "Coach"
    And the trainer requests their profile
    Then the trainer can view their profile
    And the trainer profile reflects the name "Jordan" "Coach"
    And the trainer profile shows their specialization

  Scenario: A recorded training appears in trainee and trainer histories
    Given a trainee and trainer with a training specialization exist
    When an administrator records a 60 minute training
    And the trainer signs in with their generated password
    Then the training appears in the trainee's history
    And the training appears in the trainer's schedule
    And the workload service is notified about the training

  Scenario: The CRM retrieves a trainer's monthly workload
    Given a trainer exists
    When the CRM requests the trainer's monthly workload
    Then the trainer's monthly workload is 60 minutes
    And the CRM authenticated its request to the workload service

  Scenario: The CRM retrieves a trainer's workload summary
    Given a trainer exists
    When the CRM requests the trainer's workload summary
    Then the workload summary belongs to that trainer
    And the CRM authenticated its request to the workload service

  Scenario: Workload summary is unavailable when the workload service is down
    Given a trainer exists
    And the workload service is unavailable
    When the CRM requests the trainer's workload summary
    Then the workload details are temporarily unavailable

  Scenario: Monthly workload is unavailable when the workload service is down
    Given a trainer exists
    And the workload service is unavailable
    When the CRM requests the trainer's monthly workload
    Then the workload details are temporarily unavailable

  Scenario: Repeated workload failures trigger circuit-breaker protection
    Given a trainer exists
    And the workload service is unavailable
    When the CRM repeatedly requests the trainer's workload summary
    Then the workload details are temporarily unavailable
    And subsequent workload requests are short-circuited without contacting the workload service
