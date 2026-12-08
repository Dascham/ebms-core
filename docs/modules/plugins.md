# Plugins (`plugin/*`)

Part of the per-module docs indexed in [`architecture.md`](../architecture.md#per-module-docs). Package
names are relative to `nl.clockwork.ebms`. One document covers all active plugin modules: they share
one contract and most of their structure.

## Role & artifact

|          Module          |                 Artifact (`groupId:artifactId`)                  |                                              Provides                                              |
|--------------------------|------------------------------------------------------------------|----------------------------------------------------------------------------------------------------|
| `plugin/messaging/jms`   | `nl.clockwork.ebms.plugin.messaging:ebms-jms-messaging-plugin`   | JMS delivery manager, task dispatcher/listener, event listeners; optional embedded ActiveMQ broker |
| `plugin/messaging/kafka` | `nl.clockwork.ebms.plugin.messaging:ebms-kafka-messaging-plugin` | Kafka delivery manager, task dispatcher/listener, event listeners; topic auto-creation             |
| `plugin/cache/ehcache`   | `nl.clockwork.ebms.plugin.cache:ebms-ehcache-cache-plugin`       | Local JCache (EhCache 3) `CacheManager`                                                            |
| `plugin/cache/hazelcast` | `nl.clockwork.ebms.plugin.cache:ebms-hazelcast-cache-plugin`     | Distributed Hazelcast `CacheManager`                                                               |
| `plugin/db/<vendor>`     | `nl.clockwork.ebms.plugin.db:ebms-<vendor>-db-plugin`            | JDBC driver, Flyway database module, default `ebms.jdbc.*`; planned for removal                    |

- Each is a shaded jar, dropped onto the server's classpath at runtime. None is bundled in the server
  jar (`ebms-h2-db-plugin` is only a `provided` dependency of the server).
- Each module overrides only `artifactSet`/`filters` of the shade configuration in the root
  `pluginManagement` (`combine.self="override"`). What a plugin jar bundles and what it leaves to the
  host is decided there.

## Dependency position

- Every plugin depends on `common` with `provided` scope (the SPI).
- Only the two messaging plugins also compile against `core` (`provided`). The cache and db plugins
  need nothing from core, only Spring (`provided`).
- Nothing in the reactor depends on a plugin, except the build-order links from `server` (H2,
  `provided`) and `e2e` (H2, `type=pom`).
- Bundled versus host-supplied:
  - The cache plugins bundle EhCache or Hazelcast, and the db plugins bundle their driver and
    `flyway-database-*` module.
  - The messaging plugins bundle almost nothing of their stack. ActiveMQ, `jakarta.jms-api`,
    `spring-jms` and `xbean-spring` (JMS), and `kafka-clients` and `spring-kafka` (Kafka), are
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

|   Kind    |                                       Selector (core)                                       |                                     Core interface the plugin implements                                     |
|-----------|---------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------|
| messaging | `deliveryManager.type` = `JMS`/`KAFKA`                                                      | `client.client.DeliveryManager`                                                                              |
| messaging | `deliveryTaskHandler.type` = `JMS`/`KAFKA` (and `deliveryTaskHandler.start`)                | `client.client.DeliveryTaskDispatcher` plus a listener calling `client.delivery.handler.DeliveryTaskHandler` |
| messaging | `eventListener.type` = `SIMPLE_JMS`/`JMS`/`JMS_TEXT` or `SIMPLE_KAFKA`/`KAFKA`/`KAFKA_TEXT` | `common.event.MessageEventListener`                                                                          |
| cache     | `cache.type` = `PLUGIN`                                                                     | Spring `CacheManager` for the caches `CPA`, `CPAManager`, `URLMapping`, `CertificateMapping`                 |
| db        | none: picked by `ebms.jdbc.driverClassName`/`ebms.jdbc.url`                                 | none: driver and Flyway database support only                                                                |

- **Core surface used by the messaging plugins** (compile-time): the frozen list under "Plugin API
  surface" in `architecture.md`, plus `common.cpa.CPAManager`, `common.message.EbMSMessageUtils`,
  `common.event.{LoggingMessageEventListener, MessageEventException, MessageEventType}` and
  `common.protocol.Constants`. Moving any of them breaks external plugins.
- **Ownership:** no plugin owns database tables or migrations; since step 4c all DDL lives in core.
  The messaging plugins own their broker destinations and topics.

## Internals & flow

### Messaging: JMS (`plugin.messaging.jms`)

- **Broker:** `JmsBrokerConfig` creates `EbMSBrokerFactoryBean`. With `jms.broker.start=true` it starts
  an embedded ActiveMQ broker from `jms.broker.config` (default `activemq.xml`, the only Spring XML in
  the repo). It also creates a `PooledConnectionFactory` on `jms.brokerURL` (`jms.pool.maxPoolSize`)
  and a `jmsTransactionManager`.
- **Delivery tasks:** core's `DAODeliveryTaskExecutor` still polls the database under the ShedLock
  lease. `JMSDeliveryTaskDispatcher` puts each task on the `deliveryTaskHandler.jms.destinationName`
  queue, and a listener container (`JMSDeliveryTaskListener`, `concurrentConsumers` to
  `maxConcurrentConsumers`) runs `DeliveryTaskHandler` on whichever node consumes it.
- **Synchronous replies:** `JMSDeliveryManager` sends over HTTP through core's `EbMSHttpClientFactory`.
  Replies are put on the `MESSAGE` queue with their `refToMessageId` as JMS correlation ID, and the
  waiting node receives them with a selector on the request's message ID (3-minute receive timeout).
- **Events:** `SIMPLE_JMS` sends only the message ID. `JMS` and `JMS_TEXT` also look up the message
  properties (CPA, parties, service, action and so on) through `client.delivery.EbMSDAO` and send them
  as JMS message properties, `JMS_TEXT` in a `TextMessage`. Each event type gets its own destination:
  a queue named after the `MessageEventType`, or `VirtualTopic.<type>` when
  `eventListener.jms.destinationType=TOPIC`.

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
- **Events:** `SIMPLE_KAFKA`, `KAFKA` and `KAFKA_TEXT` mirror the three JMS variants;
  `KafkaEventTopicMapper` maps each event type to its topic.

### Cache: EhCache and Hazelcast (`plugin.cache.*`)

- Both enable Spring caching and expose a single `CacheManager`: JCache over EhCache 3 (default config
  `ehcache.xml` in the jar), or a Hazelcast member (Hazelcast's default config lookup, or the file at
  `cache.configLocation`).
- Their `default.properties` sets `cache.type=PLUGIN`, the value that switches off core's
  `simpleCacheManager`. Core's own `default.properties` sets `DEFAULT`, and which file wins depends on
  `@PropertySource` processing order, so set `cache.type=PLUGIN` explicitly in `ebms-server.properties`.
- With more than one node, only Hazelcast keeps the CPA and mapping caches consistent across nodes.

### Database: `plugin/db/{db2,h2,hsqldb,mariadb,mssql,oracle,postgres}` (planned for removal)

- Each holds only a `*Config` with `@PropertySource` defaults (`ebms.jdbc.driverClassName`, `url`,
  `username`, `password`), a `*PluginProvider`, the JDBC driver and the vendor's `flyway-database-*`
  module. H2 needs no extra Flyway module. There's no SQL left in them.
- **H2 is the exception:** `H2Config` registers `databaseServer` when `database.start=true`, which
  starts an H2 TCP server in `database.dir` on the port from `ebms.jdbc.url` (localhost only). Core's
  data source `@DependsOn` that bean.
- Dropping these modules is a planned release cleanup. Drivers would then be supplied directly, and
  the H2 server starter would need a new home.

## Spring configuration & properties

|  Plugin   |                                                                            Entry configuration                                                                            |                                                    Prefixes                                                     |
|-----------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------|
| JMS       | `JmsMessagingPluginConfig` → `JmsBrokerConfig`, `JmsDeliveryTaskHandlerConfig`, `JmsDeliveryManagerConfig`, `JmsMessageEventListenerConfig`                               | `jms.broker.*`, `jms.brokerURL`, `jms.pool.*`, `deliveryTaskHandler.jms.*`, `eventListener.jms.destinationType` |
| Kafka     | `KafkaMessagingPluginConfig` → `KafkaClientConfig`, `KafkaTopicConfig`, `KafkaDeliveryTaskHandlerConfig`, `KafkaDeliveryManagerConfig`, `KafkaMessageEventListenerConfig` | `kafka.*`, `deliveryTaskHandler.kafka.*`, `deliveryManager.kafka.replyTimeout`                                  |
| EhCache   | `EhCacheConfig`                                                                                                                                                           | `cache.type`, `cache.configLocation`                                                                            |
| Hazelcast | `HazelcastConfig`                                                                                                                                                         | `cache.type`, `cache.configLocation`                                                                            |
| db (each) | `<Vendor>Config` (`H2Config`, `PostgresConfig`, …)                                                                                                                        | `ebms.jdbc.*`; H2 also `database.start`, `database.dir`                                                         |

- **Coupling and quirks:**
  - The JMS and Kafka plugins inject core's concrete `EbMSHttpClientFactory`, not the
    `client.client.EbMSClientFactory` port, and its bean must keep its type.
  - The selector enums `DeliveryManagerType`, `DeliveryTaskHandlerType` and `EventListenerType` live in
    core and already list the JMS and Kafka values. A new messaging plugin type needs a core change.
  - `StartEmbedded` sets `org.apache.activemq.SERIALIZABLE_PACKAGES=*` for the JMS plugin's
    object messages, whether or not the plugin is present.
  - Running JMS or Kafka for delivery doesn't replace the ShedLock gate: tasks are still read from the
    database by one leader and only fanned out over the broker.

