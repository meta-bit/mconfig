---
description: "mConfig's consolidated design: layered stack, scopes and priorities, self-configuration, core components, operational modes and security."
---
# 2.8 mConfig Consolidated Design Document

## Overview
mConfig is a modular configuration library for Java, designed for flexibility, 
extensibility, and standardized configuration management 
across different operating systems and environments.
Terms are used as defined in the [Glossary](glossary.md).

### Multi-Platform and Environment Portability Goal
While the primary implementation is in Java, mConfig is designed 
with future ports to other languages (e.g., C, Rust, Python) and varied deployment environments in mind.
- **Abstraction over Platform Specifics**: Core logic (in `mConfigCore`) MUST 
remain agnostic of specific packaging formats (like JARs) or environment-specific APIs (like Java ClassLoaders).
- **Embedded and Filesystem-less Systems**: mConfigCore is designed to be fully functional on embedded systems where a traditional filesystem might be absent. 
  - **No Filesystem Assumption**: Core logic MUST NOT assume the presence of a filesystem or writeable persistent storage. 
  - **Modular IO**: All filesystem-specific operations (like reading/writing configuration files or exporting schemas to local storage) are isolated in separate modules (like `mConfigSourceFilesystem`).
  - **Plugin-based Initialization**: Administrative tasks requiring filesystem access (e.g., auto-exporting schemas) use the `ConfigFactoryHook` SPI, ensuring they only run if the relevant modules are present.
- **Module Isolation**: Platform-specific logic (e.g., scanning Java classpath for resources) must be isolated in dedicated modules (like `mConfigSourceJAR`).
- **Standardized Interfaces**: Use generic interfaces for discovery and storage
to ensure that the core behavior can be mirrored in other language environments
without significant architectural changes.

### Core Architectural Principle: Layered Stack
Configurations are resolved through a stack of layers, prioritized by scope specificity.
**Cache (optional) -> Found Sources (ordered by scope) -> Defaults**

## Scopes and Priority
Scopes define the visibility and precedence of configuration data.

| Scope        | Description                                                       | Priority    |
|--------------|-------------------------------------------------------------------|-------------|
| POLICY       | Enforced policy settings (e.g., GPO), overriding everything else. | 1 (Highest) |
| RUNTIME      | Volatile, in-memory settings for the current process.             | 2           |
| SESSION      | Specific to the current user session or working directory.        | 3           |
| USER         | Personal settings for the current user (e.g., `~/.config/`).      | 4           |
| APPLICATION  | Settings specific to the application installation/portable root.  | 5           |
| HOST         | System-wide settings (e.g., `/etc/opt/<company>/<app>/`, `%ProgramData%\<company>\<app>`, HKLM). | 6           |
| CLUSTER      | Settings for a cluster of hosts.                                  | 7           |
| CLOUD        | Cloud-based configurations, shared across multiple clusters.      | 8           |
| ORGANIZATION | Settings shared across an organization/licensee.                  | 9           |
| PRODUCT      | Hardcoded defaults provided by the application or modules.        | 10 (Lowest) |

**Tie-breaking within the same scope:** Later-added layers take precedence over earlier-added ones.

### Storage Type Priority
Within one scope, storages are ranked by their **storage category** (since 0.9.0), which each storage declares in
its module descriptor:
`IN_MEMORY` > `SECRET_STORE_LOCAL` > `SECRET_STORE_SHARED` > `DEPLOYMENT` > `LOCAL` > `SHARED` > `BUNDLED`.
Ties within a category go by storage ID (`String.compareTo`, the first ranks higher); instances of one storage keep
their configured order; among locations of equal rank, the one added later wins.

Core keeps the order of the categories in its own table (`StorageOrder`), never from `Enum.ordinal()`, so
categories can be added or split without recompiling modules.

