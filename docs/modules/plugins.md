# Plugins (`plugin/*`)

Part of the per-module docs indexed in [`architecture.md`](../architecture.md#per-module-docs). Package
names are relative to `nl.clockwork.ebms`. H2 is the only plugin module left; the messaging, cache and
other database plugins were removed.

## Role & artifact

|     Module     |         Artifact (`groupId:artifactId`)         |                                           Provides                                            |
|----------------|-------------------------------------------------|-----------------------------------------------------------------------------------------------|
| `plugin/db/h2` | `nl.clockwork.ebms.plugin.db:ebms-h2-db-plugin` | H2 driver, default `ebms.jdbc.*`, optional H2 TCP server; kept until `e2e` no longer needs it |

- It is a shaded jar, dropped onto the server's classpath at runtime. It isn't bundled in the server
  jar (`ebms-h2-db-plugin` is only a `provided` dependency of the server).
- The module overrides only `artifactSet`/`filters` of the shade configuration in the root
  `pluginManagement` (`combine.self="override"`). What a plugin jar bundles and what it leaves to the
  host is decided there.

## Dependency position

- The H2 plugin depends on `common` (the SPI) and Spring, both `provided`. It needs nothing from `core`.
- Nothing in the reactor depends on it, except the build-order links from `server` (H2,
  `provided`) and `e2e` (H2, `type=pom`).
- It bundles the H2 driver.

## Interfaces & ownership

### The plugin contract

1. Subclass `PluginProvider` (from `common`) and return one Spring `@Configuration` class from
   `getSpringConfigurationClass()`.
2. Register the subclass in `META-INF/services/nl.clockwork.ebms.PluginProvider`. The shade
   `ServicesResourceTransformer` merges these files when jars are combined.
3. The configuration class brings its own defaults through
   `@PropertySource("classpath:nl/clockwork/ebms/plugin/<kind>/<name>/default.properties")`. User files
   (`ebms-server.properties`) take precedence.
4. Every bean that competes with a core default must be guarded by the same `@Conditional` property
   core uses, so exactly one implementation is active. A plugin jar on the classpath registers its
   configuration but changes nothing until its type is selected.

| Kind  |                       Selector (core)                       |                                      Core interface the plugin implements                                       |
|-------|-------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------|
| cache | `cache.type` = `PLUGIN`                                     | No in-repo plugin. Spring `CacheManager` for the caches `CPA`, `CPAManager`, `URLMapping`, `CertificateMapping` |
| db    | none: picked by `ebms.jdbc.driverClassName`/`ebms.jdbc.url` | none: driver and Flyway database support only                                                                   |

- **Ownership:** no plugin owns database tables or migrations; since step 4c all DDL lives in core.

## Internals & flow

### Database: H2 (`plugin.db.h2`)

- `H2Config` brings `@PropertySource` defaults (`ebms.jdbc.*`) and registers `databaseServer` when
  `database.start=true`. That starts an H2 TCP server in `database.dir` on the port from
  `ebms.jdbc.url` (localhost only). Core's data source `@DependsOn` that bean.
- There's no SQL in it, and H2 needs no extra Flyway module.
- It stays until `e2e` no longer needs it. Dropping it means finding a new home for the server starter.

### Other databases (no plugin)

Core holds the migrations for every vendor and picks them from `ebms.jdbc.url`. Put the JDBC driver and
the Flyway module on the classpath and set `ebms.jdbc.{driverClassName,url,username,password}`; there are
no vendor defaults any more.

| Database |                 Driver                 |               Flyway module               |
|----------|----------------------------------------|-------------------------------------------|
| DB2      | `com.ibm.db2:jcc`                      | `org.flywaydb:flyway-database-db2`        |
| HSQLDB   | `org.hsqldb:hsqldb`                    | `org.flywaydb:flyway-database-hsqldb`     |
| MariaDB  | `org.mariadb.jdbc:mariadb-java-client` | `org.flywaydb:flyway-mysql`               |
| MSSQL    | `com.microsoft.sqlserver:mssql-jdbc`   | `org.flywaydb:flyway-sqlserver`           |
| Oracle   | `com.oracle.database.jdbc:ojdbc11`     | `org.flywaydb:flyway-database-oracle`     |
| Postgres | `org.postgresql:postgresql`            | `org.flywaydb:flyway-database-postgresql` |

## Spring configuration & properties

| Plugin | Entry configuration |                    Prefixes                     |
|--------|---------------------|-------------------------------------------------|
| H2     | `H2Config`          | `ebms.jdbc.*`, `database.start`, `database.dir` |

- **Coupling and quirks:**
  - The selector enums `DeliveryManagerType`, `DeliveryTaskHandlerType` and `EventListenerType` live in
    core and list only core's own implementations. A new messaging plugin type needs a core change.

