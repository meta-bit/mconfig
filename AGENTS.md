# AGENTS.md - mConfig AI Agent Guide

**Read this first.**

- **Authority**: the source code is authoritative. Where this file and the documentation under
  `documentation/` disagree, this file wins; where this file and the code disagree, the code wins
  and this file needs fixing.
- **Do not guess the API.** Use the routing map below to read the relevant file before writing code.
- **Before changing mConfig itself**, read the working protocol in Section 7.

### Intent Routing Map

| If the task concerns                                        | Read                                                               |
|:------------------------------------------------------------|:-------------------------------------------------------------------|
| Core architecture, thread-safety, late binding              | `documentation/src/site/markdown/design.md`        |
| Scope precedence and resolution order                       | `documentation/src/site/markdown/priorities-and-hierarchies.md` |
| Schemas: fields, validation, defaults                       | `documentation/src/site/markdown/configuration-schemas.md`      |
| Secrets and confidentiality model                           | `documentation/src/site/markdown/secrets-concept.md`            |
| Security model, outside data, trust in config locations     | `documentation/src/site/markdown/security-model.md`             |
| Facts (host, role, zone), per-host config in shared storage | `documentation/src/site/markdown/context-facts.md`              |
| Code templates to copy (env vars, hot-reload, secrets)      | `examples/snippets.md`                                             |
| Exact API names, schema fields, settings, scopes            | `documentation/src/site/markdown/api-quick-reference.md`                      |
| Migrating code to mConfig; reviewing code that uses it      | `documentation/src/site/markdown/code-improvements.md`          |
| Zero-config boilerplates (Maven/Gradle/JPMS)                | `examples/starters/README.md`                                      |
| CLI commands and diagnostics (live-tail, auditing)          | `mConfigTools/README.md`                                           |
| Test isolation                                              | `documentation/src/site/markdown/test-mode.md`                  |
| Configuring mConfig or a module (files, paths, examples)    | `documentation/src/site/markdown/configuring-mconfig.md`        |
| Known code-generator pitfalls                               | `documentation/src/site/markdown/ai-guidance.md`                |
| Meaning of a term (feature, fact, provider, capability, …)  | `documentation/src/site/markdown/glossary.md`                   |

### Quick Answers

Short pointers for common requests. "Templates" is `examples/snippets.md`; its Java blocks are
compiled against the current API on every build.

- **Which dependency?** `mconfigbasic` for lightweight, file-based Java projects; `mconfigstandard`
  for environment variables, JSON/YAML/TOML, INI, slf4j or the Windows registry (Section 2.3).
- **Minimal working code:** Templates, section 2 (bootstrap); complete projects in `examples/starters/`.
- **Defaults and validation:** a `<config>.mconfig-schema.json` next to the defaults file; never at
  the call site (Templates, section 3).
- **Refuse to start on invalid values:** `factory.validateAll()` at start-up returns every rejected value as a
  `VALUE_REJECTED` event; `"ON_INVALID": "FAIL"` in the schema entry makes reading it throw `INVALID_VALUE` instead of
  falling back (since 0.9.0; Templates, section 3).
- **Lists across layers:** a list from a higher-priority layer replaces the lower one whole; sections merge key by
  key. No append, no merge directives; to extend a bundled list, repeat its items
  (`documentation/src/site/markdown/priorities-and-hierarchies.md`).
- **Override a value per deployment or container:** environment variable
  `<APP>_<CONFIG>_<KEY>` with `mconfigsourceenvvar`; `/` becomes `_`, a literal `_` becomes `__`
  (Templates, section 4).
- **Hot reload, also for Kubernetes ConfigMaps and Secrets, Vault and AWS Secrets Manager:** read values on use;
  `subscribeToUpdates()` only to react (Templates, sections 5 and 6). Since 0.9.1 every storage's changes reach
  running configurations, except the Windows registry (read at start).
- **Passwords and tokens:** `"SECRET": true` in the schema plus `getSecret()`; there is no Secret
  entry type (Section 4.3; Templates, section 7).
