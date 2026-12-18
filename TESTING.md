# BDD tests

Run the component scenarios with `mvnw.cmd test` (or `./mvnw test` on Unix).
They exercise trainee and trainer profiles, training records, and workload-client
success, Resilience4j circuit-breaker protection, and fallback behavior through the
CRM API, security, and OpenFeign layers against an isolated H2 database. Downstream
workload HTTP transport is stubbed via `feign.Client` and the JMS notification
publisher is mocked.

The microservice scenarios start isolated MongoDB, ActiveMQ, Eureka and the
MongoDB-backed trainer workload service using Testcontainers. They start the CRM
on a random local port, authenticate through its login endpoint, and exercise
HTTP, service discovery, Feign, the circuit breaker and asynchronous JMS delivery.
No service needs to be started manually. Run just the integration scenarios with:

```
mvnw.cmd -Dtest=WorkloadIntegrationIT test
```

The `microservice-integration` Maven profile also runs them during `verify`,
after the normal unit and component tests.

The suite requires a local Docker daemon and network access to Docker Hub, Maven
Central and GitHub. It builds discovery from this repository and the workload
service from the pinned `nosql` revision `63a472607d316c4b7cf01daa17c1c6f1aa211b52`.
The first run downloads and builds images; containers and their data are removed
after the suite.
