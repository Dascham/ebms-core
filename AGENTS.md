# ebms-core — agent notes

## Build / test

- Run everything (unit tests, integration tests and the e2e test; what CI runs): `mvn -B -T 1C clean verify -De2e` (GitHub Actions, JDK 21 Temurin, Maven 3.10). Needs Docker. Without `-De2e` the same command skips only the e2e test.
- The OWASP dependency-check is skipped by default: the root POM sets `dependency-check.skip=true`, so no build command needs `-Ddependency-check.skip=true`. To scan, pass `-Ddependency-check.skip=false` (for example `mvn -B dependency-check:aggregate -Ddependency-check.skip=false -Dnvd.api.key=...`).
- Fast unit-test loop: `mvn -o -B -pl core test -Dtest=SomeTest -Dsurefire.failIfNoSpecifiedTests=false -Dlicense.skip=true -Dcheckstyle.skip=true -Denforcer.skip=true`.
- Integration tests (`*IT`) run under failsafe via `verify`, same skips plus `-Dfailsafe.failIfNoSpecifiedTests=false`.
- GOTCHA: stale `target/` classes cause spurious `VerifyError`/`ClassFormatError` ("Invalid method Code length 0") in Lombok `@Builder` classes — always `clean` the module (or use `clean verify`) before trusting such failures; it is a build artifact issue, not a code issue.
- Java sources are formatted with google-java-format, AOSP style (**4 spaces**, 100 columns), via Spotless. `verify` runs `spotless:check` and fails on violations (Java, POM, markdown, JSON/YAML, properties); run `mvn spotless:apply` to fix. `.editorconfig` mirrors these rules for editors; change both together. The bulk reformat commit is listed in `.git-blame-ignore-revs` (`git config blame.ignoreRevsFile .git-blame-ignore-revs`).
- Checkstyle (`resources/reporting/checkstyle.xml`) runs `checkstyle:check` in `verify` on main and test sources and fails on errors. It covers naming, imports, modifiers and bug prevention only; never add layout rules, Spotless owns those. `ConstantName` and `RedundantModifier` are warnings (site report only) until the existing violations are fixed. The checked-in JAXB packages (`org.oasis_open`, `org.w3`, `org.xmlsoap`) are excluded.
- JaCoCo coverage (root POM, every module, written by `verify` at `post-integration-test`): unit tests `target/jacoco.exec` → `target/site/jacoco/`, integration tests `target/jacoco-it.exec` → `target/site/jacoco-it/`, both merged `target/jacoco-merged.exec` → `target/site/jacoco-merged/` (HTML, XML, CSV). A view with no tests (e.g. server has no `*IT`) writes no files.
- Site reports: `mvn -B site` (also runs the unit tests); output in `target/site` per module.
- `core/logs/`, `server/logs/` are log4j runtime output (gitignored); delete after test runs if created.

## Architecture

- Read `docs/architecture.md` before refactoring architecture, persistence, SOAP/transport or extension APIs. It covers the package map, coupling hotspots, frozen extension API surface and extraction order.
- Per-module docs (role, reactor position, interfaces, flow, Spring config and property prefixes) live in `docs/modules/`, indexed in `docs/architecture.md` ("Per-module docs"). Update the module's doc when you change its boundaries, wiring or properties.
- `ArchitectureTest` (core) freezes today's layering violations in `core/src/test/resources/archunit_store` and fails on new ones. Never refreeze (`-Darchunit.freeze.refreeze=true`) to make a refactor pass unless the user explicitly accepts the new dependency. When a refactor removes violations, commit the shrunken store. A *failing* run also deletes stored lines it couldn't match: restore the store from git (`git checkout -- core/src/test/resources/archunit_store`) before retrying.

## POM conventions

- All dependency versions live in the root `pom.xml` (`<dependencyManagement>`, shared families via `*.version` properties); child POMs declare dependencies without `<version>`.
- `maven-shade-plugin` is configured once in the root `pluginManagement`; `ebms-server`, the only shaded module, overrides `artifactSet` with `combine.self="override"` and appends its main-class transformer.
- Spotless `sortPom` checks POM order in `verify`: keep POMs in its order, or run `mvn spotless:apply`.