- **Tests that leave the machine's configuration alone:** `builder.setTestMode(true)`; environment variables
  for the test via `setTestEnvironment(Map)`
  (Templates, section 9).
- **"Where does this value come from?"** `mconfig <company>:<app>:<config> get <key> -v`, or
  Templates, section 10.
- **Host, role, zone; per-host values in ZooKeeper** (since 0.9.2): facts, `factory.getFacts()` /
  `mconfig <company>:<app> facts`; assert with `ConfigFactoryBuilder.setFact(ConfigFactKey.ROLE, "billing")` or
  `facts/role=billing` in the component file (not `host`). ZooKeeper reads `<rootPath>/hosts/<host>`; a detected host
  never writes there (not STABLE). Never build host-specific keys or paths by hand
  (`documentation/src/site/markdown/context-facts.md`).
- **Replace hand-written loading, parsing, path search or file watching:**
  `documentation/src/site/markdown/code-improvements.md`, part 1.
- **Single JAR:** merge `META-INF/services`; never `jar-with-dependencies` (Section 2.3).
- **Configure a module (Vault region, AWS region, Kubernetes endpoint):** its bootstrap configuration
  (`vault.properties`, `aws.properties`, …) next to the application's files, never `mconfig.properties`, which holds
  mConfig settings only (`documentation/src/site/markdown/configuring-mconfig.md`).

## 1. Project Overview
**mConfig** is a modular, 10-tier hierarchical configuration library for Java. It is designed to be cross-platform (Linux, Windows, Android, embedded) and agnostic of specific storage backends or formats.

### Core Philosophy
- **Layered Stack**: Configurations are resolved through a stack of layers: `Cache` -> `Sources` (ordered by scope) -> `Defaults`.
- **Scope-Based Priority**: Scopes define precedence (e.g., `POLICY` > `USER` > `PRODUCT`).
- **Separation of Concerns**: Decouples `ConfigStorage` (where it is) from `ConfigFormat` (how it is parsed).
- **Extension Features**: Supports module-specific settings (e.g., `VaultFeatures`) that are decoupled from the core library but still type-safe.
- **Immutability & Safety**: Prefers immutable configuration structures and safe, typed access.
- **Embedded-Friendly**: `mConfigCore` is designed to work even on systems without a traditional filesystem.

---

## 2. Quick Start for Application Developers

### 2.1 Bootstrapping mConfig
The entry point is `ConfigFactoryBuilder`. Use it to configure library features and build a `ConfigFactory`.

`ConfigFactory` is `AutoCloseable` - always use try-with-resources, or call `close()` explicitly.

```java
try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "demoApp").build())
    {
    // Get a configuration handle
    Configuration config = factory.getConfig("network");

    // Read typed values
    int    port = config.getInteger("server/port");
    String host = config.getString("server/host");
    }
```

**Key separator**: use `/` to address hierarchical structure (`server/port`). A dot is *not* a
separator - in flat formats such as `.properties` a dot is a literal part of the key.

Builder methods chain: all `setFeature(...)` variants, `setSchemas()`, `addSource()`,
and since 0.9.0 also `setTestMode()`, `setTestConfigPaths()` and `setTestEnvironment()`
return the builder. Only the static `forbidTestMode()` / `permitTestMode()` return `void`.

### 2.2 Recommended Resource Layout
Place your default configurations and schemas in your Maven/Gradle resource folder:
- `src/main/resources/.config/<company>/<app>/<config>.<ext>`
- `src/main/resources/.config/<company>/<app>/<config>.mconfig-schema.json`

e.g., `src/main/resources/.config/metabit/demoApp/network.properties` and `src/main/resources/.config/metabit/demoApp/network.mconfig-schema.json`.

### 2.3 Module Selection
- `mconfigbasic`: lightweight, purely file-based Java projects. Core, schema, secrets, filesystem, JAR, java-properties, util.
- `mconfigstandard`: cloud-native environments needing environment variables, JSON/YAML/TOML (Jackson), INI, slf4j, or the Windows registry.

