# Module: common (`ebms-common`)

Part of the per-module docs indexed in [`architecture.md`](../architecture.md#per-module-docs). Package
names are relative to `nl.clockwork.ebms`.

## Role & artifact

- Artifact `nl.clockwork.ebms.common:ebms-common`, a plain jar (`common/`).
- The plugin SPI and nothing else: two types in the root package `nl.clockwork.ebms`.
  - `PluginProvider`: abstract class with one method, `getSpringConfigurationClass()`, plus the
    static `PluginProvider.get()` that loads every implementation through `ServiceLoader`.
  - `ThrowingFunction`: a checked-exception `Function` with `unchecked(...)`/`sneakyThrow(...)`. The
    H2 plugin uses it; nothing else in the SPI depends on it.
- It isn't to be confused with core's `common.*` packages (the shared kernel inside `ebms-core`).

## Dependency position

- A leaf. It declares no dependencies at all, so it doesn't even pull in Spring.
- Depended on by:
  - `core` and `server` with compile scope (bundled into the server's shaded jar);
  - every plugin with `provided` scope: the host supplies it at runtime.
- `cli` gets it transitively through `core`.

## Interfaces & ownership

- **Owns the plugin discovery contract.** A plugin registers its `PluginProvider` subclass in
  `META-INF/services/nl.clockwork.ebms.PluginProvider`. See [plugins.md](plugins.md#the-plugin-contract)
  for what the returned Spring configuration may contain.
- No protocols, database tables or properties.

## Internals & flow

`PluginProvider.get()` instantiates each provider found on the classpath. The server's `Start` (and so
`StartEmbedded`) registers each non-null `getSpringConfigurationClass()` in the application context
next to the component scan.

## Spring configuration & properties

- No Spring configuration, no property prefix.
- **Quirks:**
  - The SPI lives in the root package `nl.clockwork.ebms` of a separate jar, so the server's
    `context.scan("nl.clockwork.ebms")` covers it too (harmless: it holds no components).
  - Changing `PluginProvider` (it's an abstract class, not an interface) breaks every external plugin
    jar. Treat it as frozen, like the plugin API surface in core.

