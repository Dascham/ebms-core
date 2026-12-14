# Flyway migration integration tests

The migration scripts live in ebms-core under `core/src/main/resources/db/migration/<flavour>/<variant>/`
(moved there from the former database plugin modules in architecture step 4c). Each flavour has a
`*FlywayMigrationIT.java` integration test in `core/src/test/java/nl/clockwork/ebms/persistence/migration/`.
The tests apply that flavour's scripts against a real database and assert that `flyway.migrate()`
succeeds and applies at least one migration.

At runtime `persistence.MigrationLocation` picks `classpath:/db/migration/<flavour>/{default,strict}/`
from the JDBC URL. A configured `ebms.jdbc.migrationBasePath` overrides that as before
(`<basePath>default/` or `<basePath>strict/`). `MigrationRelocationTest` shows that a schema history
written from another location still validates, because Flyway records relative script names and
checksums, not locations.

For container-backed flavours the test starts the database on demand via
Testcontainers, using the `jdbc:tc:` JDBC URL scheme where possible.

## Running

```sh
# A single flavour (recommended during development)
mvn -pl core -am verify -Dit.test=PostgresFlywayMigrationIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false
# likewise MariaDbFlywayMigrationIT, MsSqlServerFlywayMigrationIT, OracleFlywayMigrationIT,
# H2FlywayMigrationIT, HsqldbFlywayMigrationIT, Db2FlywayMigrationIT

# Everything (DB2 only runs on amd64 hosts, see below)
mvn -B verify
```

The ITs are picked up by the Maven Failsafe plugin (`*IT.java` pattern) and bound
to the `integration-test` / `verify` phases.

## Database images

| flavour  |                                             image / engine                                             |                                  URL                                  |
|----------|--------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------|
| postgres | `postgres:16-alpine`                                                                                   | `jdbc:tc:postgresql:16-alpine:///ebms`                                |
| mariadb  | `mariadb:11`                                                                                           | `jdbc:tc:mariadb:11:///ebms`                                          |
| mssql    | `mcr.microsoft.com/mssql/server:latest` (amd64) <br> `mcr.microsoft.com/azure-sql-edge:latest` (arm64) | typed `MSSQLServerContainer`, gated per architecture                  |
| oracle   | `container-registry.oracle.com/database/free:latest`                                                   | typed `OracleContainer` (official Oracle 23ai Free image, multi-arch) |
| db2      | `icr.io/db2_community/db2:11.5.0.0a`                                                                   | `jdbc:tc:db2:11.5.0.0a:///test` (amd64 only)                          |
| h2       | embedded                                                                                               | `jdbc:h2:mem:ebms;DB_CLOSE_DELAY=-1;MODE=LEGACY`                      |
| hsqldb   | embedded                                                                                               | `jdbc:hsqldb:mem:ebms;hsqldb.tx=mvcc`                                 |

### MSSQL

Two MSSQL ITs live side-by-side and are mutually exclusive per host
architecture:

- `MsSqlServerFlywayMigrationIT` runs the official `mcr.microsoft.com/mssql/server:latest`
  image; gated to `os.arch` matching `amd64|x86_64`.
- `MsSqlFlywayMigrationIT` runs the multi-arch `mcr.microsoft.com/azure-sql-edge:latest`
  image (substituted via `DockerImageName.asCompatibleSubstituteFor("mcr.microsoft.com/mssql/server")`);
  gated to `os.arch` matching `aarch64|arm64` because Microsoft does not publish
  an arm64 build of `mssql/server`.

### Oracle

Uses the official `container-registry.oracle.com/database/free` image (multi-arch,
linux/amd64 + linux/arm64), as documented in
[oracle/docker-images SingleInstance](https://github.com/oracle/docker-images/blob/main/OracleDatabase/SingleInstance/README.md).
This image is a prebuilt database (datafiles ship in `/opt/oracle/oradata/FREE/`),
so the conventional `/opt/oracle/scripts/setup/` hook is not executed at start-up.
The IT therefore connects once as `system` (using `ORACLE_PWD`) to provision a
dedicated `ebms` application user, and then runs Flyway as that user.

### DB2

The DB2 image is amd64-only (~3 GB) and would otherwise run under QEMU emulation
on arm64 (several minutes to start). The IT is therefore gated on the host CPU
architecture (`@EnabledIfSystemProperty(named = "os.arch", matches = "amd64|x86_64")`)
and automatically skipped on non-amd64 hosts:

```sh
# Runs on amd64, skipped on arm64
mvn -pl core -am verify -Dit.test=Db2FlywayMigrationIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false
```

To force a run on arm64 (slow, requires QEMU registered for amd64):

```sh
docker run --privileged --rm tonistiigi/binfmt --install all
mvn -pl core -am verify -Dit.test=Db2FlywayMigrationIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dos.arch=amd64
```