**Comments:** mConfig keeps comments and entry order when it writes `.properties`, INI, TOML (`mconfigformattoml`)
and YAML via SnakeYAML. The Jackson modules in `mconfigstandard` drop comments in YAML/TOML files. If a project writes
YAML or TOML that people edit, add `mconfigformatyamlwithsnakeyaml` / `mconfigformattoml` and set
`DISABLED_MODULE_IDS=format-yaml-jackson,format-toml-jackson` in the component file
(`documentation/src/site/markdown/comment-handling.md`). 
Never round-trip a configuration file through
`java.util.Properties.store()` or a data-binding library; that loses comments and order. Use mConfig instead.

Artifact IDs are lowercase; `groupId` is `org.metabit.platform.support.config`.

**Single ("fat") JAR packaging** must merge `META-INF/services` files. Never generate the assembly
descriptor `jar-with-dependencies`; use the merging descriptor, shade's `ServicesResourceTransformer`, or
Shadow's `mergeServiceFiles()` (`examples/snippets.md`, section 1). Unmerged packaging fails at `build()` with
`JAVA_SERVICE_CONFIGURATION_ERROR`, or loses sources silently.

### 2.4 Dependency Versions
Documentation and examples may carry placeholders such as `${mconfig.version}`, or a static
version that has since aged. Do **not** copy either literally into a user's project.

1. Read the actual version from the repository's own `pom.xml`, the user's build file, or the `.m2` cache.
2. Use that version in generated build snippets.
3. If none can be resolved, state so and ask - do not invent a version, and do not carry a
   hardcoded baseline forward from documentation.

---

## 3. Core Concepts

### 3.1 The 10-Tier Scope Hierarchy
Priority from Highest (1) to Lowest (10):
1.  **`POLICY`**: Enforced settings (e.g., GPO).
2.  **`RUNTIME`**: Volatile, in-memory settings (highest normal override).
3.  **`SESSION`**: Environment variables or CLI arguments.
4.  **`USER`**: Personal user settings (e.g., `~/.config/`).
5.  **`APPLICATION`**: App-specific portable root settings.
6.  **`HOST`**: System-wide settings of one application (e.g., `/etc/opt/<company>/<app>/`).
7.  **`CLUSTER`**: Distributed configuration (e.g., ZooKeeper).
8.  **`CLOUD`**: Shared across multiple clusters.
9.  **`ORGANIZATION`**: Settings shared across an organization.
10. **`PRODUCT`**: Hardcoded defaults (from JAR resources).

### 3.2 mConfig Schema
The Schema is a core feature (like the 10-tier hierarchy) that provides type safety, validation, and documentation for configuration entries.

