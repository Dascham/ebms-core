# Plugins (`plugin/*`)

Part of the per-module docs indexed in [`architecture.md`](../architecture.md#per-module-docs). Package
names are relative to `nl.clockwork.ebms`. One document covers both plugin modules, Kafka and H2: they share
one contract. The JMS, cache and other database plugins were removed.

## Role & artifact

|          Module          |                 Artifact (`groupId:artifactId`)                  |                                           Provides                                            |
|--------------------------|------------------------------------------------------------------|-----------------------------------------------------------------------------------------------|
| `plugin/messaging/kafka` | `nl.clockwork.ebms.plugin.messaging:ebms-kafka-messaging-plugin` | Kafka delivery manager, task dispatcher/listener, event listeners; topic auto-creation        |
| `plugin/db/h2`           | `nl.clockwork.ebms.plugin.db:ebms-h2-db-plugin`                  | H2 driver, default `ebms.jdbc.*`, optional H2 TCP server; kept until `e2e` no longer needs it |

- Each is a shaded jar, dropped onto the server's classpath at runtime. None is bundled in the server
  jar (`ebms-h2-db-plugin` is only a `provided` dependency of the server).
- Each module overrides only `artifactSet`/`filters` of the shade configuration in the root
  `pluginManagement` (`combine.self="override"`). What a plugin jar bundles and what it leaves to the
  host is decided there.

## Dependency position

- Every plugin depends on `common` with `provided` scope (the SPI).
- Only the Kafka plugin also compiles against `core` (`provided`). The H2 plugin needs nothing from
  core, only Spring (`provided`).
- Nothing in the reactor depends on a plugin, except the build-order links from `server` (H2,
  `provided`) and `e2e` (H2, `type=pom`).
- Bundled versus host-supplied:
  - The H2 plugin bundles the H2 driver.
  - The Kafka plugin bundles almost nothing of its stack. `kafka-clients` and `spring-kafka` are
    `provided` and must be on the runtime classpath separately.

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

|   Kind    |                            Selector (core)                             |                                      Core interface the plugin implements                                       |
|-----------|------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------|
| messaging | `deliveryManager.type` = `KAFKA`                                       | `client.client.DeliveryManager`                                                                                 |
| messaging | `deliveryTaskHandler.type` = `KAFKA` (and `deliveryTaskHandler.start`) | `client.client.DeliveryTaskDispatcher` plus a listener calling `client.delivery.handler.DeliveryTaskHandler`    |
| messaging | `eventListener.type` = `SIMPLE_KAFKA`/`KAFKA`/`KAFKA_TEXT`             | `common.event.MessageEventListener`                                                                             |
| cache     | `cache.type` = `PLUGIN`                                                | No in-repo plugin. Spring `CacheManager` for the caches `CPA`, `CPAManager`, `URLMapping`, `CertificateMapping` |
| db        | none: picked by `ebms.jdbc.driverClassName`/`ebms.jdbc.url`            | none: driver and Flyway database support only                                                                   |

- **Core surface used by the Kafka plugin** (compile-time): the frozen list under "Plugin API
  surface" in `architecture.md`, plus `common.cpa.CPAManager`, `common.message.EbMSMessageUtils`,
  `common.event.{LoggingMessageEventListener, MessageEventException, MessageEventType}` and
  `common.protocol.Constants`. Moving any of them breaks external plugins.
- **Ownership:** no plugin owns database tables or migrations; since step 4c all DDL lives in core.
  The Kafka plugin owns its topics.

## Internals & flow

### Messaging: Kafka (`plugin.messaging.kafka`)

- **Clients:** `KafkaClientConfig` builds the producer and consumer factories (`kafka.*`). Payloads use
  JDK serialization (`JdkSerializationSerializer`/`Deserializer`), so producer and consumer must share
  the core classes on the classpath.
- **Topics:** `KafkaTopicConfig` creates `kafka.topic.deliveryTask`, `kafka.topic.messageReplies` and,
  for the Kafka event-listener types, one `kafka.topic.eventPrefix<type>` topic per event type. This
  only happens when `kafka.admin.autoCreate=true`.
- **Delivery tasks:** `KafkaDeliveryTaskDispatcher` sends each task keyed by message ID, and
  `KafkaDeliveryTaskListener` (`deliveryTaskHandler.kafka.{concurrency,pollTimeout}`) runs
  `DeliveryTaskHandler`.
- **Synchronous replies:** `KafkaDeliveryManager` publishes replies to the shared reply topic, keyed by
  `refToMessageId`. Every instance consumes that topic in its own consumer group and completes only
  the futures it is waiting on (`deliveryManager.kafka.replyTimeout`).
- **Events:** `SIMPLE_KAFKA` sends only the message ID. `KAFKA` and `KAFKA_TEXT` also look up the message
  properties (CPA, parties, service, action and so on) through `client.delivery.EbMSDAO` and send them
  as record headers; `KAFKA` has the properties object as payload, `KAFKA_TEXT` a fixed text.
  `KafkaEventTopicMapper` maps each event type to its topic.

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

| Plugin |                                                                            Entry configuration                                                                            |                                    Prefixes                                    |
|--------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------|
| Kafka  | `KafkaMessagingPluginConfig` → `KafkaClientConfig`, `KafkaTopicConfig`, `KafkaDeliveryTaskHandlerConfig`, `KafkaDeliveryManagerConfig`, `KafkaMessageEventListenerConfig` | `kafka.*`, `deliveryTaskHandler.kafka.*`, `deliveryManager.kafka.replyTimeout` |
| H2     | `H2Config`                                                                                                                                                                | `ebms.jdbc.*`, `database.start`, `database.dir`                                |

- **Coupling and quirks:**
  - The Kafka plugin injects core's concrete `EbMSHttpClientFactory`, not the
    `client.client.EbMSClientFactory` port, and its bean must keep its type.
  - The selector enums `DeliveryManagerType`, `DeliveryTaskHandlerType` and `EventListenerType` live in
    core. They list the Kafka values and still list the JMS ones, which nothing implements any more. A new
    messaging plugin type needs a core change.
  - `StartEmbedded` sets `org.apache.activemq.SERIALIZABLE_PACKAGES=*`, a leftover from the removed
    JMS plugin.
  - Running Kafka for delivery doesn't replace the ShedLock gate: tasks are still read from the
    database by one leader and only fanned out over the broker.

