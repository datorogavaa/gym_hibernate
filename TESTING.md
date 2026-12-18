# BDD tests

Run the component scenarios with `mvnw.cmd test` (or `./mvnw test` on Unix).
They exercise trainee and trainer profiles, training records, and workload-client
success, Resilience4j circuit-breaker protection, and fallback behavior through the
CRM API, security, and OpenFeign layers against an isolated H2 database. Downstream
workload HTTP transport is stubbed via `feign.Client` and the JMS notification
publisher is mocked.

The microservice scenarios use the real CRM Feign client and a running trainer
workload service, not a mock. Start the workload service separately with the
same service JWT secret as the CRM, then run:

```
mvnw.cmd verify -Pmicroservice-integration -Dbdd.workload.url=http://localhost:8081
```

Set `WORKLOAD_JWT_SECRET` to the shared Base64-encoded secret if the workload
service does not use its default. The integration suite disables discovery and
the circuit-breaker fallback so connection and downstream errors fail the test.
It creates uniquely named workload records and reverses training durations on
cleanup; the workload service may retain zero-duration records. Use a disposable
workload instance. The workload service is not currently present in this working
tree and must be obtained and started separately.

The previously pinned workload-service revision (`3284d2f`) exposes workload
reads at `/api/trainers/{username}/workloads` and
`/api/trainers/{username}/workloads/{year}/{month}`, whereas the CRM requests
`/api/trainers/workloads/{username}` and `/api/trainers/workloads/{username}/months`.
The integration scenarios expose this incompatibility; use a service revision
that implements the CRM's current API when checking the successful path.