- **Role**: Defines expected keys, their types, default values, and validation rules.
- **Discovery**: on the classpath next to the defaults file, `.config/<company>/<app>/` (also `.config/<app>/`, `.config/`; most specific wins; never another component's directory, since 0.9.0), and in prioritized OS-specific locations (e.g., `/etc/mconfig/schemas`, `~/.config/mconfig/schemas`).
- **Naming**: JSON files named `<config>.mconfig-schema.json`.
- **Shape**: a JSON **array of entry objects**, each carrying its own `KEY`. An object keyed by
  configuration key parses to an *empty* schema without raising an error.
- **Core Fields**: `KEY`, `TYPE`, `DEFAULT`, `DESCRIPTION`, `PATTERN`, `ARITY`, `SECRET`, `MANDATORY`, `FLAGS`, `ON_INVALID` (since 0.9.0).
- **Spelling**: it is `Schema` / `ConfigSchema` / `SCHEMA_*`, never `Scheme`.
- **Flag enforcement**: of the `FLAGS` values, only `MANDATORY` is acted upon today. `READ_ONLY` and
  `WRITE_ONLY` are dropped (not supported; constants deprecated since 0.9.2); `SENSITIVE` is not enforced yet (planned
  for 0.9.3). A schema that uses any of them (or `SECRET` in `FLAGS` without `"SECRET": true`) is refused as a whole.
  Never generate them. A mistyped entry key (`SECERT`) or
  `"SENSITIVE": true` refuses the schema too; own annotations take an `x-` prefix. A schema is a contract, like code.
- **Detailed Documentation**: [Configuration Schemas](documentation/src/site/markdown/configuration-schemas.md).

---

## 4. Application Development Guidelines

### 4.1 Value Access & Conversion
- **Use typed getters**: Prefer `getInteger()`, `getBoolean()`, `getEnum()`, etc. from the `Configuration` facade.
- **Use Features**: Set library-wide settings (core or extension) via `ConfigFactoryBuilder.setFeature()`. Prefer constants (`ConfigFeature.TEST_MODE`, `VaultFeatures.BOOTSTRAP_CONFIG_NAME`) for type safety.
- **Self-configuration is per component**: put library settings into
  `src/main/resources/.config/<company>/<app>/mconfig.properties`; it applies only to factories for that
  company/app. Code wins over the file. The former global `.config/metabit/mConfig/mconfig.properties` is not
  read since 0.9.0 - do not generate it. Module features (`VAULT_…`, `KUBERNETES_…`, `ENVVAR_…`) may be set
  there too (since 0.9.0, through the module descriptors). Use the current feature names; the pre-0.9.0 names
  (`REGISTRY_BASE_PATH`, `AWS_BYPASS_TEST`, `AWS_BOOTSTRAP_CONFIG_NAME`) are removed and ignored as unknown.
- **One module per capability**: never put both Kubernetes modules, or both Windows registry modules, on one class
  path; mConfig then uses neither. If unavoidable, list one by its module ID in `DISABLED_MODULE_IDS`
  (`source-kubernetes`, `source-winregistry-jni`, …; a storage ID such as `kubernetes` does not resolve it).
- **Setting levels**: features marked `CODE_ONLY` (e.g. `ALLOW_MCONFIG_RUNTIME_SETTINGS`,
  `ALLOW_APPLICATION_POLICY_LOCATIONS`) can only be set in code; `COMPONENT` ones (e.g. `TEST_MODE`) also via
  runtime settings or the component file. See `ConfigFeature.SettingLevel` and
  [Config Features](documentation/src/site/markdown/config-features.md#who-may-set-a-feature).
  Since 0.9.0 a feature may also have a `ConfigFeature.SettingOverride`: `USE_MINIMUM` / `USE_MAXIMUM` mean values from
  outside code may only tighten it (e.g. the filesystem module's `FILES_MAX_SIZE`, 16 MiB: lower it anywhere, raise it
  in code only).
- **Module settings live in the module**: a setting only one module reads is defined there, with the module's prefix
  (`FilesystemFeatures` / `FILES_…`, `VaultFeatures` / `VAULT_…`), never in `ConfigFeature`. Since 0.9.2 the
  filesystem settings are `FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES`, `ADDITIONAL_USER_DIRECTORIES`,
  `NO_DEFAULT_DIRECTORIES`, `MAX_SIZE`, `HOST_CREATE_LOCATION`, `SYSTEMD_CONFIGURATION_DIRECTORY`,
  `APPLICATION_DIRECTORY` (the installation's folder for the APPLICATION scope, since 0.9.2); do not generate
  `ConfigFeature.ADDITIONAL_…` or `ConfigFeature.FILE_MAX_SIZE`, and in files use the `FILES_` names (the old ones are
  deprecated aliases until 0.9.10). The JAR module's `JarFeatures.SHARED_LEVEL_APPLICATION_ONLY`
  (`JAR_SHARED_LEVEL_APPLICATION_ONLY`, since 0.9.2, planned default true in 0.9.10) reads the shared class path level
  `.config/<config>.<ext>` from the application's own JAR only; in libraries, put bundled files at
  `.config/<company>/<app>/`, never at `.config/` itself.
- **POLICY locations**: do not register POLICY-scope locations from application code; outside test mode they fail
  unless `ALLOW_APPLICATION_POLICY_LOCATIONS` is set in code.
- **Do NOT parse or validate manually**: mConfig handles conversion, schema-based defaults, and mandatory field validation. 
- **Use mConfig Features**: Always prefer library features (Schemas, `MANDATORY` flags, `DEFAULT` values in JSON) over manual code checks or hardcoded fallbacks.
- **No defaults at the call site**: never generate `properties.get("key", "default")`,
  `getString("key", fallback)` or equivalent. Name, constraints and default value belong in a
  central `ConfigSchema`.
- **Avoid Redundant Fallbacks**: Before implementing patterns like `if (val == null) val = DEFAULT`, verify if mConfig already provides the default via the 10-tier hierarchy or `ConfigFeature` defaults.
- **Settings without effect**: never generate `FALLBACKS_ACROSS_SCOPES`, `WRITE_FALLBACK_ACROSS_SCOPES`,
  `AUTOMATIC_CONFIG_CREATION`, `AUTOMATIC_CONFIG_LOADING` or `CACHE_CONFIGS`; mConfig does not read them (the first
  three: decision in 0.9.4; the last two deprecated, removed in 0.9.3). A read goes through all scopes by itself (restrict it with `getConfigEntryFromFullKey(key, scopes)`); a
  write goes to the scope named and creates the file there (`CREATE_MISSING_PATHS` for missing directories).
- **Defaults**: Do not hardcode defaults in Java. Use Schemas or resource files (Section 2.2).

### 4.2 Error Handling
- **`ConfigException` (Unchecked)**: Thrown for severe issues or logic errors where recovery is impossible (e.g., invalid schema, missing mandatory entry).
- **`ConfigCheckedException`**: Used for operations that might fail due to external factors (e.g., writing to a read-only location).
- **Rule of Thumb**: If the library can fall back to a default (e.g. a schema `DEFAULT`), it returns that. Without one, a missing entry throws `ConfigException`: `EXCEPTION_ON_MISSING_ENTRY` defaults to `true`.

### 4.3 Handling Secrets
Security-relevant, and easy to get subtly wrong. There is no "Secret" entry type - do not invent one.

- **Mark**: set `"SECRET": true` on the entry in its schema.
    - **`"FLAGS": ["SECRET"]` does NOT work.** The flag is never consulted; all secret handling reads
      the separate `SECRET` property. Since 0.9.0 a schema using the flag without `"SECRET": true` is
      refused at load (0.8.15 to 0.8.17 only warned and left the value unprotected).
    - Secrecy may also originate from the source itself (Vault, AWS Secrets Manager, Kubernetes),
      with no schema involved.
- **Retrieve**: use `config.getSecret("key")`, which returns a `SecretValue`.
- **Usage**: access raw data via `getValue()` (bytes; may be the internal array, never modify or keep it) or
  `getChars()` (a new array the caller owns). After use, in `finally`, wipe the `char[]` from `getChars()`
  (`Arrays.fill(chars, '\0')`) **and** call `erase()`; `erase()` does not reach the copies it handed out
  (Templates, section 7). Never map a credential as a plain `String`.
- **Write** (since 0.9.2): `config.put(key, secretValue, scope)`; the entry is secret by its source, mConfig stores a
  copy (erase your own value afterwards). A file keeps no mark: mark the key `"SECRET": true` in the schema to read it
  back as a secret. Binary values cannot be stored in files yet (text formats garble them).
- **Logging**: secret values are automatically redacted (`[REDACTED]`) in logs and `toString()` outputs.
- **Scope of protection**: mConfig prevents *accidental disclosure*. It does not protect secrets in
  process memory (heap dumps, debuggers, same-process code); do not describe it as doing so.
  Wipe-on-close covers in-memory, env-var, Vault, AWS and Kubernetes layers, not file layers yet.
- **Sources**: secret values come from secret stores (what users call *secrets providers*) through opt-in
  *connector* modules: Vault, AWS Secrets Manager, and Kubernetes (API, and mounted Secret volumes through
  `mconfigsourcemountedsecrets`, which it brings along). They deliver whole configurations as storages. Never write
  that mConfig "ships no secrets provider": in the everyday sense these are secrets providers.
  The separate interface for single secrets on request is `ConfigSecretAccess` / `ConfigSecretAccessInstance` (core;
  since 0.9.1, `ConfigSecretsProvider` / `ConfigSecretsInstance` in 0.9.0), contributed by a module through
  `.secretAccess(...)` in its descriptor; the module needs `mconfigsecrets`, which turns secret accesses into storages
  (without it one is refused: `SECRETS_ADAPTER_MISSING`). Applications add an instance with
  `addSource(SourceSpec.of(scope, StorageInstanceSpec.builder("<accessID>")...build(), null))`. No module of mConfig
  implements it yet - do not generate code that assumes one (e.g. an ID "keychain"). The old
  `ConfigSecretsProviderInterface`, `addSecretsProvider()` and `SECRETS_PROVIDER*` settings are removed.
- **Where values may go**: a secret stays intact in its own storage (writing back to the same file
  keeps it), but never goes into another context: `ConfigMapper.saveTo()` leaves it out, CLI and
  tool output show the string marker `[REDACTED]` in every format, and plain text is given out only
  on an explicit single-value request (`mconfig get <key> --reveal`). Use
  `SecretRedaction.isConfidential(entry)` when writing new output paths. Details:
  [Where secret values may appear](documentation/src/site/markdown/secrets-concept.md#where-secret-values-may-appear).
- **`SECRET` vs `SENSITIVE`**: `SECRET` is for cryptographic secrets and credentials; `SENSITIVE`
  is for information that must not become visible where it does not belong, typically personal
  data. Most secrets are also sensitive, rarely the reverse. `SENSITIVE` is **defined but not yet
  enforced** - do not rely on it. Both suppress the *value* only: the storage location of a
  protected entry stays traceable via `getScope()`, `getLocation()` and `getURI()`, deliberately,
  so data remains findable, correctable and erasable.
- **Detailed Documentation**: [Secrets Concept](documentation/src/site/markdown/secrets-concept.md).

### 4.4 Testing (Test Mode)
- **Isolation**: Use `ConfigFactoryBuilder.setTestMode(true)` in tests to bypass actual OS paths and prevent interference with real user data.
- **Test Resources**: Place test-specific configs in `src/test/resources/.config/`.
- **Detailed Documentation**: [Test Mode](documentation/src/site/markdown/test-mode.md).

---

## 5. Design Decisions & Reference

This section applies to mConfig library development, not to the application developer.

Some references below point into the internal `devdocs/` tree. That tree is **not** part of the
public distribution, so it is cited by name rather than linked; if it is not present in your
checkout, the material is unavailable and should not be linked to from public documentation.

### 5.1 Code Style
mConfig uses **Moderate Whitesmiths style**. 
- **Tenet**: Opening and closing braces MUST be in the same column, OR in the same row.
- **Full Rules**: see `devdocs/formatting.md` (internal).
- **Architectural Rationales**: see `devdocs/architectural_rationales.md` (internal) for justifications of specific design patterns (e.g., inner classes) against static analysis tools.

### 5.2 Library Internals
- **Self-Configuration**: mConfig modules MUST use the library's own configuration hierarchy for their internal settings. 
    - **Avoid Direct Access**: Never use `System.getProperty()` or `System.getenv()` directly for module settings, including during bootstrap.
    - **Use mConfig Lookups**: retrieve typed settings through the context handed to `postInit()`.
      Mind which context you get: `ConfigStorageInstance.postInit()` receives a
      `BootstrapConfigContext`, which offers only `getRestrictedConfig(name, scopes)` and
      `getLogger()` - there is no `getFactory()` on it. `ConfigFactoryHook` and
      `ConfigLoggingInterface` still receive a `ConfigFactory`.
    - **Avoid Self-Reads**: a storage module must not read its own not-yet-initialized scope. The
      cloud storages (Vault, AWS, ZooKeeper) restrict themselves to `EnumSet.of(PRODUCT, HOST, USER, APPLICATION)`.
      **Exception: Kubernetes** also reads SESSION and RUNTIME, deliberately. In a pod the environment
      is deployment configuration set by the pod spec, and RUNTIME carries intentional overrides from code;
      neither scope is served by a source depending on the Kubernetes storage, so there is no circular read.
    - **Scope Mapping**: If environment variables or system properties are required, map them to the `SESSION` scope using `mConfig`'s standard providers.
    - **Module Isolation**: Source modules should use separate configuration handles (e.g., `vault`, `aws`, `kubernetes`) and separate files (e.g., `vault.properties`) to maintain modularity. A bootstrap configuration is an ordinary configuration **of the application** (company/app), resolved through the usual layers and storages within the scopes the module reads: bundled defaults (`src/main/resources/.config/<company>/<app>/vault.properties`), host- or user-wide files, other storages, values the application stores for later starts. It is **not** read from mConfig's internal `.config/metabit/mConfig/` namespace, so each component that uses mConfig configures its own modules. Modules read it once, in `postInit()`.
    - **Bootstrap schema** (since 0.9.0): the module declares that configuration with
      `.bootstrapConfig(<PREFIX>BOOTSTRAP_CONFIG_NAME, "/META-INF/mconfig/<module ID>.mconfig-schema.json")` in its
      descriptor; defaults live in that schema, not in code. Connection settings live only there (mConfig settings are
      for module-wide switches: the name, `BYPASS_TEST`, lower-only limits). Keys: no module prefix, `/` for groups,
      camelCase, durations with unit (`pollIntervalMs`). Details: `devdocs/library_development.md` 2.2.1 (internal).
- **No DI Frameworks**: Core avoids Spring/Guice; uses simple Constructor/Builder patterns.
- **Logging**: Uses `ConfigLoggingInterface` (no `System.out`).
    - Text from outside the library (file names, OS- or environment-derived paths, names from remote
      services) goes into messages through `LogSafe.text(value)` (`config.spi`), which escapes
      control, line-separator and bidi characters (CWE-117). Never put outside text into the format
      string of the format variants; pass it as an argument.
- **Formats and storages** (since 0.8.17): `ConfigFileFormatInterface.readStream()` returns a layer
  or throws `ConfigParseException`, never `null`, and does not log. Since 0.9.0 the storage opens the content and
  makes the layer's location (`location.child(format, handle)`); the format parses the stream and reports that
  location as is. `readFile()` is gone. The storage catches the exception and calls
  `ParseProblemReporter.report(...)`, which withholds the parser's text where it may quote a secret value. Never log
  `getParserDetail()` / `getParserCause()` yourself. Contract: `devdocs/library_development.md` 2.3 (internal).
- **Public API only outside core** (since 0.9.0): modules other than `mConfigCore`, main code and tests, never
  import core's `config.impl`, `impl.entry`, `impl.logging` or `source.core`; core does not export them. Use
  `config.interfaces` and `config.spi` (`ConfigToolContexts`, `FactorySettings.of()`, `ConfigLoggers`,
  `ConfigStorageLocations`, `ConfigFactoryDiagnostics.settingsOf()`). `CoreInternalImportsTest` fails the build
  otherwise. If something is missing, discuss a public addition; don't reach into internals.
- **Internal JSON Parsing**: Use mConfig's built-in `JsonStreamParser` (from `mConfigSchema` module) for lightweight internal JSON parsing needs. Avoid adding external dependencies like Jackson if possible.
- **Library Development**: for extending mConfig (new storages/formats), see `devdocs/library_development.md` (internal).

---

## 6. Glossary
Full definitions: `documentation/src/site/markdown/glossary.md`. Use the terms in this sense only.

- **Storage**: a *kind* of place (files, JAR, env vars, Vault). "Source" is the informal word for it
  (`addSource()`, `mConfigSource…`). **Location**: a place within a storage, with a scope.
  **Layer**: the entries read from one location. **Format**: how data is written (YAML, properties).
- **Feature**: an **mConfig setting** (`ConfigFeature`, `VaultFeatures`), controlling the library, not
  the application. In prose say "mConfig setting (feature)"; never "feature" for functionality.
- **Fact** (since 0.9.2): what mConfig finds out, or is told, about its environment (host, zone, role). A feature
  says how mConfig behaves (you set it); a fact says where it is (it finds out). API: `ConfigFacts`, `ConfigFact`,
  `ConfigFactKey`; modules publish through `ConfigFactsPublisher` and key locations with `ConfigStorageLocations.keyed`.
- **Component**: a program or library using mConfig under its own company/app; its **component file** is
  `.config/<company>/<app>/mconfig.properties`. Not the SPI `ConfigFactoryComponent`, which is a
  **factory hook** and is renamed `ConfigFactoryHook` (and `getComponentID()` → `getHookID()`) since 0.9.0.
- **Provider**: the plug-in for one kind of external system, creating or supplying instances
  (Terraform/OAuth sense): storage provider (`ConfigStorageProvider`). The ServiceLoader "service provider" is Java's
  term, not mConfig's. "Secrets provider" is the everyday word for a secret store or its connector; do not use it for
  the interface.
- **Secret store**: external system keeping and guarding secrets (Vault, AWS Secrets Manager, Kubernetes, OS credential
  store, HSM). **Connector**: module giving mConfig access to one. **Direct access**: mConfig reads the secret
  itself, nothing external in between (mounted Kubernetes Secret volumes; planned: Java KeyStore / PKCS#12 files,
  encrypted values); **mediated access**: an external system, library or protocol sits in between and guards the
  secret (Vault, AWS Secrets Manager, Kubernetes API; planned: OS credential stores). **Secret access** (`ConfigSecretAccess`, since 0.9.1): the interface for single
  secrets on request, for either kind; whole configurations use the storage SPI.
- **Module** (since 0.9.0): a JAR announcing itself through `ConfigModuleInterface` / `ConfigModuleDescriptor`;
  not a JPMS module. **Contribution**: one thing a module adds (storage, format, logger, factory hook, …).
  **Capability**: a job only one module may do at a time (e.g. `kubernetes`); it owns a feature prefix.
- **Context**: `ConfigFactoryContext` (at `init`) / `BootstrapConfigContext` (at a storage instance's `postInit`),
  handed to modules during set-up.
- Classes: **`ConfigLocation`** read-only pointer to where configuration comes from (scope, location string, URI);
  **`ConfigStorageLocation`** its SPI subtype for storages and formats (adds storage, opaque handle, format, parent:
  search location vs. layer location; since 0.9.0, replaces `ConfigSource`); **`ConfigLayer`** the data from one
  location, holding its location;
  **`ConfigEntry`** a leaf (value + metadata); **`ConfigFacade`** the `Configuration` API.

---

## 7. Working Protocol

Applies to any agent making changes to mConfig itself.

### 7.1 Analysis First
A request for **analysis**, design discussion, or impact assessment is **NOT** an implicit command
to implement.

1. **Analyze** - work through the issue or feature request properly.
2. **Discuss** - share findings, options and side effects. Ask clarifying questions here.
3. **Approve** - wait for explicit approval of a specific path.
4. **Implement** - change code only after that approval.

### 7.2 Discussion and Inquiry
- **Ask open questions** when architectural implications are unclear.
- **Present options** with pros and cons when several paths are viable (library choice,
  implementation style, data structure).
- **Clarify constraints** rather than assuming project or organizational preferences.
- **No assumptions**: if a requirement is ambiguous, ask before implementing.

### 7.3 Breaking Changes
Changes to file extensions, discovery logic, or public APIs always require explicit confirmation:
they propagate into every project using mConfig. Treat them as a discussion item, never as an
incidental part of a larger change.

### 7.4 Verification
- Prefer specialized file and search tools over general terminal commands.
- `examples/` is **not** in the Maven reactor and is not built by a normal `mvn` run.
  `ExampleSourcesCompileTest` in `integrationtests/integrationtestsBase` compiles it in-process;
  run it after touching example sources.
- Do not add checks that start emulators or runtime environments to the default test lifecycle.
  Keep verification hermetic, or gate it behind a profile.
