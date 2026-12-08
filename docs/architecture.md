# ebms-core architecture map

Read this before refactoring architecture, persistence, SOAP/transport or plugin APIs.
Package names are relative to `nl.clockwork.ebms` in `core/src/main/java` unless noted. In core,
`client.*` means **outbound** EbMS and `server.*` means **inbound** EbMS. Neither is the `server`
Maven module, which lives under `server.embedded.*` and `server.model.*` in its own jar.

Goal: three boundaries (**Engine**, **Transport adapters**, **Persistence**), reached by
**logical modularity first**. Carve acyclic package boundaries inside `ebms-core` and only then
split Maven modules. Every step must preserve behaviour (see "Verification gates").

## Facts that correct common assumptions

- **The EbMS wire path does not use CXF, and there are no CXF interceptors.**
  - Inbound: `server.endpoint.servlet.EbMSServlet`/`EbMSMessageServlet` →
    `server.endpoint.http.EbMSHttpHandler`/`EbMSInputStreamHandler`.
  - Outbound: JDK `java.net.http` (`client.transport.http.EbMSHttpClient`, `MultipartBodyPublisher`).
  - SOAP/MIME: SAAJ, DOM and mime4j (`common.message.EbMSMessageReader`, `EbMSContentHandler`,
    `EbMSMessageBuilder`).
  - Signing and encryption: Santuario xmlsec (`common.security`).
- **CXF is used for only two things:**
  - The management API (`api.*` JAX-WS and JAX-RS controllers), hosted by the server module's
    `server.embedded.web.EmbeddedWebConfig` (`SpringBus`).
  - `org.apache.cxf.io.CachedOutputStream`, a spill-to-disk buffer, in
    `common.model.CachedEbMSAttachment`, `common.message.EbMSAttachmentFactory` and
    `common.security.StreamingXmlEncrypter`/`StreamingXmlDecrypter`.
- **`plugin/db/*` contains no SQL logic.** Each module holds only:
  - a JDBC driver
  - a `flyway-database-*` module
  - `*Config` + `*PluginProvider`
  - `default.properties` (driver class, URL)

  Until step 4c each module also shipped its Flyway scripts at `db/migration/{default,strict}/V*.sql`.
  They now live in core under `db/migration/<vendor>/{default,strict}/`. Their histories differ per
  database: H2 has 5 files, Postgres/Oracle/HSQLDB 20.

- **Runtime SQL is already one portable dialect** in core: ANSI `offset 0 rows fetch first ? rows only`
  and `setBinaryStream`/`getBinaryStream`, with no dialect branching. ShedLock's `JdbcLockProvider`
  handles its own dialects. Dialect differences exist **only in the DDL migrations**.

- **Wiring is Java `@Configuration`** (24 classes in core) plus property-driven
  `@Conditional(*Type)` beans. The only Spring XML is the ActiveMQ broker
  (`plugin/messaging/jms/.../activemq.xml`).

## Modules

|               Module               |                                                                                                                    Owns                                                                                                                    |
|------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `common`                           | SPI only: `PluginProvider` (ServiceLoader), `ThrowingFunction`                                                                                                                                                                             |
| `core`                             | about 216 hand-written classes plus about 120 JAXB-generated (`org.oasis_open`, `org.xmlsoap`, `org.w3`). Engine, transports, management API, JDBC DAOs                                                                                    |
| `server`                           | Embedded Jetty app: `server.embedded.startup.{Start,StartEmbedded}`, the CXF bus (`EmbeddedWebConfig`), the admin API with **its own SQL** (`server.embedded.dao.EbMSDAOImpl`), `server.embedded.db.{DBMigrate,DBClean}`, `server.model.*` |
| `cli`                              | Property file tooling                                                                                                                                                                                                                      |
| `e2e`                              | Opt-in (`-De2e`) black-box two-adapter test of the packaged server jar in Testcontainers; no artifact                                                                                                                                      |
| `plugin/db/*`                      | Driver + Flyway database module (see above); dropping them is a planned release cleanup                                                                                                                                                    |
| `plugin/cache/{ehcache,hazelcast}` | Cache provider config                                                                                                                                                                                                                      |
| `plugin/messaging/{jms,kafka}`     | Delivery manager, delivery task handler and event listener implementations                                                                                                                                                                 |

