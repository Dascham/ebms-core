# Module: cli (`ebms-cli`)

Part of the per-module docs indexed in [`architecture.md`](../architecture.md#per-module-docs). Package
names are relative to `nl.clockwork.ebms`.

## Role & artifact

- Artifact `nl.clockwork.ebms.cli:ebms-cli`: a shaded jar with main class `cli.EbMSCLI` (plus the log4j2
  plugin-cache transformer).
- An interactive operator tool that creates or edits `ebms-server.properties`:
  `ebms-cli create [-o file]` and `ebms-cli edit <file>`. It isn't involved in messaging at runtime.

## Dependency position

- Depends on `core` (compile), and on `common` through it. The shaded jar therefore bundles all of
  core's dependencies, although the tool only uses two enums from core (see below).
- Also uses commons-cli, jline-prompt (prompts) and log4j2.
- Nothing depends on it.

## Interfaces & ownership

- Its only interface is the command line and the properties file it reads and writes.
- `cli.properties.PropertiesType` accepts only `ebms-server.properties`; any other file name is
  rejected.
- Owns no schema, SPI or Spring beans.

## Internals & flow

- `EbMSCLI` reads an existing file with `cli.properties.ServerPropertiesReader` (for `edit`), walks
  the prompt sections in `cli.prompt.*` (core, HTTP, server database, JDBC, signature, encryption,
  additional) over the model in `cli.properties.*`, and writes it back with `ServerPropertiesWriter`.
- Keys the tool doesn't model are kept on a round trip (`ServerPropertiesPreserveUnknownTest`).
- `cli.properties.{JdbcDriver, JdbcUrl}` know the supported vendors' driver classes and URL shapes,
  matching the `plugin/db/*` defaults.

## Spring configuration & properties

- No Spring context.
- It writes keys from the server's and core's prefixes: `ebms.{host,port,path,ssl}`, `ebms.jdbc.*`,
  `http.proxy.*`, `https.*`, `keystore.*`, `truststore.*`, `client.keystore.*`, `signature.keystore.*`,
  `encryption.keystore.*` and `eventListener.type`.
- **Coupling and quirks:**
  - Imports from core only `common.event.MessageEventListenerConfig.EventListenerType` and
    `common.security.KeyStoreType`, for valid values. The property names themselves are duplicated as
    strings, so renaming a property in core or server needs a matching change here, and no test
    catches a mismatch. It has drifted before: it wrote `http.chunkedStreamingMode` and
    `http.base64Writer`, which nothing else read. An existing file that still has those
    keys keeps them on `edit`, as unknown keys.
  - It doesn't write `api.*`. That's consistent with the server, which reads those only as JVM system
    properties (see [server.md](server.md#spring-configuration--properties)).

