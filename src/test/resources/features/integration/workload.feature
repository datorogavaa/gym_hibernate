Feature: Training workload integration
  Training changes are sent to the workload service and can be retrieved through the CRM.

  Scenario: A new training increases the trainer's monthly workload
    Given a trainee and trainer exist
    When a 60 minute training is created
    Then the training is stored
    And the trainer's monthly workload is 60 minutes

  Scenario: A rejected training does not change the workload
    Given a trainee and trainer exist
    And a 60 minute training is created
    When a training is requested for a nonexistent trainee
    Then no training is recorded for the missing trainee
    And the trainer's monthly workload is 60 minutes

  Scenario: Workload updates require trusted service credentials
    When the workload service is contacted without service credentials
    Then workload updates require trusted service credentials