## High availability (Gen3: ShedLock)

- JGroups/Raft and Atomikos JTA were removed; delivery-task single-writer is a ShedLock 7.10.1 JDBC gate: `DAODeliveryTaskExecutor` (core, `client.delivery.handler`) acquires lock `ebms-delivery-task-executor` each poll cycle via `JdbcLockProvider`.
- Lease semantics: `lockAtMostForMillis` (default 300s) must be > `taskAwaitTimeoutMillis` (default 60s), enforced in the constructor; the lease is renewed with `SimpleLock.extend()` before each awaited future; on lost lease the worker cancels remaining futures and never calls `unlock()` (JDBC unlock has no owner check).
- `shedlock` table: columns `name/lock_until/locked_at/locked_by`; created by the Flyway migrations in `core/src/main/resources/db/migration/<vendor>/{default,strict}/`.
- Two-node behavioural tests: `ShedLockDeliveryGateIT` (H2, real JdbcLockProvider); unit-level: `DAODeliveryTaskExecutorTest` with `TestableSimpleLock`.
- Lease timing tests: don't rely on a wall-clock window (setup plus sleep can overshoot a short lease under load); insert a long lease and expire it with an explicit `update shedlock set lock_until`.

## Database migrations

- Flyway scripts live in core under `core/src/main/resources/db/migration/<vendor>/{default,strict}/` (vendors: db2, h2, hsqldb, mariadb, mssql, oracle, postgres); `persistence.MigrationLocation` picks the vendor from the JDBC URL, and a configured `ebms.jdbc.migrationBasePath` overrides it.
- Never edit or rename an existing script: Flyway validates applied scripts by relative name and checksum. Add a new versioned script per vendor instead.
- There are no database plugins. The server jar bundles the H2 driver (`runtime` scope) and defaults to `jdbc:h2:file:./h2/h2`; core defaults to in-memory H2, and the e2e test uses that too. For other databases, put the JDBC driver and the `flyway-database-*` module on the classpath (see "Databases" in `docs/modules/core.md`). Per-vendor migration ITs live in core (`persistence.migration`, see `docs/migration-tests.md`).
- H2 limitation: stop the server before running `DBClean`/`DBExecute` on H2 (the file is locked while it runs; do not use `AUTO_SERVER=TRUE`).

## Naming

- `ebms-admin` no longer exists: it is `ebms-server` (module `server/`, mainClass `nl.clockwork.ebms.server.embedded.startup.StartEmbedded`). Do not reintroduce admin/raft references.

## End-to-end test

- Module `e2e/` (`ebms-e2e`, Testcontainers + JUnit 5) is the end-to-end test. `TwoAdapterMessagingIT` runs the packaged `ebms-server` jar (in-memory H2) in an `eclipse-temurin` container and the released `eluinstra/ebms-adapter-bin:2.20.4` peer (`-De2e.peerImage=...` to change) on one Docker network with mapped ports, then checks health, CPA and URL mappings, ping both ways, sendMessage both ways and sendMessageMTOM via the REST APIs. Needs Docker. Green = 9 tests passed.
- Skipped unless `-De2e`. The full build `mvn -B -T 1C clean verify -De2e` runs it last (what CI does). On its own: `mvn -B verify -De2e -pl e2e -am` (add `-Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=TwoAdapterMessagingIT -Dfailsafe.failIfNoSpecifiedTests=false` to skip the upstream tests), or `mvn -B -pl e2e verify -De2e` after an `install`.
- The module never installs, deploys, flattens or packages anything. Its dependency on `ebms-server` is `type=pom` with all transitives excluded, for reactor order only; `maven-dependency-plugin` copies the jar to `e2e/target/e2e-artifacts` at `pre-integration-test`.
- Container output (both adapters) goes to `e2e/target/failsafe-reports/*-output.txt`.