`STORAGE_TYPE_PRIORITIES` (list of IDs; an entry also covers the IDs it prefixes up to a `-` or `.`), if set, ranks
before the categories; storages it does not name follow in category order. `STORAGE_TYPE_ALLOW_ALL_STORAGES=false`
restricts the factory to the storages that list covers.

Table, reasons (secret stores above deployment) and the changes from 0.8:
[How it works, default scope and source hierarchy](how-it-works.md#default-scope-and-source-hierarchy).

## Self-Configuration
mConfig supports "self-configuration" to allow the library to configure 
its own behavior using the same discovery mechanisms it provides to applications.

### Library Self-Configuration (ConfigFactorySettings)
During `ConfigFactoryBuilder.build()`, mConfig core (`SelfConfigurator`) reads the component file
`.config/<company>/<application>/mconfig.properties` (without a company: `.config/<application>/mconfig.properties`)
for the company and application the factory is built for.

*   **Per component**: an application often contains several components that use mConfig, each with its own
factory. The file is bound to company and application, so each component configures only itself and does not
change the behaviour of the others.
*   **Precedence**: code (`setFeature()`) > runtime settings (if delegated) > component file.
A file only fills in features that are not set yet.
*   **Setting levels**: features marked `CODE_ONLY` (e.g. `ALLOW_MCONFIG_RUNTIME_SETTINGS`,
`ALLOW_APPLICATION_POLICY_LOCATIONS`) are refused; `COMPONENT` features (`TEST_MODE`, `TESTMODE_DIRECTORIES`,
`PERMIT_TEST_MODE`) are allowed. File-set test mode is logged as a WARNING with the file's location.
*   **Timing**: before the test-mode gates and before storage discovery, so `forbidTestMode()` and
`PERMIT_TEST_MODE` cover file-set test mode, and storage settings take effect.
*   **Format**: Standard Java `.properties` format only.
Keys (ignoring case) are matched against registered feature names.
*   **Disabling**: enabled by default; disable with `ConfigFeature.ENABLE_SELF_CONFIGURATION = false` in code.
*   **Former global file**: `.config/metabit/mConfig/mconfig.properties` applied to every factory in the process
and could not be attributed to a component. Not read since 0.9.0; a copy on the classpath gets a WARNING.

See [Config Features](config-features.md#self-configuration-per-component).

### Networked Source Self-Configuration
Networked sources (like ZooKeeper) can also retrieve their own connection settings (connect string, root path, etc.) from previously loaded layers (e.g., JAR defaults or local filesystem overrides).

**Resolution Order during Startup:**
1.  **Library Self-Configuration**: runtime settings, then the component's `mconfig.properties` (see [Library Self-Configuration](#library-self-configuration-configfactorysettings)) populate `ConfigFactorySettings`; then the test-mode gates are evaluated.
2. **Core Discovery**: Modules (Storages, Formats) and `ConfigFactoryHook`s are identified.
3.  **Local Source Initialization**: the instances of the local storages (`JARConfigSource`, `FileConfigStorage`, …)
    are initialized in storage order (category rank, `STORAGE_TYPE_PRIORITIES`, storage ID) and return their default
    locations.
4.  **Networked Source Initialization**:
    - In `postInit(BootstrapConfigContext)`, the ZooKeeper instance reads its own configuration (default name:
      `"zookeeper"`) through `getRestrictedConfig("zookeeper", PRODUCT, HOST, USER, APPLICATION)`, so not from the
      scopes it serves itself.
    - If settings are found in JAR defaults or local files, it connects; the factory then takes its locations
      (e.g. `CLUSTER`, `ORGANIZATION`) from `getPostInitLocations()`.
    - If settings are missing, it remains inactive (zero-config support).
5.  **2-Phase Post-Initialization**: 
    - `postInit` is called for all `ConfigStorageInstance` (with a `BootstrapConfigContext`), `ConfigFactoryHook` and `ConfigLoggingInterface` objects (with the `ConfigFactory`), once each. Secrets providers take part as storages, through the secrets adapter of `mConfigSecrets`.
    - **Execution Order**:
        1.  **`ConfigStorageInstance`**: Storage instances get the first chance to configure themselves, in storage order (category rank, `STORAGE_TYPE_PRIORITIES`, storage ID).
        2. **`ConfigFactoryHook`**: General administrative components (e.g., the schema exporter) run next.
        3.  **`ConfigLoggingInterface`**: The final step, allowing the logger to refine its configuration using all other components.
    - This allows modules to perform complex self-configuration (e.g., obtaining credentials from an already initialized secret provider) or administrative tasks (e.g., auto-exporting schemas, refining remote logging endpoints) using the fully functional `ConfigFactory`.
6.  **Finalization**: The factory is ready, including any successfully activated networked layers.

See [ZooKeeper Example](examples/zookeeper.md) for detailed configuration snippets.

## Core Components

### ConfigFactory
The main entry point. It manages the `ConfigSearchList` and instantiates `Configuration` objects.

### ConfigSearchList
A prioritized list of search locations defining where the library should look for configurations.

### ConfigLocation & ConfigStorageLocation
- **ConfigLocation**: the public, read-only view of *where* configuration comes from: scope, location string, URI.
  Handed to update listeners and returned by `getSearchList()`, `getSourceLocations()` and `ConfigEntry.getLocation()`.
- **ConfigStorageLocation** (SPI, since 0.9.0; replaces `ConfigSource`): adds the storage, its opaque handle and the
  format, for storages and formats. One type covers two levels, linked by `getParent()`: a *search location* in the
  search list, and a *layer location* for the place one layer was read from. A `ConfigLayer` holds its location;
  an entry's metadata holds its layer.

### ConfigStorage
Provides low-level access to data (e.g., `FileConfigStorage`, `WindowsRegistryConfigSource`, `EnvVarConfigStorage`).

### ConfigFormat
Parses and writes data in specific formats (e.g., `Properties`, `JSON`, `YAML`, `TOML`, `JSON5`, `INI`).
For storages that hold configurations as blobs (files, JAR resources, ZooKeeper nodes), the format
reads the blob and creates the `ConfigLayer`.

A format is a helper of the storage that found the content: the format knows the syntax, the storage
the context (configuration, schema, whether the location is a secret store). Since 0.8.17 a format
returns a layer or throws `ConfigParseException`; it does not log parse problems itself. The storage
catches the exception and hands it to core's `ParseProblemReporter`, which decides whether the
parser's own text may be shown (see [Logging: parse errors](logging.md#parse-errors)).

### ConfigLayer
The concrete data read from one `ConfigLocation`, mapped to hierarchical keys (e.g., `database/host`) and
`ConfigEntry` objects. For blob-like storages (files, ZooKeeper BLOBs, JAR resources) a format produces it;
storages with structured data of their own (Windows registry, environment variables, Vault) produce it themselves.

### ConfigEntry
A leaf node in the configuration tree, containing the value and metadata (like the source location).

## Operational Modes

### TEST_MODE
- Bypasses standard OS locations.
- Uses only explicitly provided test paths (via `TESTMODE_DIRECTORIES` feature) and standard test resources.
- `TESTMODE_DIRECTORIES` entries support the `SCOPENAME ":" PATH` format.
- Prevents tests from interfering with or relying on actual user configurations.
- **Security**: Employs a two-tier gate system (Global Static Gate + Instance Dynamic Gate). `PERMIT_TEST_MODE` defaults to `true` ("Productive by Default") but can be locked down per instance.

### ADDITIONAL_DIRECTORIES
- `FILES_ADDITIONAL_RUNTIME_DIRECTORIES` and `FILES_ADDITIONAL_USER_DIRECTORIES` (settings of the filesystem module,
  `FilesystemFeatures`) allow adding custom search paths at runtime.
- Support the `SCOPENAME ":" PATH` format, allowing paths to be assigned to another scope than their default scope.
  **Exception: POLICY.** In productive mode a `POLICY:` entry fails with a `ConfigException` unless the application
  set `ALLOW_APPLICATION_POLICY_LOCATIONS` in code. The same guard applies to a secret access instance with scope POLICY
  and to POLICY sources added with `ConfigFactoryBuilder.addSource()`. Storages' own, OS-derived POLICY locations are
  not affected. See [Config Features](config-features.md#policy-locations-registered-by-the-application).
- Prepended to the search list of their respective scope, ensuring they take precedence over default locations.

### SERVICE-mode (Auto-refresh & Monitoring)
- If enabled, every access re-checks the search list for new or updated configuration files.
- Recommended to be used with a **Cache Layer** to mitigate performance overhead.
- Cache entries should have a configurable TTL (Time-To-Live).
- **Monitoring Support**: `Configuration` supports the `subscribeToUpdates(Consumer<ConfigLocation>)` mechanism. 
  This is used by the `monitor` CLI command to provide real-time reporting of changes.

### Self-Configuration Security
Self-configuration (see [Library Self-Configuration](#library-self-configuration-configfactorysettings)) automatically applies settings from the classpath. In environments where the classpath might contain untrusted JARs, this feature can be disabled:
```java
ConfigFactoryBuilder.create("metabit", "APP")
    .setFeature(ConfigFeature.ENABLE_SELF_CONFIGURATION, false)
    .build();
```
Disabling self-configuration ensures that the `ConfigFactory` starts with only the settings explicitly provided in code, preventing "configuration injection" via the classpath.

Independently of this switch:
- a component file applies only to its own company and application, and code always wins over it;
- no file can set `CODE_ONLY` features (e.g. `ALLOW_MCONFIG_RUNTIME_SETTINGS`, `ALLOW_APPLICATION_POLICY_LOCATIONS`);
- refused entries are ignored with a WARNING; file-set test mode is logged as a WARNING with the file's location.

See [Who may set a feature](config-features.md#who-may-set-a-feature).

## Reading and Writing

### Reading
- Sequential search from most specific to least specific scope.
- Value conversion (String to Integer, Boolean, etc.) is handled at the `Configuration` facade level.

### Writing
- **Direct Write**: Attempt to write back to the `ConfigLocation` where the entry was found.
- **Scope-based Write**: Specify a scope for the write operation.
- **Write Fallback (Fall-forward)**: If writing to the preferred location fails, attempt to write to a more specific scope (e.g., if HOST is read-only, write to USER).
- **Write Cache**: Optional layer that buffers writes until a `flush()` is called.

## Security and Secrets
mConfig provides specialized handling for sensitive data (API keys, passwords, certificates).

### Secret Entries
- Sensitive data should be handled via `SecretValue` and `SecretConfigEntryLeaf`.
- Values are obfuscated in memory (`char[]` or `byte[]` instead of `String` where possible).
- `toString()` implementation of secret entries is automatically redacted (`[REDACTED]`).
- `ConfigFacadeImpl.getSecret(key)` is the preferred API to retrieve a `SecretValue`.

### Schema-Driven Secrets
A `ConfigEntry` is treated as a secret if its `ConfigEntrySpecification` (from a `ConfigSchema`) has the `SECRET` flag set.
- `ConfigEntryFactory` automatically creates a `SecretConfigEntryLeaf` if the schema marks the key as a secret.
- **Intelligent Type Selection**: When creating a secret entry, the factory chooses a `SecretType` (e.g., `PLAIN_TEXT` vs `SYMMETRIC_KEY`) based on the requested `ConfigEntryType`.

### Secret Stores and Secret Access
Terms as in the [Glossary](glossary.md): a *secret store* (commonly *secrets provider*) keeps secrets and
guards access to them; a *connector* module gives mConfig access to it over its protocol or library (*mediated
access*). With *direct access*, mConfig reads the secret itself, with nothing external in between (mounted Kubernetes
Secret volumes; planned: Java KeyStore / PKCS#12 files, encrypted values).

How a module delivers secrets is a separate question:
- **Whole configurations** go through the storage SPI. The connectors for HashiCorp Vault, AWS Secrets Manager and
  Kubernetes Secrets work this way; their entries arrive marked secret.
- **Single secrets on request** (an OS credential store, a KMS, an HSM, a key store file) go through
  `ConfigSecretAccess` and `ConfigSecretAccessInstance` (since 0.9.1; `ConfigSecretsProvider` /
  `ConfigSecretsInstance` in 0.9.0), contributed through the module descriptor (`.secretAccess(...)`; needs
  `mconfigsecrets`, which presents each one as a storage provider). No module of mConfig uses it yet.
  - Its instances start with the factory, like storage instances.
  - `defaultInstances()` and `open()` receive a `BootstrapConfigContext`, through which the module reads its own
    bootstrap configuration from the scopes already available (e.g., the address of its secret store from a local
    file).

## Format Specifics

### Java .properties
- Flat key-value pairs. Trims whitespace.
- Supports multi-line values with `\`.

### JSON / JSON5
- Toplevel must be an Object or Array.
- JSON5 adds support for comments, trailing commas, and unquoted keys.

### YAML
- Supports hierarchical structures.
- Implementation must ensure secure parsing (avoiding arbitrary command execution). The SnakeYAML module composes
  nodes only and uses `SafeConstructor`; content with global tags (`!!java.…`, `!!javax.script.…`) is refused as a
  parse error.
- Read and written as UTF-8 (UTF-16/32 by byte order mark), whatever the platform charset.

### INI
- Section-based (`[section]`).
- Hierarchical keys can be mapped to sections using `/` (e.g., `[first/second]`).
- Read and written as UTF-8, whatever the platform charset; a leading byte order mark is ignored.
- Strict since 0.9.0: a line that is not blank, a comment (`;`, `#`), a `[section]` header or `key=value` makes the
  whole file invalid (unclosed section header, line without `=`, empty key). The storage logs a WARNING with the
  line number and continues without that file; the line's content is never logged.
- Values in double quotes, git-config style (since 0.9.0): `key = "line one\nline two"`. Inside quotes `\n`, `\r`,
  `\t`, `\"` and `\\` are escapes, other backslashes stay as written; `;` and `#` are text; spaces are kept, not
  trimmed. After the closing quote only an inline comment may follow; a missing closing quote or other text after it
  makes the file invalid. Unquoted values are read as before (an inline comment starts at `;` or `#` after a space;
  quotes and backslashes are plain text). mConfig writes a value in quotes only where the plain form would not read
  back equal: line breaks and other control characters, leading or trailing spaces, a leading `"`, `;` or `#`, a `;` or
  `#` after a space.

### Writing Priorities
When writing to a configuration (e.g., via `put`), mConfig applies the following priorities within the requested scope(s):

1. **Priority 1: Update Existing Entry.** The highest-priority writeable layer in the scope that already contains the key is updated.
2. **Priority 2: Add to Existing Layer.** If the key is new to the scope, it is added to the highest-priority writeable layer already instantiated in that scope.
3. **Priority 3: Create New Layer.** If no writeable layers exist for the scope, mConfig attempts to create a new one using the prioritized `ConfigStorage` and `ConfigFormat` settings.

Writes are strictly scope-isolated: a write that is not possible in its scope is refused, not moved to another one
(`WRITE_FALLBACK_ACROSS_SCOPES` is not read). The scope-set variant `put(key, value, scopes)` writes to the
highest-priority scope of the set; it does not try the others. Whether it should is decided with the write side in
0.9.4 (MLIB-200). `findWriteTarget(key, scope)` tells beforehand where a write would go; what to do about a refused
write: [When a write is refused](writing-configurations.md#when-a-write-is-refused).

## BLOBs (Binary Data)
mConfig supports Binary Large Objects (certs, licenses, keys) in two distinct ways:

### Hierarchical BLOBs (Keyed Leaves)
In hierarchical formats like JSON and YAML, binary data can exist as a leaf node with a specific key (e.g., `server/certificate`).
- **YAML**: Native support via the `!!binary` tag.
- **JSON**: Supported via Base64 encoding. If a `ConfigSchema` marks a key as `BYTES`, the JSON format will automatically decode the Base64 string into a `BlobConfigEntryLeaf`.
- These entries are part of the regular configuration tree and can be accessed via `getValueAsBytes()`.

### Flat BLOBs (Opaque Files)
Entire files can be treated as a single binary blob using the `FileRawBinaryFormat` (extension `.bin`).
- These are **opaque** and have no internal structure.
- The entry is always accessed using the empty string key (`""`).
- Requesting any other key from a flat binary layer will return `null`.

## Crypto Library Interaction
mConfig is designed to work seamlessly with standard Java crypto libraries (JCE) and third-party libraries like BouncyCastle.

- **JCE Integration**: `SecretValue` can store raw bytes of `PrivateKey`, `PublicKey`, or `SecretKey`. Conversion typically involves `key.getEncoded()`.
- **BouncyCastle**: Can be used to process `SecretValue` contents (e.g., parsing a PEM-encoded certificate stored as a `BYTES` entry).
- **Test Strategy**: Integration tests (`SecretsJCETest`, `SecretsBCTest`) verify that low-level binary secrets are preserved exactly as they move through the configuration stack.

## Configuration Schemas
Configuration Schemas define the contract for a set of configuration entries, specifying keys, types, defaults, and validation rules.

See the detailed **[Configuration Schemas](configuration-schemas.md)** for information on:
- Schema structure and properties
- Future-proofing with the `MANDATORY` block
- JSON format variants
- Discovery and registration via `ConfigSchemaRepository`

### Discovery and Precedence
Schemas are automatically discovered from the classpath (specifically within `.config/` directories) if the `JARConfigSource` is active.

- **Unified Discovery:** Discovery is performed across all classpath resources, including both `main` and `test` resource directories.
- **Precedence:** If multiple schema files for the same configuration name are discovered, a "Last-One-Wins" strategy is applied based on the order returned by the `ClassLoader`. In typical development environments (Maven/Gradle), this means production resources might overwrite test resources if they appear later in the classpath enumeration.
- **Scope Agnosticism:** Unlike configuration data (layers), schemas are not scope-isolated in `TEST_MODE`. Production schemas are always loaded to ensure a consistent contract.

### Discovery and Binding Flow (Mermaid)
The following diagram illustrates how schemas are discovered by storages, registered in the factory, and finally bound to configuration instances.

```mermaid
sequenceDiagram
    participant S as ConfigStorage (e.g. JAR)
    participant C as ConfigFactoryInstanceContext
    participant F as ConfigFactory
    participant L as LayeredConfiguration
    participant DL as DefaultLayer

    Note over S, C: Discovery Phase (during Storage.init)
    S->>C: registerDiscoveredSchema(name, json)
    
    Note over C, F: Registration Phase (during Factory.init)
    F->>C: getDiscoveredSchemas()
    F->>F: addConfigSchema(name, schema)
    
    Note over F, L: Binding Phase (during factory.getConfig)
    F->>L: instantiate with matching schema
    L->>DL: transferDefaults(schema)
```

### Layered Configuration (Mermaid)
```mermaid
%%{init: {'theme':'neutral'}}%%
erDiagram
    Configuration ||--|| BasicConfiguration : "facade for"
    BasicConfiguration ||--|| LayeredConfiguration : "implemented by"
    LayeredConfiguration ||--o| CacheLayer : "at top"
    LayeredConfiguration ||--o{ ConfigLayer : "stacked in the middle"
    LayeredConfiguration ||--|| DefaultLayer : "at bottom"
    LayeredConfiguration ||--o| ConfigSchema : "bound to"
    ConfigSchema ||--|| DefaultLayer : "populates"
    ConfigSchema ||--o{ ConfigEntrySpecification : "contains"
    ConfigEntry }|--o| ConfigEntrySpecification : "validated by"
    ConfigLayer }|--|| ConfigScope : "belongs to"
    ConfigLayer ||--|| ConfigStorageLocation : "read from"
    ConfigStorageLocation }o--|| ConfigStorage : "how to access"
    ConfigLayer }o--o| ConfigFormat : "maps paths to entries"
```

## Extending mConfig
### Adding New Storages
This is intended for library maintainers extending mConfig with new backends (e.g., databases, cloud stores).

When implementing a new `ConfigStorage`:

1.  **Module Creation**: Create `mConfigSource<Name>` module with a `ConfigStorageProvider` and a `ConfigStorageInstance` (for a storage with one instance and no parameters, `SingleInstanceStorageProvider` replaces the provider class); contribute it with `.storage(id, category, supplier)` in the module descriptor.
2.  **getDefaultLocations()**: Return the instance's locations, made by `ConfigStorageLocations.of(scope, storage, format, handle)` (`config.spi`) for scopes/formats/paths; locations below them come from `child()` / `derive()`. The factory sorts them into the search list; do not register them in `init()`.
3.  **Read Layers**: In `updateConfigurationLayers`, load/parse entries into `LayeredConfiguration`.
4.  **Classpath Order**: Auto-discovered; control via `ConfigFeature.STORAGE_TYPE_PRIORITIES`.
5.  **Testing**: Add unit/integration tests; verify with full `mvn clean test`.

Examples: `FileConfigStorage`, `JARConfigSource`, `WindowsRegistryConfigSource`.

In case a specific config format is to be supported as well, it can go into the same module.

### Adding New ConfigFeatures
This is not for library consumers; only project owners should need to perform this step.

When adding a new constant to the `ConfigFeature` enum in `mConfigCore`, or to a module-specific features class, you MUST perform the following steps to ensure technical consistency and avoid runtime errors:

1.  **Constant Definition**: Add the new constant to the `ConfigFeature` enum or create a new `ConfigFeatureInterface` instance.
2.  **Type Initialization**: You MUST assign a `ValueType` to the `valueType` field (or return it via `getValueType()`).
    *   Example: `MY_FEATURE.valueType = ValueType.STRING;`
3.  **Default Values (Optional)**: If the feature should have a default value, assign it to the `defaultValue` field in the same `static` block.
    *   Example: `MY_FEATURE.defaultValue = Boolean.TRUE;`
4.  **Verification**: Run the `ConfigFeatureTypesTest` unit test to ensure that all features have a valid type assigned. A missing type will cause a `NullPointerException` when the feature is accessed via `ConfigFactorySettings`.

## Best Practices

### Classpath Layout
- **Production Defaults**: `src/main/resources/.config/&lt;company&gt;/&lt;app&gt;/&lt;config&gt;.&lt;ext&gt;` (JARConfigSource).
- **Test Mode**: `src/test/resources/.config/&lt;company&gt;/&lt;app&gt;/` + `config/{SCOPE}` (overrides project).
- **Schemas**: Same path + `.mconfig-schema.json`.

### Logging
- Implement `ConfigLoggingInterface` for structured logs (SLF4J/JUL/Logback).
- **Avoid**: `System.out.println` (blocks UI/threads).
- Secrets auto-redacted.

### Secrets Handling
- Retrieve: `SecretValue sv = config.getSecret(key)` (schema-marked SECRET).
- Use: `byte[] data = sv.getValue()`; `sv.erase()` post-use (secure wipe).
- Storage: Formats preserve `SecretValue`; logs masked.

See [Handling Secrets](handling-secrets.md).