There are no split packages across jars.

### Per-module docs

Every active module has a living doc under `docs/modules/`. Each one has the same five sections: role
and artifact, dependency position, interfaces and ownership, internals and flow, and Spring
configuration and properties (with coupling and quirks). They don't repeat this document.

|                        Module                         |               Doc                |                                    Covers                                    |
|-------------------------------------------------------|----------------------------------|------------------------------------------------------------------------------|
| `common`                                              | [common.md](modules/common.md)   | The `PluginProvider` SPI                                                     |
| `core`                                                | [core.md](modules/core.md)       | Engine, wire adapter, management API controllers, persistence and migrations |
| `server`                                              | [server.md](modules/server.md)   | Jetty host, connectors, CXF bus, admin API, DB tools, property sources       |
| `cli`                                                 | [cli.md](modules/cli.md)         | Interactive `ebms-server.properties` editor                                  |
| `e2e`                                                 | [e2e.md](modules/e2e.md)         | Two-adapter Testcontainers test of the packaged server                       |
| `plugin/messaging/*`, `plugin/cache/*`, `plugin/db/*` | [plugins.md](modules/plugins.md) | The plugin contract, then JMS, Kafka, EhCache, Hazelcast and the db plugins  |

## Core packages

|                                    Package                                    |                                                                    Owns                                                                     |                Notable deps                |
|-------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------|
| `common.protocol`, `common.model`, `common.jaxb`, `common.xml`, `common.util` | Shared kernel. `EbMSDocument` is a DOM `Document` plus attachments                                                                          | CXF (`CachedEbMSAttachment`), xmlsec, JAXB |
| `common.cpa` (+`.url`, `.certificate`)                                        | CPA rules (`CPAManager`), CPA, URL-mapping and certificate repository ports                                                                 | Spring JDBC, cache                         |
| `common.message`                                                              | Build and parse EbMS messages                                                                                                               | SAAJ, mime4j, xmlsec, CXF                  |
| `common.security`                                                             | Signing, encryption, keystores                                                                                                              | xmlsec, CXF                                |
| `common.dao`                                                                  | `EbMSDAO` port                                                                                                                              | —                                          |
| `common.event`                                                                | Message events, `MessageEventListener`, `MessageEventDAO` port                                                                              | —                                          |
| `persistence` (step 4a)                                                       | Every JDBC impl, `WithMessageFilter`, `DAOConfig` (all persistence beans), Hikari + Flyway (`DataSourceConfig`), `TransactionManagerConfig` | Spring JDBC and Tx, Hikari, Flyway         |
| `common.cache`                                                                | Default cache config                                                                                                                        | Spring Cache                               |
| `server.endpoint`                                                             | Inbound servlet, filters, HTTP handlers                                                                                                     | Servlet, mime4j                            |
| `server.message.processor.*`                                                  | Inbound state machine: `EbMSMessageRouter` → message, acknowledgment, error, duplicate, status, pong processors                             | SAAJ, JAXB                                 |
| `server.security.certificate`                                                 | Inbound validators (header, manifest, signature, client certificate, `CPAValidator`)                                                        |                                            |
| `server.config`                                                               | Inbound wiring                                                                                                                              |                                            |
| `client.client`                                                               | `DeliveryManager`, `DeliveryTaskManager`, `DeliveryTask`, `DeliveryTaskDispatcher`, `EbMSClient`                                            |                                            |
| `client.delivery` (+`.task`, `.handler`)                                      | Retry scheduling, `DeliveryTaskDAO` port, `DAODeliveryTaskExecutor` (ShedLock gate)                                                         | Spring JDBC, ShedLock                      |
| `client.transport.http`                                                       | Outbound HTTP client, `EbMSHttpClientFactory` (implements the `client.client.EbMSClientFactory` port)                                       | JDK HttpClient                             |
| `api.{ebms,cpa,url,certificate}`                                              | Management SOAP and REST controllers, `api.ebms.model` DTOs (JAXB), MapStruct `MessageMapper`                                               | JAX-WS, JAX-RS, CXF                        |

## Coupling hotspots

