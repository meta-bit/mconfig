---
description: "mConfig release plan, compatibility rules before 1.0, API stability levels per package, and the list of released versions."
---
# 4.5 Versions

## Release plan (as of 2026-12-23)

This is a plan, not a promise; the CHANGELOG lists what each release actually contains.

**Compatibility.** Before 1.0, incompatible changes come with a new minor version. The incompatible changes of the
0.9 line are collected in **0.9.0**. Releases 0.9.1 to 0.9.9 add features and fix bugs, and aim to keep code that
works with 0.9.0 working. That is the goal, not an absolute rule: where an API change makes clearly more sense now
than at 1.0, it comes early, rather than a stop-gap now and a second change later. Such changes are listed in the
CHANGELOG and in [Migrating to 0.9](48_migrating_to_0_9.md#changes-in-091). **0.9.1** has two: `put()` returns a
`ConfigWriteResult` (your source compiles unchanged, but code built against 0.9.0 must be recompiled), and the
interface for single secrets on request is renamed (evolving SPI). One more exception is announced here in advance:
**0.9.10** turns the stricter behaviour that 0.9.x introduces as an option into the default, and removes what 0.9.x
deprecated.

**API stability** (since 0.9.0). The Javadoc of each package says how far you can rely on it not to change; a type or method that
differs says so itself:

| Stability        | Promise                                                       | Examples                                                                                                   |
|------------------|---------------------------------------------------------------|------------------------------------------------------------------------------------------------------------|
| **stable**       | kept compatible within 0.9.x; frozen at 1.0                   | `org.metabit.platform.support.config` (builder, factory, `Configuration`, `ConfigEntry`)                   |
| **evolving**     | may change within 0.9.x, with a deprecation first             | the SPI (`config.interfaces`, `config.spi`), schemas (including `impl.format.jsonschema`), the modules' settings and builders, `mconfigmapper`, `mconfigutil` |
| **experimental** | may change or be removed at any time                          | ZooKeeper storage, `ConfigCursor`                                                                          |
| **internal**     | exported for mConfig's own modules only; not for applications | every `impl` package except `impl.format.jsonschema`, `config.source.core`                                 |

Since 0.9.0, `mconfigcore` no longer exports its internal packages to other JPMS modules; two modules
(`mconfigformatjsonwithjackson`, `mconfigsourcefilesystem`) still export one `impl` package each. On the class path
that can't be enforced; there the Javadoc marker is the warning. A `@Stability` annotation is planned for a later 0.9.x.

0.9.2
context facts: what mConfig finds out about its environment (host, zone, role).
diagnostics: all entries for a key in priority order, where a write would go, fragments in location URIs; a
warning when a secret from a secret store is overridden by another storage in the same scope.

0.9.3
multi-step bootstrap: a storage may take its own settings from another remote storage (for example a Vault token from
a credential store, a ZooKeeper address from Vault), in a checked order.

0.9.4
run time: credential renewal and re-authentication, changes passed along the bootstrap chain, background retry of
unavailable sources.

0.9.5
secrets, entry flags and POLICY: `READ_ONLY` / `WRITE_ONLY` enforced, secret sources failing closed, checks on POLICY
locations, as options (default in 0.9.10). Secret values wiped on close in all layers.

0.9.6
schema format: specified, with an `EDITION` marker, aligned with JSON Schema, and its published JSON Schema updated
to match; `SCOPES` (the scopes an entry may be set in) enforced; allowlist for schema sources; the CLI commands
`validate` and `propose-schema` complete.

0.9.7
new sources: command-line arguments (picocli), `.env` files; framework bridges; PKCS#11;
Kubernetes RBAC role generator; a schema's `VERSION` checked as a semantic version.

0.9.8, 0.9.9
reserved for additions as they become ready, such as connectors to the OS credential stores, direct access to Java
KeyStore / PKCS#12 files, and encrypted values.

0.9.10
the stricter options from 0.9.x become the default; items deprecated in 0.9.x are removed. Then: preparation for the
1.0 API freeze.

## Released versions

0.9.1
change detection: changes in Vault, AWS Secrets Manager, the Kubernetes API, ZooKeeper and mounted Secret volumes
reach running configurations, and every configuration reading a changed source is told after it has the new values
(known issue of 0.9.0); an unavailable source keeps the values read before.
writes: `put()` returns a `ConfigWriteResult` (where the value went, whether a higher layer hides it); new files are
created where the platform expects them, and only where they can be kept.
schemas: refused with a reason for wrong kinds of values and unenforced properties; `SCHEMA_STRICT_MODE` works;
entries report their schema type. A published JSON Schema for mConfig schema files, so editors can check and complete
them.
the CLI checks schema files (`mconfig schema check`) and reads directories outside the normal search; unreadable
configuration directories are reported. macOS search paths follow Apple's conventions (experimental).
two changes incompatible with 0.9.0: `put()` (recompile; source unchanged) and the renamed interface for single
secrets on request (module authors).

0.9.0
collects the incompatible changes of the 0.9 line, once, with a [migration guide](48_migrating_to_0_9.md).
fixes since 0.8.17: environment-variable overrides take effect (a factory built the normal way ignored them); INI and
YAML read and written as UTF-8; a malformed INI line rejects the file; Linux reads `/etc/<app>/` again.
values that fail schema validation are reported (WARNING and event) instead of being dropped silently, and no longer
show up as "missing"; optional fail-fast, per schema entry or globally; validation of all entries at start-up.
a schema using entry flags that mConfig does not enforce is refused; schema files carry an `EDITION`.
configuration and schema files are read with a size limit (16 MiB, lower it anywhere, raise it in code only).
incompatible: `ConfigLocation` becomes read-only and `ConfigSource` is removed; core's internal packages no longer
exported (module authors use the public `config.spi` package); new module SPI (one module descriptor per module,
storage providers and instances, secrets SPI), per-kind service files no longer read; deprecated settings removed;
`mconfigloggingslf4j` under the common groupId `org.metabit.platform.support.config`.
Secrets providers get their own small interface (`ConfigSecretsProvider` / `ConfigSecretsInstance`, renamed in 0.9.1), replacing
`ConfigSecretsProviderInterface` and `addSecretsProvider()`. Within a scope, storages rank by storage category: secret
stores above deployment sources (environment variables, Kubernetes ConfigMaps), these above local files;
`mconfig modules` shows modules and the order in effect. A format or storage that can't be loaded (e.g. on too old a
Java) is left out with a WARNING instead of stopping the factory.
new module `mconfigsourcemountedsecrets`: secret directories, one file per key, values secret by source; Kubernetes
Secret volumes read this way. Kubernetes volume mounts rank at SESSION scope, with the environment variables.
Code that only uses `ConfigFactoryBuilder`, `ConfigFactory`, `Configuration` and `ConfigEntry` needs no changes beyond
renamed settings. API stability marked in the Javadoc. Known issue: change detection (fixed in 0.9.1).

