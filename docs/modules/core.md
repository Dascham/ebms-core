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

- Depends on `common` (compile) and nothing else in the reactor.
- Depended on by:
  - `server` (compile);
  - `plugin/messaging/kafka` (`provided`): the only plugin that compiles against core.
- Notable compile dependencies: CXF `cxf-rt-frontend-jaxws`/`-jaxrs` (the management API and the
  `CachedOutputStream` buffer only, never the EbMS wire path), Santuario `xmlsec`, mime4j, Spring JDBC,
  HikariCP, Flyway core, ShedLock and MapStruct.
- JDBC drivers and the vendor `flyway-database-*` modules are **test** scope only. At runtime they come
  from the classpath: the `plugin/db/h2` jar, or the driver and Flyway module of another database.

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
- **Engine-owned ports** (implemented in `persistence` or the wire adapter): `common.transaction.UnitOfWork`,
  `client.client.EbMSClientFactory`, `common.cpa.url.URLMappingRepository`,
  `common.cpa.ClientCertificateAliases`, `common.model.AttachmentBuffer` and the DAO interfaces
  `common.dao.EbMSDAO`, `client.delivery.EbMSDAO`, `client.delivery.task.DeliveryTaskDAO`,
  `common.event.MessageEventDAO`.
- **Plugin extension points** (selected by property, implemented by the Kafka plugin):
  `client.client.DeliveryManager`, `client.client.DeliveryTaskDispatcher`,
  `common.event.MessageEventListener` and the `DeliveryTaskHandler` they drive. Their full compile-time
  surface is listed under "Plugin API surface" in `architecture.md`.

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
  3. It hands each task to a `DeliveryTaskDispatcher`: in-process (`DirectDeliveryTaskDispatcher`) by
     default, or a Kafka topic from the Kafka plugin.
  4. `DeliveryTaskHandler` sends the message through the `EbMSClientFactory` port, then updates, retries
     or deletes the task and records a message event.
- **Synchronous exchanges** (ping, status request, sync replies) go through `DeliveryManager`. The
  default `client.delivery.DefaultDeliveryManager` correlates responses in an in-memory
  `EbMSMessageQueue`, which works on one node only; the Kafka variant correlates across nodes.
- **Message events:** `MessageEventListener` implementations are chosen by `eventListener.type`. The
  default logs, `DAO` stores events in the database for polling through the API, and the plugin types
  publish them to Kafka.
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

  |          Property           |                                          Values                                          |                    Default bean in core                    |
  |-----------------------------|------------------------------------------------------------------------------------------|------------------------------------------------------------|
  | `deliveryManager.type`      | `DEFAULT`, `JMS`, `KAFKA`                                                                | `DefaultDeliveryManager`                                   |
  | `deliveryTaskHandler.type`  | `DEFAULT`, `JMS`, `KAFKA`                                                                | `DirectDeliveryTaskDispatcher`                             |
  | `deliveryTaskHandler.start` | `true`/`false`                                                                           | gates the executor, dispatcher and ShedLock `lockProvider` |
  | `eventListener.type`        | `DEFAULT`, `DAO`, `SIMPLE_JMS`, `JMS`, `JMS_TEXT`, `SIMPLE_KAFKA`, `KAFKA`, `KAFKA_TEXT` | logging listener (`DEFAULT`), DAO listener (`DAO`)         |
  | `cache.type`                | `DEFAULT`, `PLUGIN`                                                                      | `simpleCacheManager` (`ConcurrentMapCache`) when `DEFAULT` |
  | `database.start`            | `true`/`false`                                                                           | placeholder `databaseServer` bean when `false`             |

  The `JMS`, `SIMPLE_JMS` and `JMS_TEXT` values are leftovers: nothing in this repo implements them since
  the JMS plugin was removed, so selecting one leaves the context without that bean.
  `cache.type=PLUGIN` likewise expects a `CacheManager` from an external plugin.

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
    unless `database.start=true`, in which case the H2 plugin's bean starts the H2 TCP server first.
  - `persistence.EbMSDAOImpl` implements three DAO interfaces, and the repositories each implement an
    `api.*` and an engine interface (see "Duplicate and role interfaces" in `architecture.md`).
  - The test classpath carries every JDBC driver and Testcontainers module for the per-vendor migration
    ITs (`persistence.migration`, see [`migration-tests.md`](../migration-tests.md)).

