# Module: server (`ebms-server`)

Part of the per-module docs indexed in [`architecture.md`](../architecture.md#per-module-docs). Package
names are relative to `nl.clockwork.ebms`. This module's own code lives under `server.embedded.*` and
`server.model.*`; core's `server.*` packages (inbound EbMS) are a different thing.

## Role & artifact

- Artifact `nl.clockwork.ebms.server:ebms-server`: a shaded fat jar with main class
  `server.embedded.startup.StartEmbedded` (`Multi-Release: true`). Formerly `ebms-admin`; there's no
  admin module and no Raft any more.
- The runnable host for core: embedded Jetty 12 (EE10), the CXF bus that publishes core's management
  API, the health endpoint, optional JMX, and the admin REST API with its own SQL.
- Other entry points in the same jar, run with `java -cp`:
  - `server.embedded.startup.Start`: the management API and health only, with no EbMS connector;
  - `server.embedded.db.DBMigrate`: Flyway migrate from core's scripts (`persistence.MigrationLocation`);
  - `server.embedded.db.DBClean`: delete CPAs or messages by retention (`-cmd cpa|messages`);
  - `server.embedded.db.DBExecute`: run a SQL script file (`-file`) against the configured database
    (only without a JDBC password);
  - `server.embedded.admin.RealmFileMigrator`: maintain `realm.properties` (migrate plaintext entries
    to BCrypt, add or update users).

## Dependency position

- Depends on `core` (compile), so core and all its dependencies end up in the fat jar.
- Declares the H2 driver (`com.h2database:h2`) with `runtime` scope, so it's bundled and the jar runs on
  its own. For another database, add its driver and Flyway module to the classpath (see
  [core.md](core.md#databases)).
- Adds the hosting stack core doesn't have: Jetty (server, servlet, security, JMX), the CXF Jetty
  transport, logging feature, CORS and OpenAPI, the Jackson JAX-RS provider, Swagger UI webjar, jline
  (interactive prompts), log4j2 and the LMAX disruptor (async logging).
- Depended on by `e2e` only, as a build-order `type=pom` dependency.

## Interfaces & ownership

- **Jetty connectors** (one `Server`, separated by virtual host name):

  | Connector |           Port (default)            |                                          Serves                                          |
  |-----------|-------------------------------------|------------------------------------------------------------------------------------------|
  | `web`     | `api.port` (8080, or 8443 with SSL) | `CXFServlet` at `<api.path>service/*` when `api.soap.enabled` (default `true`)           |
  | `health`  | `api.health.port` (8008)            | core's `HealthServlet` at `/health`, when `api.health.enabled`                           |
  | `ebms`    | `ebms.port` (8888)                  | core's `EbMSServlet` at `ebms.path`, unless `ebms.server.disabled`; `StartEmbedded` only |
  | JMX (RMI) | `api.jmx.port` (1999)               | Jetty MBeans, when `api.jmx.enabled`                                                     |

- **Management API** (`server.embedded.web.EmbeddedWebConfig`, one `SpringBus`):

  - SOAP endpoints `/cpa`, `/urlMapping`, `/certificateMapping`, `/ebms` and `/ebmsMTOM` (MTOM
    enabled), namespaces `http://www.ordina.nl/{cpa,cpa/urlMapping,cpa/certificateMapping,ebms}/2.18`;
  - REST servers under `/rest/v19`: `/cpas`, `/urlMappings`, `/certificateMappings`, `/ebms` (core's
    controllers) and `/admin` (this module's `server.embedded.admin.AdminRestController`).
  - The controller classes and their DTOs belong to core; this module only publishes them, with an
    OpenAPI feature, CORS (`ebms.cors.allowOrigins`) and core's `api.EbMSExceptionMapper`.
- **Admin API and its own SQL:** `server.embedded.dao.EbMSDAOImpl` (bean `ebMSAdminDAO` from
  `AdminDAOConfig`) reads core's tables directly with a `JdbcTemplate`: CPA lists, message search,
  traffic counts, CSV export and attachment download. Its read models are `server.model.core.*` and
  `server.model.embedded.web.*`. It owns no tables; any schema change in core's migrations must be
  checked against this SQL.
- **Extension SPI:** `server.embedded.web.ExtensionProvider` (ServiceLoader). Its configuration classes
  are registered next to the component scan. There are no implementations in this repo.

## Internals & flow

1. `StartEmbedded.main` forces `deliveryTaskHandler.start=false` when `ebms.client.disabled=true`.
2. `Start.init()` copies `-Dapi.configDir` into `ebms.configDir`, the directory the property files are
   read from.
3. When any HTTP endpoint is enabled, it creates an `AnnotationConfigWebApplicationContext`:
   `context.scan("nl.clockwork.ebms")`, then the `ExtensionProvider` configuration classes. The context is
   started by a `ContextLoaderListener` shared by the `web` and `ebms` handlers.
4. Otherwise (headless, no SOAP, no health, EbMS server disabled) it runs a plain
   `AnnotationConfigApplicationContext` from `server.embedded.config.EmbeddedAppConfig`. That's a
   delivery-only worker.
5. The `web` handler adds the servlet filters from core (header echo, MDC, audit, rate limits, request
   body cap `api.server.maxRequestBytes`), then authentication:
   - basic auth from `realm.properties` (created interactively with BCrypt hashes when it's missing), or
   - client-certificate filters when `api.ssl.clientAuthentication` is on.

   It refuses to start an unauthenticated API on a non-loopback `api.host` unless
   `api.allowUnauthenticated=true`.

6. The `ebms` handler gets the same filter family, configured from the `ebms.*`/`https.*`/`logging.mdc.*`
   properties, and TLS from `keystore.*`/`truststore.*` when `ebms.ssl=true`.

## Spring configuration & properties

- **Config classes:**
  - `server.embedded.config.EmbeddedAppConfig`: the explicit import list of core's configs (see
    [core.md](core.md#spring-configuration--properties)) plus `AdminDAOConfig` and `EmbeddedWebConfig`.
    Its static `PROPERTY_SOURCE` is the merged property view `StartEmbedded` uses before Spring
    starts.
  - `server.embedded.config.DBConfig`: persistence only, for the `DBClean`/`DBExecute` tools.
  - `server.embedded.web.EmbeddedWebConfig`, `server.embedded.dao.AdminDAOConfig`.
- **Property sources**, lowest precedence first: `classpath:nl/clockwork/ebms/default.properties`
  (core), `classpath:nl/clockwork/ebms/server/default.properties`, then
  `${ebms.configDir}ebms-server.advanced.properties` and `${ebms.configDir}ebms-server.properties`.
  `EbMSPropertySourcesPlaceholderConfigurer.getProperties()` lets environment variables (`.` → `_`
  first) and JVM system properties override file values.
- **Prefixes owned here:**
  - `api.*`: the management connector, TLS, authentication, health, JMX, rate limits and logging
    filters;
  - `ebms.{host,port,path,ssl,verifyHostnames,connectionLimit,queriesPerSecond,userQueriesPerSecond,echoHeaderNames}`,
    `ebms.server.disabled`, `ebms.client.disabled`, `ebms.cors.allowOrigins`;
  - `keystore.*` (the EbMS connector's TLS key), `https.requireClientAuthentication`,
    `https.clientCertificateHeader`, `logging.mdc.{audit,headerNames}`.
- **Coupling and quirks:**
  - **`api.*` only works as JVM system properties.** `Start` reads them through
    `SystemInterface.getProperty` (`System.getProperty`), before any property file is loaded. The
    `api.*` entries in `server/default.properties` and `ebms-server.properties` don't configure the
    connectors. The EbMS connector's `ebms.*`/`https.*`/`keystore.*` settings, by contrast, are read from
    the merged files.
  - The server has no data source of its own: the admin DAO, `DBClean` and `DBExecute` all use core's
    `persistence.DataSourceConfig` (through `EmbeddedAppConfig` or `DBConfig`).
  - The default database is the embedded H2 file `./h2/h2.mv.db` (`jdbc:h2:file:./h2/h2`), relative to the
    working directory. One JVM at a time can open it: **stop the server before running `DBClean` or
    `DBExecute` on H2**, or they fail with "Database may be already in use". Other databases don't have
    this limit.
  - `database.start=true` is no longer supported: there's no H2 TCP server, and startup fails with
    `No bean named 'databaseServer' available`.
  - `server.embedded.config.EbMSKeyStore` is a separate loader for Jetty's TLS stores, not core's
    `common.security.EbMSKeyStore`.
  - Two SQL locations: core's DAOs and the admin `EbMSDAOImpl` (with its own `WithMessageFilter`).

