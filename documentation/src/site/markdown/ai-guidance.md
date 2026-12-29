---
description: "Notes for AI code generators using mConfig: defaults in resources, built-in conversion and fallbacks, scopes for overrides, and test mode."
---
# 6.3 AI Guidance (Notes for Code-Generating Tools)

We just know people will use code generators.
So it's probably for the best to give the AI some hints.

----

This document summarizes mConfig behaviours that code generators often miss.
The goal is to prevent boilerplate, duplicate logic, or incorrect assumptions.

Three companions carry the concrete material:

- [API Quick Reference](api-quick-reference.md): the exact API names, schema fields, settings and scopes.
- [examples/snippets.md](https://github.com/meta-bit/mconfig/blob/master/examples/snippets.md):
  code templates to copy; the Java ones are compiled against the current API on every build.
- [Better Practice: Replace This With That](code-improvements.md): what to replace, as pairs of
  "instead of" and "do this". Use part 1 when migrating code to mConfig, part 2 when reviewing code
  that uses it.

## Read the documentation before reconstructing behaviour from sources

Before attempting to explain or reverse-engineer mConfig behaviour from library source code or JAR artifacts:
- Read the core chapters first:
  - [20 Scopes](scopes.md) and [21 How it works](how-it-works.md) (10-tier scope hierarchy and architecture)
  - [22 Priorities and hierarchies](priorities-and-hierarchies.md) (Precedence rules: within a scope, later entries override earlier ones for reading)
  - [15 Test mode](test-mode.md) (Isolation and runtime settings activation requirements)
  - [23 Configuration schemas](configuration-schemas.md) (Schema format, type constraints, defaults)
  - [42 Logging](logging.md) (Available loggers and bootstrap selection)
- **Search list vs. Active layers**: `getSearchList()` returns all candidate `ConfigLocation`s considered across all scopes and storages, including directories that do not exist yet on disk (which are retained so that lazily created configurations are detected at runtime). To find only the locations that actually exist and contributed active data layers, use `configuration.getSourceLocations()`.

## Logging and runtime debug control

- Runtime logging overrides are handled by mConfig core (`RuntimeConfigurator`) and are only
  enabled if the application set `ALLOW_MCONFIG_RUNTIME_SETTINGS` to `true` in code
  (it cannot be enabled from outside or from `mconfig.properties`).
- Environment variables start with `MCONFIG_RUNTIME_`:
  - `MCONFIG_RUNTIME_DEBUG_LEVEL` = off|0, error|1, warn|2, info|3, debug|4, trace|5
  - `MCONFIG_RUNTIME_DEBUG_OUTPUT` = "stderr", "stdout", "quiet",
    or `file:<path>` (appended if present, created if missing; relative to the working directory, the resolved
    path is logged). The target must be a regular file or a symbolic link to one.
- `MCONFIG_RUNTIME_DEBUG_OUTPUT` is handled internally by `InternalLogger`.
  You do not need to implement a custom logger for this.

Related docs:
- [mConfigSourceEnvVar README](https://github.com/meta-bit/mconfig/blob/master/mConfigSourceEnvVar/README.md)
- [logging](logging.md)

## Console logging for dev/tests

- `ConsoleLogging` in `mConfigCore` main jar (service `"console"`).
- Production logging should use `mConfigLoggingSlf4j` or the default
  `NullLogging`.
- Enable with `ConfigFeature.LOGGING_TO_USE_IN_CONFIGLIB = "console"`.

Related docs:
- [logging](logging.md)

## Defaults belong in resources, not in code

- `mConfigSourceJAR` automatically loads defaults from resources located at
  `.config/<company>/<app>/<config>.<ext>`.
- For a standard Maven layout, the default location is:
  - `src/main/resources/.config/<company>/<app>/<config>.properties`
- Schemas (typed defaults and validation) live next to the config file:
  - `src/main/resources/.config/<company>/<app>/<config>.mconfig-schema.json`
- Avoid manual loading of `Properties` defaults. mConfig already layers JAR
  defaults with filesystem, environment, and other sources.
- Avoid null checks. mConfig has ConfigFeature flags to control behaviour, 
  whether to throw an exception or return a default value. Prefer setting defaults
  as described above.

Related docs:
- [simple configuration loading](examples/simple-configuration-loading.md)
- [3.11 code improvements](code-improvements.md)
- [regular use](regular-use.md)

## Fallbacks and conversion are built in

- Fallback across scopes is built in, with no setting: a read goes through all scopes, highest priority first, down
  to the schema default. To read from some scopes only, pass them (`getConfigEntryFromFullKey(key, scopes)`). A write
  goes to the scope you name (`put(key, value, scope)`) and creates the configuration there if needed.
- Do not generate `FALLBACKS_ACROSS_SCOPES`, `WRITE_FALLBACK_ACROSS_SCOPES`, `AUTOMATIC_CONFIG_CREATION`,
  `AUTOMATIC_CONFIG_LOADING` or `CACHE_CONFIGS`: mConfig does not read them (the first three: implement-or-remove
  decision in 0.9.4; the last two deprecated, removed in 0.9.3).
- Typed getters (`getInteger`, `getBoolean`, etc.) perform conversion for you.
  Do not parse values manually.
- Schema defaults apply automatically: a missing key with a `DEFAULT` in the schema returns it.
  Set `EXCEPTION_ON_MISSING_ENTRY=false` only if keys with neither value nor default should return
  `null` instead of throwing. Do not generate `DEFAULT_ON_MISSING_ENTRY`: it never had an effect
  and is removed since 0.9.0.

Related docs:
- [4.2 config features](config-features.md)
- [design consolidated](design.md)
- [3.11 code improvements](code-improvements.md)

### converters and mappers

- ConfigMapper is provided to map from and to POJOs.
- ConfigUtil.fromProperties(...) is a bridge to convert legacy `Properties`.
- ConfigUtil.withOverrides(...) is a bridge to merge custom maps.
- ConfigUtil.remapped(...) is a bridge to prefix sub-configs.
- See [examples/configuration-views.md](examples/configuration-views.md) for more.

## Overrides: use scopes, not ad-hoc logic

- For in-process overrides, prefer `ConfigScope.RUNTIME` via `put(...)`.
  It is the highest regular scope and overrides everything except `POLICY`.
- For environment/session overrides, use `ConfigScope.SESSION` (env vars and CLI).
  Avoid custom precedence logic.

Related docs:
- [regular use](regular-use.md)
- [2.2 how it works](how-it-works.md)

## Test Mode is a first-class feature

- Enable with `ConfigFactoryBuilder.setTestMode(true)` or via
  `MCONFIG_RUNTIME_TEST_MODE=true` when `ALLOW_MCONFIG_RUNTIME_SETTINGS` is on.
  A component may also set its own test mode in its self-configuration file
  `src/test/resources/.config/<company>/<app>/mconfig.properties` (`TEST_MODE=true`);
  never put that into `src/main/resources`. The former global `.config/metabit/mConfig/mconfig.properties`
  is not read since 0.9.0 (see [who may set a feature](config-features.md#who-may-set-a-feature)).
- Do not generate POLICY-scope locations (`POLICY:` directory prefixes, POLICY sources):
  outside test mode they fail unless the application sets `ALLOW_APPLICATION_POLICY_LOCATIONS`.
- Test Mode bypasses OS paths and prefers test resources such as
  `src/test/resources/.config/<company>/<app>/` and `src/test/resources/config/{SCOPE}`.
- Test Mode can be locked down globally with `ConfigFactoryBuilder.forbidTestMode()`.

Related docs:
- [test mode](test-mode.md)
- [testing configuration](examples/testing-configurations.md)

## Prefer mConfigUtil adapters for legacy interop

- `ConfigUtil.withOverrides(...)`: immutable overlay; prefer over custom map merges.
- `ConfigUtil.remapped(...)`: prefix remapping for sub-config views.
- `ConfigUtil.fromProperties(...)`: bridge legacy `Properties` without re-parsing.

Related docs:
- [configuration views](examples/configuration-views.md)
- `mConfigUtil/src/main/java/org/metabit/platform/support/config/util/ConfigUtil.java`


## Cloud and Secret Storages are Opt-in

mConfig has connector modules for cloud-native configuration and secret stores (what users call secrets providers):
Vault, AWS Secrets Manager, Kubernetes. They are how mConfig delivers secrets today, as storages (whole
configurations). They are opt-in: neither `mConfigBasic` nor `mConfigStandard` includes them. The separate interface
for single secrets on request, `ConfigSecretAccess` / `ConfigSecretAccessInstance` (since 0.9.1; added with
`addSource(SourceSpec…)`; needs `mconfigsecrets`), has no implementation in mConfig yet, so do not generate code that
assumes one (e.g. an ID "keychain"). Do not generate `ConfigSecretsProvider` (the 0.9.0 name),
`addSecretsProvider()` or `SECRETS_PROVIDER_*` settings: they are renamed or removed.

- **Vault (`mConfigSourceVault`)**: sources default to the `CLOUD` scope; `scope(...)` on the builder (`VaultSource.at(…).scope(…)`) places them elsewhere.
- **AWS Secrets Manager (`mConfigSourceAwsSecretsManager`)**: same; `CLOUD` by default, `AwsSource.scope(...)` to change it.
- **Kubernetes (`mConfigSourceKubernetes`, `mConfigSourceKubernetesFabric8`)**: ConfigMaps and Secrets through the API; since 0.9.0 the mounted volumes (`/etc/config`, `/etc/secrets` by default) go into the `SESSION` scope, like environment variables (storages from `mConfigSourceMountedSecrets`, which the Kubernetes modules bring along). Mounted Secret volumes are read one file per key, every entry secret, no schema needed.

An additional source registered at `POLICY` scope fails in productive mode unless `ALLOW_APPLICATION_POLICY_LOCATIONS` is set in code.

Before concluding that a source is missing or unsupported, check for these `mConfigSource*` modules.

Their connection settings (Vault `address`, AWS `region`, Kubernetes `apiEndpoint`) go into the module's
**bootstrap configuration**, an ordinary configuration of the application (`vault.properties`, `aws.properties`,
`kubernetes.properties` in the application's `.config/<company>/<app>/` or host/user directories). Do not generate
them into `mconfig.properties`: that file holds mConfig settings (upper-case feature names) only.

Related docs:
- [1.6 Configuring mConfig and its modules](configuring-mconfig.md)
- [3.7 Handling Secrets](handling-secrets.md)
- [26 Secrets Concept](secrets-concept.md)
- [28 Security Model](security-model.md)
