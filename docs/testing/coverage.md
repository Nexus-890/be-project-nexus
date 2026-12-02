# Test coverage with JaCoCo

`lib/pom.xml` (`nexus-parent`) runs the JaCoCo agent for every module that uses it
as parent. Surefire unit tests and Failsafe `*IT` tests write to the same
`target/jacoco.exec`, and the `verify` phase turns it into a report.

Install the parent once, then run any service:

```powershell
cd lib
.\mvnw.cmd install
cd ..\commerce-service
.\mvnw.cmd verify
```

| Output | Path |
|---|---|
| Coverage report | `target/site/jacoco/index.html` (also `jacoco.xml`, `jacoco.csv`) |
| Unit test results | `target/surefire-reports/` |
| Integration test results (`*IT`) | `target/failsafe-reports/` |

`mvnw test` stops before `verify`, so it records `jacoco.exec` without writing
the HTML report. There is no coverage threshold yet; the report only measures.

Testcontainers tests need Docker running. `infra/receipt-completion-acceptance`
compiles against plain service jars; install those first as its README describes.