0.8.17
first public release since 0.8.13; includes the internal steps 0.8.14 to 0.8.16, which were not published on their own.
new on Maven Central: Kubernetes storage modules (API and Fabric8).
security: secret values never leave their own storage (`saveTo()`, CLI); Vault sends credentials only to a configured
`https` address; Kubernetes tokens only over verified `https`; POLICY locations from the application need an explicit opt-in.
self-configuration per component (`.config/<company>/<app>/mconfig.properties`), feature setting levels.
Vault: KV version 2 reads, re-login on expired tokens; unavailable secret sources are reported (`SOURCE_UNAVAILABLE`).
schemas without entries fail to load instead of loading empty. Jackson 3.2.
See the CHANGELOG for the behaviour changes.

0.8.13
Jackson 3.x for the JSON, YAML and TOML modules; vulnerable dependencies replaced.
first release with the Vault and AWS Secrets Manager modules on Maven Central.

0.8.12
smaller core: unified configuration leaf representation, simplified core API.

0.8.11
renamed mConfigFull to mConfigStandard, mConfigStandard to mConfigBasic, and mConfigBase to mConfigBasicBinary.
new integration modules for HashiCorp Vault and AWS Secrets Manager.

0.8.5 
comprehensive documentation overhaul and restructuring
full comment preservation for TOML, INI, and (partial) YAML; separate TOML module
write support via ConfigCursor
updated examples and starters

0.8.0 
public release on github and maven central
formats: .properties, .json, .yaml, .toml, .ini
sources: JAR, filesystem, environment variables, ZooKeeper, Windows registry
dynamic configuration updates, config schemas, input validation, secrets,
packaged in multiple modules, mConfigStandard and mConfigBasic as POM collections.
.deb generated in mConfigTools, in addition to .jar. 
user-requested code smell pattern finds its place in mConfigCheese.

0.5.3 
public release
layered configurations, .properties format, raw files, OS-specific defaults,
config schema basics. packaged as a single JAR. JPMS support.

0.4.2
first public release, 2018-03-29
released on maven central and metabit repository + website