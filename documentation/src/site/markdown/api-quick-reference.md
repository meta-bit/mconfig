---
description: "Lookup reference for code using mConfig: exact API names, schema fields, strictness options, self-configuration settings, scopes, modules."
---
# 4.3 API Quick Reference

A lookup page: the exact names, fields, settings and scopes to use when writing code against
mConfig. It holds facts, not templates.

- **Code to copy** is in
  [examples/snippets.md](https://github.com/meta-bit/mconfig/blob/master/examples/snippets.md)
  (in a source checkout: `examples/snippets.md`). Its Java templates are compiled against the
  current API on every build.
- **What to replace in existing code** is in
  [Better practice: replace this with that](code-improvements.md).

Audience: developers and AI coding assistants. Where this page and the source code disagree, the
code is right and this page needs fixing.

## API contract: the exact names

Older documents and generated code often contain the forms in the right-hand column.
**Do not use those.**

| Correct                                                         | Wrong or stale                                       |
|-----------------------------------------------------------------|------------------------------------------------------|
| `Configuration cfg = factory.getConfig("net");`                 | `Config cfg = ...` (no such type)                    |
| `factory.getConfig(name)`                                       | `factory.getConfiguration(name)` (does not exist)    |
| `cfg.put(key, value)` / `cfg.put(key, value, scope)`            | `cfg.set(key, value)` (does not exist)               |
| `ConfigFactoryBuilder.create(org, app)`                         | `new ConfigFactoryBuilder(...)` (it is an interface) |
| `builder.setTestMode(true)` returns **the builder** (0.9.0+)    | `builder.setTestParameters(...)` (removed in 0.9.0)  |
| `builder.setTestEnvironment(Map)`: env vars for test mode       | `System.getenv()` beside mConfig                     |
| `builder.setFeature(...)` returns **the builder**, chainable    |                                                      |
| `cfg.getSecret(key)` returns a `SecretValue`                    | casting `getEntry(...)` to `SecretValue`             |
| `secret.getValue()` (`byte[]`) / `getChars()`; then wipe the `char[]` and `erase()` | `secret.clearValue()` (does not exist); `erase()` alone after `getChars()` |
| `ConfigSchema`, `SCHEMA_*`, `*.mconfig-schema.json`             | `ConfigScheme`, `SCHEME_*`                           |
| `"SECRET": true` in the schema entry                            | a "Secret" entry type; `"FLAGS": ["SECRET"]`         |

Other hard facts:

- **The key separator is `/`** for hierarchical formats: `cfg.getString("server/host")`.
  Flat formats (`.properties`) keep dotted keys literal: `cfg.getString("db.password")`.
- **Typed getters return boxed types** (`Integer`, `Boolean`, `Double`), so they can be `null`
  when `EXCEPTION_ON_MISSING_ENTRY` is turned off.
- **`ConfigException` is unchecked; `ConfigCheckedException` is checked.**
  `getConfig(String)` throws the unchecked one. `getConfig(String, ConfigSchema)`,
  `flush()`, `reload()` and `setTestConfigPaths()` throw the checked one.
- **`ConfigFactory.close()` is declared without `throws`**, so try-with-resources is clean.
  `Configuration` inherits `AutoCloseable.close() throws Exception`; let the factory own the
  lifecycle instead of wrapping a `Configuration` in try-with-resources.
- **One `ConfigFactory` per application.** It owns the file watchers, caches and background
  threads; `close()` releases them.
- **Never provide defaults at the call site.** They belong in a `*.mconfig-schema.json` or a
  `PRODUCT`-scope resource file.
- **Dependency versions:** read the version from the project's own build file or the local
  repository. Do not copy a version or a `${mconfig.version}` placeholder from documentation.

## Schema fields and gotchas

A schema is a JSON file named `<configName>.mconfig-schema.json`, placed under
`.config/<company>/<app>/` on the classpath, or in the OS schema directories
(`/etc/mconfig/schemas`, `~/.config/mconfig/schemas`, `%PROGRAMDATA%\mconfig\schemas`, …).
It is found automatically. A complete example is in the
[templates](https://github.com/meta-bit/mconfig/blob/master/examples/snippets.md#3-defaults-schema-and-resource-file);
the full description is in [Configuration Schemas](configuration-schemas.md).

| Field         | Meaning                                                                                                                                   |
|---------------|-------------------------------------------------------------------------------------------------------------------------------------------|
| `KEY`         | the key, with `/` as separator                                                                                                            |
| `TYPE`        | `STRING`, `NUMBER`, `BOOLEAN`, `BYTES`, `MULTIPLE_STRINGS`, `ENUM`, `ENUM_SET`, `URI`, `FILEPATH`, `DATE`, `TIME`, `DATETIME`, `DURATION` |
| `DEFAULT`     | the default value; any JSON type                                                                                                          |
| `DESCRIPTION` | text for documentation and tools                                                                                                          |
| `PATTERN`     | a range, an enumeration, a named validator (e.g. `uint16`) or a regular expression                                                        |
| `ARITY`       | how many values the entry may hold                                                                                                        |
| `SECRET`      | `true` marks the entry as a secret                                                                                                        |
| `MANDATORY`   | the entry must have a value                                                                                                               |
| `FLAGS`       | list of flags; only `MANDATORY` is acted upon today                                                                                       |
| `WRITE_SCOPE` | the scope a `put()` without scope argument writes to                                                                                      |

Gotchas that cost real time:

- **The file is an array of entry objects**, each with its own `KEY`. An object keyed by
  configuration key parses to an *empty* schema, without an error.
- Field names are case-insensitive, by convention UPPER CASE.
- `DEFAULT` accepts any JSON type: `"DEFAULT": 8080`, `"DEFAULT": false` and `"DEFAULT": "8080"`
  all work; numbers and booleans are read as their text form. A JSON array is joined into a
  comma-separated value.
- Mark secrets with **`"SECRET": true`**, and only that. `"FLAGS": ["SECRET"]` alone does **not**
  mark the entry secret; since 0.9.0 a schema using it without `"SECRET": true` is refused.
- The flag `SENSITIVE` is not enforced yet (planned for 0.9.3); `READ_ONLY` and `WRITE_ONLY` are dropped (not
  supported). A schema that uses any of them is refused (all such entries named in one message). Only `MANDATORY` is
  accepted.
- `ALLOW_LOCAL_SCHEMA_OVERRIDE=false` locks an application to its bundled schema. The feature is
  deprecated since 0.8.17 and replaced in 0.9.6 by an allowlist of schema sources; it keeps
  working until 0.9.10.
- Schemas stay in force in test mode.

## Strictness: choosing the failure mode

Set with `ConfigFactoryBuilder.setFeature(...)`; all settings are described in
[Config Features](config-features.md).

| Feature                                  | Default | Effect                                                                                       |
|------------------------------------------|---------|----------------------------------------------------------------------------------------------|
| `EXCEPTION_ON_MISSING_ENTRY`             | `true`  | a key with neither value nor default throws `ConfigException`; `false` returns `null`        |
| `EXCEPTION_ON_INVALID_ENTRY`             | `false` | `true`: a value rejected by the schema throws `INVALID_VALUE` (entries without `ON_INVALID`) |
| `EXCEPTION_WHEN_CONFIGURATION_NOT_FOUND` | `false` | `true`: a missing configuration as a whole throws                                            |
| `SCHEMA_STRICT_MODE`                     | `false` | `true`: keys the schema does not declare are rejected (configurations without schema: no effect) |

- Schema `DEFAULT` values apply in either mode; `null` only comes back for a key with no value
  and no default.
- `DEFAULT_ON_MISSING_ENTRY` is removed since 0.9.0: it was never evaluated. Do not generate it.
- **No effect, do not generate:** `FALLBACKS_ACROSS_SCOPES`, `WRITE_FALLBACK_ACROSS_SCOPES`,
  `AUTOMATIC_CONFIG_CREATION`, `AUTOMATIC_CONFIG_LOADING`, `CACHE_CONFIGS` are not read (the first three:
  implement-or-remove decision in 0.9.4; the last two deprecated, removed in 0.9.3). A read always goes through all scopes (restrict it with `getConfigEntryFromFullKey(key, scopes)`); a
  write stays in its scope and creates the configuration where the scope has a writable location
  (`findWriteTarget(key, scope)`); a factory keeps its configurations.
- Do not make up for a lenient setting with `if (v == null) v = FALLBACK;` at the call site.
  Declare the default in the schema.

## Library self-configuration

Library settings can be shipped as a classpath resource of your component instead of code.
The file applies only to factories created for that company and application; values set in code win.

`src/main/resources/.config/<company>/<app>/mconfig.properties`

```properties
EVENTS_DETAIL_LEVEL=FAILURES_ONLY
UPDATE_CHECK_FREQUENCY_MS=2000
```

- Features marked `CODE_ONLY` (`ALLOW_MCONFIG_RUNTIME_SETTINGS`, `ENABLE_SELF_CONFIGURATION`,
  `ALLOW_APPLICATION_POLICY_LOCATIONS`, …) are ignored in this file, with a warning; set them in
  code. See [who may set a feature](config-features.md#who-may-set-a-feature).
- Do not use the former global `.config/metabit/mConfig/mconfig.properties`: it is not read since 0.9.0
  (a WARNING names each copy on the classpath).
- Per-module settings go into their own file in the same directory (`vault.properties`,
  `aws.properties`, `kubernetes.properties`), which keeps the modules apart.
- `ENABLE_SELF_CONFIGURATION=false`, set in code, switches classpath self-configuration off
  where the classpath is not fully controlled.

## Scope reference

Resolution runs from the most specific scope down; the topmost layer holding the key wins. Within one
scope, a location later in the search list overrides an earlier one.
Details: [Scopes](scopes.md), [Priorities and Hierarchies](priorities-and-hierarchies.md).

| Priority | Scope          | Typical source                                               |
|----------|----------------|--------------------------------------------------------------|
| 1 (top)  | `POLICY`       | Group Policy / enforced admin settings                       |
| 2        | `RUNTIME`      | In-memory, set by your own code                              |
| 3        | `SESSION`      | Environment variables, CLI arguments                         |
| 4        | `USER`         | `~/.config/`, `%APPDATA%`                                    |
| 5        | `APPLICATION`  | Installation directory, portable root                        |
| 6        | `HOST`         | `/etc/opt/<company>/<app>/`, `%PROGRAMDATA%\<company>\<app>` |
| 7        | `CLUSTER`      | ZooKeeper, Kubernetes                                        |
| 8        | `CLOUD`        | Cross-cluster shared configuration                           |
| 9        | `ORGANIZATION` | Licensee / tenant settings                                   |
| 10       | `PRODUCT`      | Schema defaults, JAR resources                               |

- Do not register `POLICY`-scope locations from application code; outside test mode they fail
  unless `ALLOW_APPLICATION_POLICY_LOCATIONS` is set in code.
- Environment variables are read-only: a `put(..., ConfigScope.SESSION)` against them is refused.

## Module selection

Artifact IDs are lower case; the `groupId` is `org.metabit.platform.support.config`.

| Bundle            | Use when                                                                                             |
|-------------------|------------------------------------------------------------------------------------------------------|
| `mconfigbasic`    | lightweight, purely file-based Java: core, schema, secrets, filesystem, JAR, `.properties`, util     |
| `mconfigstandard` | cloud-native: adds environment variables, JSON/YAML/TOML (Jackson), INI, slf4j, the Windows registry |

`mconfigbasicbinary` is `mconfigbasic` as one shaded JAR, service files merged, for the class path only; on the module
path use `mconfigbasic`.

Secret stores (secrets providers) are reached through connector modules, opt-in and in neither bundle: Vault, AWS
Secrets Manager, and Kubernetes (Secrets through the API and as mounted volumes). They deliver whole configurations as
storages. For single secrets on request, `ConfigSecretAccess` / `ConfigSecretAccessInstance` (since 0.9.1;
`ConfigSecretsProvider` / `ConfigSecretsInstance` in 0.9.0) is the interface; no module of mConfig uses it yet.
See [Where secrets come from](handling-secrets.md#where-secrets-come-from).

Packing everything into a single JAR must merge the `META-INF/services` files; never use the
assembly descriptor `jar-with-dependencies`. See
[Packaging as a single JAR](getting-started.md#packaging-as-a-single-jar).

---

Related: [Getting Started](getting-started.md) ·
[Examples](examples/index.md) ·
[AI Guidance](ai-guidance.md)