Measured on bytecode by `ArchitectureTest`. Fully qualified references count, not only imports.
- **No longer one tangle.** 12 dependency edges between package groups (`nl.clockwork.ebms.<a>.<b>`)
lie on a cycle (78 before step 1, 72 before step 2, 70 before step 3, 67 before step 4a, 24 before
step 5). Two local knots remain: inside `api` (the management adapter's root package and its
sub-packages) and the engine's outbound/inbound loop `client.client ↔ client.delivery → server.message
→ client.client`. `client.transport`, `server.endpoint` and `common.{cpa,message,security,util}` are
acyclic since step 5.
- **Acyclic groups, a clean kernel to build on:** `common.protocol`, `common.model`, `common.jaxb`,
`common.xml`, `common.cache`, `persistence` and `server.config`.

Edges that point **upward** from the kernel or would-be Engine:

1. ~~**API DTOs used as the domain model.**~~ Fixed in steps 3 and 4a. Only the persistence adapter
   still touches `api.*`: `persistence.EbMSDAOImpl` implements `api.ebms.dao.EbMSDAO`, whose
   `getMessage`/`getMTOMMessage` return `api.ebms.model` read models. That's an adapter implementing a
   management port, which the layering allows.
2. ~~**Misplaced processing exceptions.**~~ Fixed in step 1: `EbMSProcessingException` and
   `EbMSProcessorException` now live in `common.exception`, a dependency-free leaf.
3. **`common.cpa` reaching into other layers:**
   - ~~`URLMappingRepositoryImpl`/`URLMappingConfig` → `client.client.URLMappingRepository`~~ and
     ~~`CPAConfig` → `server.security.certificate.CPAValidator`~~: fixed in step 2.
   - ~~The `*RepositoryImpl`s implementing `api.*.repository` interfaces~~: moved to `persistence` in
     step 4a, so `common.cpa` no longer depends on `api.*`.
4. ~~**CXF in the kernel.**~~ Fixed in step 5: `CachedEbMSAttachment` holds the engine-owned
   `common.model.AttachmentBuffer`. The CXF `CachedOutputStream`, with its temp-file, memory-threshold
   and `cipherTransformation` behaviour, sits behind `common.message.CachedOutputStreamBuffer` in the
   codec.
5. **DOM as the domain message.** `EbMSDocument` flows through `server.message`, `client.delivery`,
   `client.transport`, `common.dao`, `common.security` and `server.security`. This is the deepest
   Engine↔SOAP coupling.
6. ~~**Implicit unit of work.**~~ Fixed in step 4b: the engine-owned port
   `common.transaction.UnitOfWork` replaced `executeTransaction(...)` on the DAO interfaces. Its callers
   (`EbMSMessageProcessor`, `AcknowledgmentProcessor`, `MessageErrorProcessor`, `DuplicateMessageHandler`,
   `DeliveryTaskHandler`, `EbMSControllerHandler`) still span `EbMSDAO`, `DeliveryTaskDAO` and
   `MessageEventDAO` on the single `dataSourceTransactionManager`.

### Duplicate and role interfaces (partly segregated already)

- `persistence.EbMSDAOImpl` implements `common.dao.EbMSDAO`, `api.ebms.dao.EbMSDAO` and
  `client.delivery.EbMSDAO`.
- `CPARepositoryImpl`, `URLMappingRepositoryImpl` and `CertificateMappingRepositoryImpl` each implement
  an `api.*.repository` interface plus a `common.*`/`client.*` one.
- `URLMappingRepository` exists twice: the engine port `common.cpa.url.URLMappingRepository`
  (`getURL`, used by outbound delivery) and the management interface `api.url.repository.URLMappingRepository`.
- `CPAValidator` exists twice with different roles: `api.cpa.validator` (management input) and
  `server.security.certificate` (inbound).

## Traps when moving code

- **Component scan:** `context.scan("nl.clockwork.ebms")` in `Start`/`StartEmbedded` registers every
  `@Configuration` under the root. Moves *within* `nl.clockwork.ebms` are picked up automatically.
  Leaving the root, or adding a config class, changes the context.
- **Conditional beans:** implementations are chosen by `@Conditional(*Type)` on properties
  (`deliveryManager.type`, `deliveryTaskHandler.type`, `eventListener.type`, `cache.type`, …).
  Moving a config class must keep its condition. The JMS and Kafka plugins rely on the same mechanism.
- **ServiceLoader:**
  - Plugins: `PluginProvider` (`common`) via `META-INF/services/nl.clockwork.ebms.PluginProvider`,
    merged by the shade `ServicesResourceTransformer`.
  - Flyway database support and CXF `META-INF/cxf/bus-extensions.txt` also depend on shade merging.
  - `ExtensionProvider` (server module) has no implementations in this repo.
- **Plugin API surface, frozen in practice.** `plugin/messaging/{jms,kafka}` compile against:
  - `client.client.{DeliveryManager, DeliveryTask, DeliveryTaskDispatcher, EbMSClient}`
  - `client.delivery.{EbMSDAO, DeliveryManagerConfig.DeliveryManagerType, handler.DeliveryTaskHandler}`
  - `client.transport.http.EbMSHttpClientFactory`
  - `common.event.*`, `common.model.*` and `common.exception.{EbMSProcessorException, EbMSProcessingException}`

  Moving any of these breaks external plugins, so move the in-repo plugins in the same change.

- **Public contract:** the `api.ebms.model` classes are JAXB-annotated and exposed via JAX-WS
  (`targetNamespace="http://www.ordina.nl/ebms/2.18"`) and JSON. Never move or rename them without a
  WSDL and JSON diff.

- **Two SQL locations:** core DAOs, plus `server.embedded.dao.EbMSDAOImpl` (admin) in the server module.

## Target layering

|         Layer          |                                                                          Packages (today → target)                                                                          |                              May depend on                               |
|------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------|
| Engine                 | `common.{protocol,model}`, `common.cpa` (rules), `common.event` (types, listener SPI), `server.message`, `server.security`, `client.client`, `client.delivery` (scheduling) | nothing below; persistence and transport only through interfaces it owns |
| Wire adapter           | `server.endpoint`, `client.transport`, codec/crypto parts of `common.message`/`common.security`                                                                             | Engine                                                                   |
| Management-API adapter | `api.*` (CXF JAX-WS/JAX-RS, DTOs, `MessageMapper`)                                                                                                                          | Engine                                                                   |
| Persistence            | `persistence` (since step 4a) and the migrations (since step 4c)                                                                                                            | Engine (implements its ports)                                            |

Rules:
- The Engine never imports `api.*`, `org.apache.cxf.*`, `jakarta.servlet.*`, `java.sql.*`/`javax.sql.*`
or `org.springframework.jdbc.*`.
- Adapters never import each other.
- DTOs in `api.ebms.model` stay where they are; map them at the edge.

## Extraction order (safest first)

0. **Guardrail (done):** `core/src/test/java/nl/clockwork/ebms/architecture/ArchitectureTest.java`.
   - Encodes the rules above, plus "kernel must not depend upward" and "package groups free of cycles".
   - Each rule is a `FreezingArchRule`. Today's violations are recorded in
     `core/src/test/resources/archunit_store`, and only **new** violations fail.
   - Fixing a recorded violation shrinks the store automatically: commit that change.
   - Accept a new violation deliberately with `-Darchunit.freeze.refreeze=true`.
   - Matching ignores parameter lists and line numbers (`SignatureInsensitiveLineMatcher`, set in
     `archunit.properties`). Changing an unrelated parameter type of a method with a frozen violation
     is therefore not a new violation.
   - **A failing run still deletes stored lines it couldn't match.** After a red run, restore the
     store (`git checkout -- core/src/test/resources/archunit_store`) before retrying.
1. **Exceptions moved (done):** `EbMSProcessingException`/`EbMSProcessorException` went from
   `server.message.processor` to `common.exception`, with the JMS and Kafka plugins updated.
   - Frozen violations: kernel-upward 114 → 75, cycle edges 78 → 72.
   - There's no compatibility shim at the old package, on purpose. A deprecated subclass there would
     compile, but `catch` blocks in external plugins would silently stop matching the new type. A
     compile error is the safer failure.
   - Observable side effect: the exception's fully qualified name appears in stack traces, which
     `DeliveryTaskHandler` stores as the delivery error message and logs. New rows and log lines show
     the new package.
2. **`common.cpa` edges inverted (done):**
   - The previously unused package-private `common.cpa.url.URLMappingRepository` became the single
     public port. The `client.client` copy was deleted, and `DeliveryTaskHandler`/`DeliveryTaskHandlerConfig`
     now use the `common.cpa.url` one.
   - The `cpaValidator` `@Bean` moved out of `common.cpa.CPAConfig` into
     `server.security.certificate.ValidationConfig`, the only user. There, `@Autowired CPAValidator` became
     a `messageValidator(...)` parameter, because a config class can't field-inject its own bean.
   - Same bean name and type. Test contexts that import `CPAConfig` without `ValidationConfig`
     (`CPAServiceImplIT`) no longer get the unused bean.
   - Frozen violations: kernel-upward 75 → 71, cycle edges 72 → 70. `common.cpa` stays in the tangle
     through its `*RepositoryImpl` → `api.*` edges (steps 3–4).
3. **Engine off the API DTOs (done):**
   - `EbMSMessageFactory.createEbMSMessage(MTOM)` now takes engine-owned
     `common.message.{OutgoingMessageProperties, AttachmentContent, MTOMAttachmentContent}`.
   - `MessageEventDAO` and `WithMessageFilter` take `common.model.MessageQuery`;
     `MessageEventDAO` returns `common.event.StoredMessageEvent`. `api.ebms.dao.EbMSDAO.getMessageIds`
     also takes `MessageQuery`.
   - `api.ebms.EngineTypeMapper` maps DTO ↔ engine type at the API edge
     (`EbMSControllerHandler`). `EngineTypeMapperTest` characterises the mapping and the SQL filter it
     produces.
   - The `messagePropertiesValidator` `@Bean` moved from `ValidationConfig` to `EbMSControllerConfig`,
     its only user. Same bean name and type.
   - No `api.ebms.model` class changed, so the WSDL and JSON contract is unchanged by construction.
   - `MessageEventDAO` lives in `common.event`, part of the plugin surface in practice. The in-repo
     plugins don't use it, but an external plugin calling it directly would need the new types.
   - Frozen violations: kernel-upward 71 → **0**, engine→api 9 → **0**, cycle edges 70 → 67. `common`
     (apart from persistence) no longer depends upward at all.
   - Persistence still implemented `api.*` interfaces from inside `common`; step 4a moved it out.
4. **Persistence:**
   - **4a (done): one persistence package.** Every JDBC impl, `WithMessageFilter`, `DAOConfig`,
     `DataSourceConfig` and `TransactionManagerConfig` moved to `nl.clockwork.ebms.persistence`.
     - The bean methods that built repositories and DAOs inside the engine's configs (`CPAConfig`,
       `URLMappingConfig`, `CertificateMappingConfig`, `MessageEventListenerConfig`,
       `DeliveryTaskManagerConfig`) moved into `persistence.DAOConfig`. Same bean names and types.
     - `DAOConfig` is already imported by `EmbeddedAppConfig` and `DBConfig`. The explicit IT contexts
       (`CPAServiceImplIT`, `URLMappingServiceImplIT`, `CertificateMappingServiceImplIT`) now import it.
     - Simple class names are unchanged, so scanned `@Configuration` bean names are too. None of the
       moved classes logs, so no logger categories changed.
     - `common.cpa.certificate.CertificateMappingRepository` became public (it's now implemented
       outside its package).
     - `ArchitectureTest` treats `nl.clockwork.ebms.persistence..` as persistence and imports it.
     - Frozen violations: cycle edges 67 → 24, engine→infrastructure 54 → 7. The `api ↔ common`
       tangle is gone.
     - Externally visible: the fully qualified names of `DAOConfig`, `DataSourceConfig`,
       `TransactionManagerConfig` and `DeliveryTaskDAOImpl` changed. Code importing them
       (the server module did) must follow.
   - **4b (done): unit-of-work port.**
     - `executeTransaction` is removed from all three `EbMSDAO` interfaces and from `EbMSDAOImpl`,
       without a deprecated forwarder. As with `MessageEventDAO` in step 3, this trims accidental
       DAO/transaction surface instead of keeping compatibility for hypothetical external callers.
       That includes `client.delivery.EbMSDAO` (plugin surface); the JMS and Kafka plugins never called it.
     - The engine-owned port `common.transaction.UnitOfWork` (`execute(Runnable)`) replaces it. It's
       implemented by `persistence.TransactionTemplateUnitOfWork`: a `TransactionTemplate` with default
       settings on `dataSourceTransactionManager`, the same as the old `EbMSDAOImpl` internals. The bean is
       `unitOfWork` in `persistence.DAOConfig`.
     - The six callers and `EbMSMessageRouter` take a `UnitOfWork` through their builders, and their
       configs wire it.
     - `TransactionTemplateUnitOfWorkTest` (H2) pins the semantics: work commits, failing work rolls back
       completely, and nested work joins the running unit (propagation REQUIRED).
     - The frozen store is unchanged: the port adds no violating edge.
   - **4c (done): migrations into core.**
     - All 101 scripts moved byte-identical (file names and contents untouched) from
       `plugin/db/<vendor>/src/main/resources/db/migration/{default,strict}/` to
       `core/src/main/resources/db/migration/<vendor>/{default,strict}/`.
     - `persistence.MigrationLocation` resolves the Flyway location. With `ebms.jdbc.migrationBasePath`
       configured it's `<basePath>default/` or `<basePath>strict/`, exactly as before. Otherwise it's
       `classpath:/db/migration/<vendor>/{default,strict}/`, with the vendor taken from the JDBC URL
       (`jdbc:tc:` Testcontainers URLs included; `mysql` maps to `mariadb`). An unknown URL without
       an override fails with a message naming the property. `DataSourceConfig` and the server
       module's `DBMigrate` both use it.
     - Existing databases keep validating: Flyway records relative script names and checksums, not
       locations. `MigrationRelocationTest` (H2) migrates from one location and validates from the
       core location.
     - The vendor ITs (`*FlywayMigrationIT`) moved to core (`persistence.migration`) with their test
       dependencies; `docs/migration-tests.md` (formerly `plugin/db/resources/MIGRATION-TESTS.md`)
       describes them. Core's test dependency on `ebms-postgres-db-plugin` became direct
       `postgresql` + `flyway-database-postgresql` test dependencies; core's own ITs now migrate their
       Testcontainers Postgres from core's scripts.
     - Externally visible: the plugin jars no longer contain scripts. A deployment whose
       `ebms.jdbc.migrationBasePath` explicitly points at the old shared path
       (`classpath:/db/migration/`) finds no scripts any more; drop the property or point it at
       `classpath:/db/migration/<vendor>/`.
   - **Release cleanup (open):** drop the `plugin/db/*` modules. Each holds only a driver, a Flyway
     database module, `*Config`/`*PluginProvider` and `default.properties`.
5. **Wire adapter:**
   - **Done: engine off the wire adapter.**
     - The engine-owned port `client.client.EbMSClientFactory` (`getEbMSClient(alias)`) is implemented by
       `client.transport.http.EbMSHttpClientFactory`. `DefaultDeliveryManager`, `DeliveryTaskHandler` and
       their configs use the port. The `EbMSHttpClientFactory` bean is unchanged, so the JMS and Kafka
       plugins, which inject the class, are unaffected. External subclasses of `DefaultDeliveryManager`
       or callers of its builder with the class type keep compiling, but need a recompile.
     - `EbMSResponseException` and `EbMSUnrecoverableResponseException` moved from
       `client.transport.http` to `client.client`, next to the `EbMSClient` port that throws them. They're
       stored as delivery errors by message, not stack trace, so only logs show the new package.
     - `LoopbackUtils` (pure JDK address checks) moved from `server.endpoint.servlet.filters` to
       `common.util`, so the management API's `CPAValidator` no longer depends on the servlet adapter.
   - **Done: codec/crypto knot untangled.** Three edges pointed the wrong way:
     - `common.util.LoggingUtils` → `common.message`: the one-line party-ID formatter is inlined.
     - `common.util.SecurityUtils` → `common.security`: `SecurityUtils` moved to `common.security`.
     - `common.cpa.CPAManager` → `common.security.EbMSKeyStore`: `CPAManager` now takes the port
       `common.cpa.ClientCertificateAliases` (`getCertificateAlias`, `getDefaultAlias`), which
       `EbMSKeyStore` implements. The `clientKeyStore` bean is unchanged.
     - Result: `common.util` is a leaf and `cpa` → `message` → `security` is acyclic.
   - **Done:** the ShedLock `lockProvider(DataSource)` bean moved from `DeliveryTaskHandlerConfig` to
     `persistence.DAOConfig`, with the same name and `TaskHandlerActive` condition.
   - Frozen violations: engine→wire 16 → **0**, api→wire 2 → **0**, engine→infrastructure 7 → 6,
     package-group cycle edges 24 → 12.
   - **Done (option 1): `CachedOutputStream` behind an engine port.**
     - `common.model.CachedEbMSAttachment` holds the engine-owned `common.model.AttachmentBuffer`
       (`getInputStream`, `getOutputStream`, `writeTo`, `close`) instead of CXF's `CachedOutputStream`.
     - The package-private `common.message.CachedOutputStreamBuffer` implements it by plain delegation.
       `EbMSAttachmentFactory`, the only creator of `CachedEbMSAttachment`, wraps the stream. CXF still
       backs the codec (`EbMSAttachmentFactory`, `StreamingXmlEncrypter`/`Decrypter`) and the server
       module's admin DAO. It wasn't reimplemented, so there's no behaviour change.
     - `CachedEbMSAttachment`'s constructor now takes an `AttachmentBuffer` (`common.model` is plugin
       surface in practice; nothing in the repo besides the factory constructs it).
     - Frozen violations: engine→infrastructure 6 → **0**.
     - **Temp-file leak fixed.** Spilled attachments (above `ebmsMessage.attachment.memoryTreshold`)
       never had their temp file deleted while the process ran.
       - Cause: nothing in production closes attachments. Even `close()` left the file, because
         `getInputStream()` shielded CXF's stream from being closed. The shield is required: CXF deletes
         the temp file as soon as its last open input stream closes, after which every re-read returns
         nothing.
       - Fix in `CachedOutputStreamBuffer`. Readers still get a non-closing stream, so re-reads keep
         working. The buffer tracks CXF's streams and releases them in `close()`, which deletes the file.
         A `java.lang.ref.Cleaner` does the same once the buffer is unreachable. Every handed-out stream
         references the buffer, so cleanup can't happen while anyone can still read. That covers every
         path without new close points, including MTOM responses that CXF streams after the handler
         returns.
       - `CachedEbMSAttachmentTest` covers re-reads after readers close, `close()` after reads, and
         cleanup of an unreachable attachment. The two lifecycle tests fail on the code before the fix.
       - Measured with the two smoke-test adapters and 300 KB attachments, after 3 round trips (send both ways,
         get, MTOM get) on adapter 1:
         - before the fix: 9 temp files and 6 open file descriptors left (removed only at JVM exit, with
           CXF's default temp directory; a configured `outputDirectory` keeps them);
         - after the fix: 4 files and 9 descriptors pending until the next GC, then 0.
       - Deletion is GC-driven. Closing attachments explicitly at the end of each flow would make it
         immediate, but each new close point risks closing too early.
6. **DOM out of the Engine (`EbMSDocument`):** long-term, after steps 1–5.

Steps 0–2 change neither wiring nor contracts, so the two-adapter end-to-end test (then `smoke-test.sh`) is unaffected.

## Verification gates per step

- CI runs everything in one command: `mvn -B -T 1C clean verify -De2e` (needs Docker). That's the unit
  tests (including `ArchitectureTest`), the integration tests and, last, the e2e test (9 tests).
  The OWASP dependency-check is skipped by default (`dependency-check.skip=true` in the root POM); scan
  with `-Ddependency-check.skip=false`.
- Build or packaging changes: compare `dependency:list` per module and jar entries (name plus CRC)
  against the base commit.
- Anything touching `api.*`: a diff of the generated WSDL and of the REST JSON.
- Moves of plugin API types: build `plugin/messaging/{jms,kafka}` in the same reactor.
- Known test gaps:
  - The Maven suite sends no signed, HTTPS or encrypted message end-to-end.
  - DAO SQL only runs on PostgreSQL and H2.
  - The end-to-end test uses H2 only, against the released 2.20.4 image.

  Add characterisation tests before touching those areas.

