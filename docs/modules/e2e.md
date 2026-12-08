# Module: e2e (`ebms-e2e`)

Part of the per-module docs indexed in [`architecture.md`](../architecture.md#per-module-docs). How to
run it, and the commands CI uses, are in `AGENTS.md` ("End-to-end test").

## Role & artifact

- Module `e2e/`, artifact id `nl.clockwork.ebms.e2e:ebms-e2e`. It produces **no artifact**: install,
  deploy, flatten, source and javadoc are skipped, and the jar plugin has `skipIfEmpty`.
- A black-box two-adapter test of the packaged `ebms-server` jar over real HTTPS, run on
  Testcontainers. It replaced `smoke-test.sh`.
- Test code only (`src/test/java/nl/clockwork/ebms/e2e`): `TwoAdapterMessagingIT` plus the helpers
  `Adapters` (container definitions), `RestClient` (JDK HTTP client trusting the test certificate) and
  `Resources`.
- Opt-in: `skipITs` defaults to `true`, and the `e2e` profile (activated by `-De2e`) sets it to
  `false`.

## Dependency position

- Last in the reactor. It depends on `ebms-server` and `ebms-h2-db-plugin` as `type=pom`, `test` scope,
  with every transitive excluded. That forces reactor order (both are packaged first) and puts nothing
  on the test classpath.
- `maven-dependency-plugin` copies both jars, version-stripped, to `target/e2e-artifacts` at
  `pre-integration-test`.
- Test classpath: JUnit 5, AssertJ, Testcontainers, REST Assured `json-path` and log4j2. No production
  module is on it, so the test can't reach into server or core internals.
- It reuses shared material instead of copying it: the CPA `resources/CPAs/cpaStubEBF.rm.https.signed.xml`
  and core's `keystore.p12`/`truststore.p12`, mapped into `target/test-classes/e2e/` as test resources.

## Interfaces & ownership

- Exercises only external interfaces:
  - the `/health` endpoint;
  - the REST management API under `/service/rest/v19` (CPAs, URL mappings, ping, `sendMessage`,
    `sendMessageMTOM`, message retrieval);
  - the EbMS HTTPS wire protocol between the two adapters.
- Owns no schema, SPI or properties. It configures the adapters only through JVM `-D` options and
  environment variables on the containers.

## Internals & flow

- **Adapters** (one Docker network, mapped ports):
  - `digipoort`: the build under test. `java -cp ebms-server.jar:ebms-h2-db-plugin.jar
    nl.clockwork.ebms.server.embedded.startup.StartEmbedded` in `eclipse-temurin:${jdk.version}-jre`
    (`e2e.javaImage`), API over HTTPS on 8443, EbMS on 8888, health on 8008, H2 with
    `ebms.jdbc.update=true`.
  - `overheid`: the released peer image `eluinstra/ebms-adapter-bin:2.20.4` (`e2e.peerImage`), API
    over HTTP on 8080.
- **Flow:** wait for both health endpoints → upload the shared CPA and set URL mappings so each party's
  CPA URL points at the other container → ping both ways → `sendMessage` both ways and
  `sendMessageMTOM`, then poll until the message has arrived at the receiver. Green means 9 tests
  passed.
- Container stdout of both adapters goes to `target/failsafe-reports/*-output.txt`
  (`redirectTestOutputToFile`). `log4j2-adapter.xml` is mounted as the adapters' log config.

## Spring configuration & properties

- No Spring context of its own.
- **Build properties**, overridable with `-D`: `e2e.peerImage`, `e2e.javaImage`, `e2e.artifactsDir`.
  Failsafe passes them on as system properties.
  `jdk.internal.httpclient.disableHostnameVerification=true` is set too, because the shared
  certificate is issued to `localhost`.
- **Coupling and quirks:**
  - It runs the server jar with only the H2 plugin added, so it's the one test of the server's
    runtime plugin loading through `PluginProvider` (the server declares H2 as `provided`, so it
    isn't in the fat jar).
  - It's coupled to `api.*`, `ebms.*` and `keystore.*`/`truststore.*` property names and to the
    `/service/rest/v19` paths. Renaming any of them breaks it, which is exactly what it's for.
  - Known gaps (from `architecture.md`): H2 only, one peer version, no JMS, Kafka or cache plugins.

