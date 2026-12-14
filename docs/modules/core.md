# Module: core (`ebms-core`)

Part of the per-module docs indexed in [`architecture.md`](../architecture.md#per-module-docs). Package
names are relative to `nl.clockwork.ebms`. In core, `client.*` means **outbound** EbMS and `server.*`
means **inbound** EbMS. The package map, layering rules, coupling hotspots and refactor steps are in
`architecture.md` and aren't repeated here.

## Role & artifact

- Artifact `nl.clockwork.ebms:ebms-core`, a plain library jar (`core/`). It has no `main`; the server
  module hosts it.
- The whole EbMS 2.0 adapter: inbound and outbound message processing, the wire codec and crypto, the
  management API controllers, JDBC persistence, the Flyway migrations for all seven vendors and the
  ShedLock delivery gate.
- Besides hand-written code it generates JAXB classes (`org.oasis_open`, `org.xmlsoap`, `org.w3`) from
  the XSDs under `src/main/resources/nl/clockwork/ebms/xsd`.

## Dependency position

- Depends on nothing else in the reactor. Its `common.*` packages are the shared kernel, not a module.
- Depended on by `server` (compile) only.
- Notable compile dependencies: CXF `cxf-rt-frontend-jaxws`/`-jaxrs` (the management API and the
  `CachedOutputStream` buffer only, never the EbMS wire path), Santuario `xmlsec`, mime4j, Spring JDBC,
  HikariCP, Flyway core, ShedLock and MapStruct.
- JDBC drivers and the vendor `flyway-database-*` modules are **test** scope only. At runtime they come
  from the host's classpath, see [Databases](#databases).

## Interfaces & ownership

- **EbMS wire protocol (inbound):** `server.endpoint.servlet.EbMSServlet` resolves
  `server.endpoint.http.EbMSHttpHandler` from the Spring web context. Core provides the servlet and its
  filters (`server.endpoint.servlet.filters.*`: rate limiting, MDC, client certificates, request size,
  `HealthServlet`); the server module mounts them on Jetty.
- **EbMS wire protocol (outbound):** `client.transport.http.EbMSHttpClient` on the JDK `java.net.http`
  client, created per client-certificate alias by `EbMSHttpClientFactory`.
- **Management API:** `api.{ebms,cpa,url,certificate}` hold the JAX-WS controllers (`*.soap.*`) and the
  JAX-RS controllers (`*.rest.*RestController`). Core only defines them; the server module publishes
  them on its CXF bus. `api.ebms.model` is the public JAXB/JSON contract.
- **Database schema:** core owns every table, including `shedlock`. Migrations live in
  `src/main/resources/db/migration/<vendor>/{default,strict}/`, and `persistence.MigrationLocation`
  picks the vendor from the JDBC URL. Never edit an applied script; add a new one per vendor.
- **Databases:** see [Databases](#databases) for drivers and defaults.
- **Engine-owned ports** (implemented in `persistence` or the wire adapter): `common.transaction.UnitOfWork`,
  `client.client.EbMSClientFactory`, `common.cpa.url.URLMappingRepository`,
  `common.cpa.ClientCertificateAliases`, `common.model.AttachmentBuffer` and the DAO interfaces
  `common.dao.EbMSDAO`, `client.delivery.EbMSDAO`, `client.delivery.task.DeliveryTaskDAO`,
  `common.event.MessageEventDAO`.
- **Extension points** (no implementations outside core in this repo):
  `client.client.DeliveryManager`, `client.client.DeliveryTaskDispatcher`,
  `common.event.MessageEventListener` and the `DeliveryTaskHandler` they drive. Their full compile-time
  surface is listed under "Extension API surface" in `architecture.md`.

## Internals & flow

- **Inbound:** `EbMSServlet` → `EbMSHttpHandler` (parses MIME/SOAP with `common.message`) →
  `server.message.processor.EbMSMessageRouter` → `message.EbMSMessageProcessor` (validators in
  `server.security.certificate`, decryption and signature checks in `common.security`) or the
  acknowledgment, error, duplicate, status and pong processors. Each persisting step runs in one
  `UnitOfWork` spanning the message, delivery task and event DAOs.
- **Outbound:**
  1. The management API (`api.ebms.rest.EbMSControllerHandler`, shared by the SOAP and REST
     controllers) builds the message with `common.message.EbMSMessageFactory`, stores it and inserts a
     delivery task through `client.client.DeliveryTaskManager` (`client.delivery.task.DAODeliveryTaskManager`).
  2. `client.delivery.handler.DAODeliveryTaskExecutor` polls due tasks. It only runs while it holds the
     ShedLock lease `ebms-delivery-task-executor` (lease rules in `AGENTS.md`).
  3. It hands each task to a `DeliveryTaskDispatcher`: in-process
     (`DirectDeliveryTaskDispatcher`).
  4. `DeliveryTaskHandler` sends the message through the `EbMSClientFactory` port, then updates, retries
     or deletes the task and records a message event.
- **Synchronous exchanges** (ping, status request, sync replies) go through `DeliveryManager`. The
  default `client.delivery.DefaultDeliveryManager` correlates responses in an in-memory
  `EbMSMessageQueue`, which works on one node only: a reply that arrives on another node
  isn't correlated.
- **Message events:** `MessageEventListener` implementations are chosen by `eventListener.type`. The
  default logs, `DAO` stores events in the database for polling through the API.
- **Caching:** `CPAManager` and the CPA, URL-mapping and certificate-mapping repositories are
  `@Cacheable` over the caches `CPA`, `CPAManager`, `URLMapping` and `CertificateMapping`.

## Spring configuration & properties

- **Wiring:** 24 `@Configuration` classes, found by component scan in the server. The ones a host
  imports explicitly (as `EmbeddedAppConfig` does) are, by layer:
  - engine: `common.cpa.{CPAConfig, url.URLMappingConfig, certificate.CertificateMappingConfig}`,
    `common.event.MessageEventListenerConfig`, `common.cache.CacheConfig`,
    `client.delivery.DeliveryManagerConfig`, `client.delivery.handler.{DeliveryTaskHandlerConfig,
    DeliveryTaskManagerConfig}`, `server.config.{EbMSServerConfig, EbMSMessageProcessorConfig}`,
    `server.message.processor.message.EbMSMessageProcessorConfig`,
    `server.security.certificate.ValidationConfig`;
  - codec and crypto: `common.message.CommonConfig`, `common.security.{KeyStoreConfig, SigningConfig,
    EncryptionConfig}`, `client.transport.http.EbMSClientConfig`;
  - management API: `api.{ebms,cpa,url,certificate}.soap.*ControllerConfig`;
  - persistence: `persistence.{DAOConfig, DataSourceConfig, TransactionManagerConfig}`.
- **Implementation selectors** (`@Conditional` on properties):

  |          Property           |       Values        |                    Default bean in core                    |
  |-----------------------------|---------------------|------------------------------------------------------------|
  | `deliveryManager.type`      | `DEFAULT`           | `DefaultDeliveryManager`                                   |
  | `deliveryTaskHandler.type`  | `DEFAULT`           | `DirectDeliveryTaskDispatcher`                             |
  | `deliveryTaskHandler.start` | `true`/`false`      | gates the executor, dispatcher and ShedLock `lockProvider` |
  | `eventListener.type`        | `DEFAULT`, `DAO`    | logging listener (`DEFAULT`), DAO listener (`DAO`)         |
  | `cache.type`                | `DEFAULT`, `PLUGIN` | `simpleCacheManager` (`ConcurrentMapCache`) when `DEFAULT` |
  | `database.start`            | `true`/`false`      | placeholder `databaseServer` bean; leave it `false`        |

  `cache.type=PLUGIN` expects a `CacheManager` for those caches from the host application.

- **Property prefixes** (defaults in `src/main/resources/nl/clockwork/ebms/default.properties`):

  - delivery: `deliveryTaskHandler.*` (including the ShedLock lease `deliveryTaskHandler.default.*`),
    `deliveryTaskManager.*` (retries), `deliveryManager.*`, `messageQueue.*`;
  - transport: `http.*` (timeouts, proxy, recoverable error classes), `https.*` (protocols, ciphers,
    hostname verification, client certificates), `ebms.request.maxBytes`, `ebms.logging.maxPayloadChars`;
  - crypto: `truststore.*`, `client.keystore.*`, `signature.keystore.*`, `encryption.keystore.*`;
  - messages: `ebmsMessage.*` (attachment spill threshold, temp directory, cipher; content deletion);
  - persistence: `ebms.jdbc.*` (including `update`, `strict` and the optional `migrationBasePath`),
    `ebms.pool.*`;
  - misc: `cache.*`, `eventListener.*`, `logging.mdc`, `ebms.serverId` (optional, recorded on delivery
    tasks).
- **Coupling and quirks:**
  - Core compiles against CXF and the JAX-WS/JAX-RS APIs, but owns no HTTP server: without the server
    module the `api.*` controllers and `EbMSServlet` are never exposed.
  - `persistence.DataSourceConfig` runs Flyway on `ContextRefreshedEvent` when `ebms.jdbc.update=true`
    and makes the pool `@DependsOn("databaseServer")`. Core registers a placeholder `databaseServer`
    unless `database.start=true`. **Don't set that property:** nothing provides the real bean any more,
    so startup fails with `No bean named 'databaseServer' available`. Both will be removed in a later
    change.
  - `persistence.EbMSDAOImpl` implements three DAO interfaces, and the repositories each implement an
    `api.*` and an engine interface (see "Duplicate and role interfaces" in `architecture.md`).
  - The test classpath carries every JDBC driver and Testcontainers module for the per-vendor migration
    ITs (`persistence.migration`, see [`migration-tests.md`](../migration-tests.md)).

## Databases

Core picks the migrations from `ebms.jdbc.url`. Its own default is an in-memory H2 database
(`jdbc:h2:mem:ebms;DB_CLOSE_DELAY=-1`), which is lost when the JVM stops; the server overrides it with a
file (see [server.md](server.md)). Core doesn't bundle a driver. Put the JDBC driver and, where listed,
the Flyway module on the classpath and set `ebms.jdbc.{driverClassName,url,username,password}`.

| Database |                 Driver                 |               Flyway module               |
|----------|----------------------------------------|-------------------------------------------|
| DB2      | `com.ibm.db2:jcc`                      | `org.flywaydb:flyway-database-db2`        |
| H2       | `com.h2database:h2`                    | none                                      |
| HSQLDB   | `org.hsqldb:hsqldb`                    | `org.flywaydb:flyway-database-hsqldb`     |
| MariaDB  | `org.mariadb.jdbc:mariadb-java-client` | `org.flywaydb:flyway-mysql`               |
| MSSQL    | `com.microsoft.sqlserver:mssql-jdbc`   | `org.flywaydb:flyway-sqlserver`           |
| Oracle   | `com.oracle.database.jdbc:ojdbc11`     | `org.flywaydb:flyway-database-oracle`     |
| Postgres | `org.postgresql:postgresql`            | `org.flywaydb:flyway-database-postgresql` |

