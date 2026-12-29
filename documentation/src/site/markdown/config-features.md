---
description: "Reference of all mConfig settings (features): setting them in code, component files or at runtime, who may set which, and module settings."
---
# 4.2 Config Features

ConfigFeature flags tune how a ConfigFactory is built and how it behaves.
Set them on the ConfigFactoryBuilder before calling `build()`.

A feature is an **mConfig setting**: it controls mConfig itself, not your application's configuration.
Rule of thumb: a feature says how mConfig should behave (you set it); a fact says where mConfig is
(it finds out). Facts have their own API, `setFact()` and `getFacts()`, and their own `facts/<key>` entries in the
component file; see [Context Facts](context-facts.md). Three features are facts in disguise since 0.5.x:
`HOSTNAME`, `CURRENT_USER_ID` and `CURRENT_PLATFORM_OS`. **They are deprecated since 0.9.2** and removed by 0.9.10:
they read the facts (`host`, `user`, `os`), and set in code they assert the fact (`setFact()` wins); the component file
cannot set `HOSTNAME`. Use `getFacts()` and `setFact()` instead (steps: [migration guide](migrating-to-0-9.md#changes-in-092)).
`COMPANY_NAME`, `APPLICATION_NAME` and `SUB_PATH` stay features: you choose them, mConfig does not find them out.

mConfig uses a two-tier system for features:
1.  **Core Features**: Standard settings defined in the `ConfigFeature` enum (e.g., `TEST_MODE`, `LOGLEVEL_NUMBER`).
2.  **Extension Features**: Module-specific settings (e.g., `VaultFeatures.BOOTSTRAP_CONFIG_NAME`) that are automatically registered when the module is on the classpath.

Example using both:
```java
ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("ACME", "ourApp")
        // Core features (using enum)
        .setFeature(ConfigFeature.ALLOW_MCONFIG_RUNTIME_SETTINGS, true)
        .setFeature(ConfigFeature.EXCEPTION_ON_MISSING_ENTRY, false)
        // Extension feature (using module-specific class)
        .setFeature(VaultFeatures.BOOTSTRAP_CONFIG_NAME, "custom-vault");
```

## Setting features by name

Features can be set by their string names, case-insensitively. This is particularly useful if you want to avoid a
compile-time dependency on a specific extension module:

```java
// Using a string key for a core feature
builder.setFeature("ALLOW_MCONFIG_RUNTIME_SETTINGS", true);

// Using a string key for an extension feature
builder.setFeature("VAULT_BOOTSTRAP_CONFIG_NAME", "custom-vault");
```

Module features are registered at the start of `build()`, from the descriptors of the modules on the class path
(`ConfigModuleInterface`, since 0.9.0). A value set by name before that is converted then; a name that no core
feature and no module defines is ignored, with a WARNING when it comes from a component file.

Each factory keeps its own catalogue of the features it knows: core's, and those of the modules it accepted. A
refused or disabled module's features are unknown to that factory. The static `ConfigFeatureRegistry` is
deprecated since 0.9.0 (removal in 0.9.10); it held the features of every module any factory in the process had
seen.

## Module features, capabilities and conflicts

Each module names the features it defines in its **module descriptor**. Since 0.9.0 a module feature can therefore
be set in the component file and through runtime settings like a core feature, whether or not the module's classes
were loaded before. Its setting level is checked the same way.

A module declares the **capabilities** it takes: jobs only one module may do at a time, each with a feature-name
prefix that starts all the module's feature names (`VAULT_`, `KUBERNETES_`, `WINDOWS_REGISTRY_`, `FILES_`). Two modules
doing the same job share the capability, e.g. `mConfigSourceKubernetes` and `mConfigSourceKubernetesFabric8`
(`kubernetes`), or `mConfigWinRegistry` and `mConfigWinRegistryJNI` (`windows-registry`).

- **Both on the class path:** mConfig uses **neither**, logs a WARNING that names the fix, and records a
  `SOURCE_UNAVAILABLE` event. Remove one of them, or list one by its **module ID** in `DISABLED_MODULE_IDS`, e.g.
  `DISABLED_MODULE_IDS=source-kubernetes` to use `mConfigSourceKubernetesFabric8`. A storage ID (`kubernetes`)
  does not resolve the conflict: it switches off only that storage, and both modules stay refused.
- **`DISABLED_MODULE_IDS`** takes module IDs as well as storage and format IDs. A module ID is the JPMS module name
  without `metabit.mconfig.`, dots turned into hyphens: `source-vault`, `source-aws`, `source-envvar`,
  `source-zookeeper`, `source-kubernetes`, `source-kubernetes-fabric8`, `source-winregistry`,
  `source-winregistry-jni`, `format-yaml-jackson`, … Disabling a module leaves out all its contributions (storages,
  formats, loggers, factory hooks, secret accesses); disabling a storage or format ID only that one. Core
  (`core`) can't be disabled. The capability-conflict WARNING names the IDs to use.
- **Rule violations** (a feature outside the module's prefix, a prefix overlapping another module's, a core feature
  name, two modules defining one feature differently) make mConfig refuse the module concerned, with a WARNING.
  `build()` does not fail on them.

The terms are defined in the [Glossary](glossary.md).

Notes:
- Booleans default to `false` unless a default is explicitly listed below.
- Extension features are only available when the corresponding module is on the classpath.
- Runtime environment variables can override a subset of settings if
  `ALLOW_MCONFIG_RUNTIME_SETTINGS` is enabled. See "Runtime overrides" below.
- Security-relevant features can only be set in code, or by the component itself.
  See "Who may set a feature" below.

## Self-configuration per component

An application often contains several components that use mConfig, each building its own
`ConfigFactory` with its own company and application name. Each component can ship its own settings
as a classpath resource:

```
src/main/resources/.config/<company>/<application>/mconfig.properties
```

(without a company name: `.config/<application>/mconfig.properties`). Keys are feature names, values are
strings; lists are comma-separated:

```properties
COMMENTS_READING=true
FILE_FORMAT_READING_PRIORITIES=YAML,properties
```

The file applies **only** to factories created with that company and application name, so a component
configures itself without changing the behaviour of the other components or of the main application.

Precedence, highest first: **code** (`setFeature()`), **runtime settings** (if delegated, see below),
the **component file**. A file only fills in features that are not set yet.

Self-configuration is read during `build()`, before the test-mode gates are evaluated. Switch it off with
`ConfigFeature.ENABLE_SELF_CONFIGURATION=false` (in code).

**Removed in 0.9.0: the global file** `.config/metabit/mConfig/mconfig.properties`. It applied to every factory in
the process and could not be attributed to a component. It is no longer read; each copy found on the classpath is
reported with a WARNING naming its location. Move its settings to the component file.

## Who may set a feature

Features reach the `ConfigFactory` through these channels:

| Channel                | How                                                                                       | Who decides                                     |
|------------------------|-------------------------------------------------------------------------------------------|-------------------------------------------------|
| **Code**               | `ConfigFactoryBuilder.setFeature()`                                                       | the component (or application)                  |
| **Delegated**          | runtime settings: `MCONFIG_RUNTIME_*` environment variables, `-Dmconfig.runtime.*` system properties | whoever starts the process, after the component enabled `ALLOW_MCONFIG_RUNTIME_SETTINGS` in code |
| **Component file**     | `.config/<company>/<application>/mconfig.properties` on the classpath                     | the component's author                          |

Each feature has a **setting level** (`ConfigFeatureInterface.getSettingLevel()`) that says which
channels may set it:

| Level       | Code | Delegated | Component file |
|-------------|:----:|:---------:|:--------------:|
| `CODE_ONLY` | yes  | no        | no             |
| `COMPONENT` | yes  | yes       | yes            |

A channel that may not set a feature ignores the value and logs a WARNING. Most features are `COMPONENT`;
module-specific features are `COMPONENT` unless the module says otherwise. (The level `ANY`, which also allowed the
former global file, is removed in 0.9.0.) The restricted ones:

| Feature                              | Level       | Why                                                                          |
|--------------------------------------|-------------|------------------------------------------------------------------------------|
| `ALLOW_MCONFIG_RUNTIME_SETTINGS`     | `CODE_ONLY` | it *is* the delegation to the environment; that is a decision for code       |
| `ENABLE_SELF_CONFIGURATION`          | `CODE_ONLY` | a file cannot decide whether files are read                                  |
| `ALLOW_APPLICATION_POLICY_LOCATIONS` | `CODE_ONLY` | see [POLICY locations](#policy-locations-registered-by-the-application)      |
| `FILES_NO_DEFAULT_DIRECTORIES` (filesystem module) | `CODE_ONLY` | it leaves out the POLICY directories too                       |
| `TEST_MODE`                          | `COMPONENT` | each component is responsible for its own test mode                          |
| `TESTMODE_DIRECTORIES`               | `COMPONENT` | belongs to test mode                                                         |
| `PERMIT_TEST_MODE`                   | `COMPONENT` | belongs to test mode; code wins, so a file cannot undo a lockdown set in code |
| `ALLOW_INCOMPLETE_SERVICE_REGISTRATION` | `COMPONENT` | a component accepts its own packaging fault, not every component's      |
| `LOG_PARSE_ERROR_DETAILS`            | `CODE_ONLY` | may put secret values into the log; an explicit decision of the developer     |
| `LENIENT_BOOLEAN_CONVERSION`         | `COMPONENT` | how a component reads its own files, not every component's                   |
| `EXCEPTION_ON_INVALID_ENTRY`         | `COMPONENT` | how strictly a component treats its own invalid values                       |

### Which way a value may move (since 0.9.0)

The setting level says *who* may set a feature. Its **setting override** (`ConfigFeatureInterface.getSettingOverride()`,
enum `ConfigFeature.SettingOverride`) says *which way* a value from runtime settings or the component file may move
it, compared with the value set in code, or the default if code set none:

| Override      | A value from outside code is taken if it is …   | Used for                                                    |
|---------------|-------------------------------------------------|-------------------------------------------------------------|
| `REPLACE`     | (no constraint; the channel's usual rules)      | most features                                               |
| `USE_MINIMUM` | not above the current value                     | limits against outside data; Booleans that loosen security  |
| `USE_MAXIMUM` | not below the current value                     | Booleans that make behaviour stricter                       |

Numbers compare by value, Booleans as `false < true`. A value moving the other way is ignored with a WARNING.
So whoever controls only the environment or files can tighten such a setting, and only code can loosen it.
Unlike other features, a component file may still tighten a feature that code or a runtime setting has set: the
result is the minimum (or maximum) over all levels. Module features choose it with
`new ConfigFeatureBase(…).withSettingOverride(ConfigFeature.SettingOverride.USE_MINIMUM)`.

| Feature         | Override      | Why                                                                     |
|-----------------|---------------|-------------------------------------------------------------------------|
| `FILES_MAX_SIZE` (filesystem module) | `USE_MINIMUM` | protects against oversized files; raising it is a decision for code |
| `MOUNTED_SECRETS_MAX_VALUE_SIZE` | `USE_MINIMUM` | 1 MiB per mounted secret value; with a fixed ceiling, so not even code raises it |
| `KUBERNETES_MAX_VALUE_SIZE` | `USE_MINIMUM` | 1 MiB per value read through the Kubernetes API; fixed ceiling as above |

**Why "delegated" is different from a classpath file.**
Runtime settings only work after the component enabled them in code, so it has explicitly handed these
decisions to whoever starts the process (a CI pipeline, an operator). That is why a file can never enable them.

**Test mode and the main application.** Each component is responsible for its own testing and test mode;
it may switch test mode on in code, through runtime settings, or in its own file. A component file that
requests test mode is logged as a WARNING with the file's location, so an accidentally shipped file is visible
at once. The main application keeps control over all components: `ConfigFactoryBuilder.forbidTestMode()` locks
test mode off for the whole JVM, and `PERMIT_TEST_MODE=false` per factory (see [Test Mode](test-mode.md)).

## Runtime overrides

If `ALLOW_MCONFIG_RUNTIME_SETTINGS` is set to `true` in code, mConfig accepts runtime
settings via environment variables with the prefix `MCONFIG_RUNTIME_`, and via system properties
(`-Dmconfig.runtime.test_mode=true`, or verbatim `-DMCONFIG_RUNTIME_TEST_MODE=true`; the system property wins):

- `MCONFIG_RUNTIME_DEBUG_LEVEL` -> `LOGLEVEL_NUMBER` (accepts numbers or: `off`, `error`, `warn`, `info`, `debug`, `trace`)
- `MCONFIG_RUNTIME_DEBUG_OUTPUT` -> `LOGGING_REDIRECT_TARGET`
- `MCONFIG_RUNTIME_DISABLE_MODULES` -> `DISABLED_MODULE_IDS` (comma-separated)
- `MCONFIG_RUNTIME_TEST_MODE` -> `TEST_MODE`
- `MCONFIG_RUNTIME_FILES_MAX_SIZE` -> `FILES_MAX_SIZE` (with the filesystem module; may only lower it). Since 0.9.0 as
  `MCONFIG_RUNTIME_FILE_MAX_SIZE`, which still works until 0.9.10, with a deprecation WARNING. Generally, the old
  name of a module setting (a deprecated alias in its descriptor) is a runtime setting too if the setting is one.
- `MCONFIG_RUNTIME_MOUNTED_SECRETS_DIRECTORIES` -> `MOUNTED_SECRETS_DIRECTORIES` (since 0.9.2, with
  `mconfigsourcemountedsecrets`; comma-separated): lets the operator declare secret directories, for an application
  that trusts whoever starts the process
- (no Kubernetes runtime settings since 0.9.0: paths and endpoint are keys of the bootstrap configuration `kubernetes`; module README)
- `MCONFIG_RUNTIME_MODULES` (`ADDITIONAL_MODULE_PATHS`) is removed in 0.9.0; nothing read it. It is reported as an
  unknown runtime setting.

## POLICY locations registered by the application

POLICY is meant for administrator-controlled locations, which the storages derive from the operating
system (e.g. `/etc/...`, the Windows registry policy keys). In productive mode, mConfig refuses POLICY
locations that the application registers itself, with a `ConfigException` (`ARGUMENT_REFUSED`) at `build()`:

- a `POLICY:` prefix in `FILES_ADDITIONAL_RUNTIME_DIRECTORIES` or `FILES_ADDITIONAL_USER_DIRECTORIES`, or in
  `MOUNTED_SECRETS_DIRECTORIES` (since 0.9.2);
- a secret access instance added with `addSource()` at `POLICY` scope (covered by the next entry);
- a POLICY-scope source added with `ConfigFactoryBuilder.addSource()`.

They are allowed in test mode, and with `ALLOW_APPLICATION_POLICY_LOCATIONS` set in code, for
applications that legitimately ship their own policy location (e.g. administration tools).

## Feature reference

### Test mode
- `PERMIT_TEST_MODE` (Boolean, default: true; level `COMPONENT`): Master gate for test mode usage.
- `TEST_MODE` (Boolean, default: false; level `COMPONENT`): Activate test-mode search locations.
- `TESTMODE_DIRECTORIES` (`List<String>`, default: empty; level `COMPONENT`): Scoped paths in `SCOPE:PATH` format.
- `TEST_ENVIRONMENT` (`Map<String,String>`; code only, via `ConfigFactoryBuilder.setTestEnvironment()`): environment
  variables for test mode, by name. The environment-variable source reads them on top of the real environment in
  test mode; ignored otherwise. (`TESTMODE_PARAMETERS` / `setTestParameters()` were removed in 0.9.0; nothing read them.)

### Logging
- `QUIET` (Boolean, default: false): Reduce internal mConfig logging.
- `LOGGING_TO_USE_IN_CONFIGLIB` (String, default: ""): Force a specific logging module.
- `LOGLEVEL_NUMBER` (Integer, default: 4): Numeric log level for basic loggers.
- `LOGGING_REDIRECT_TARGET` (String): Redirect internal logging (`stderr`, `stdout`, `quiet`, `file:<path>`).
  The file is appended to, or created. A relative path is resolved against the working directory; the file's first
  line from mConfig names the resolved path (INFO). Since 0.9.2 the target must be a regular file, or a symbolic link
  to one: a directory, device or FIFO is refused with a WARNING, and another logger is used. (Opening a named pipe
  for writing waits until some process reads from it, which would stop `build()`.) To feed mConfig's log to another
  program, use `stderr` and a shell pipe instead, e.g. `2>&1 | collector` or, in bash, `2> >(collector)`. Any other
  value means `stderr`, with a WARNING.

### Filesystem storage (`mconfigsourcefilesystem`)

Settings of the filesystem module, in its class `FilesystemFeatures`
(`org.metabit.platform.support.config.source.filesystem`); the module is part of `mconfigbasic` and `mconfigstandard`.
In code: `setFeature(FilesystemFeatures.ADDITIONAL_USER_DIRECTORIES, …)`; in the component file and runtime settings
by name, `FILES_…`.

**Since 0.9.2** these are module settings with the prefix `FILES_`. Before, they were core settings in `ConfigFeature`
under the names in brackets below. The old names still work in the component file, in runtime settings
(`MCONFIG_RUNTIME_FILE_MAX_SIZE`) and with `setFeature(String, …)`, with a deprecation WARNING; they are removed in
0.9.10. Code that used `ConfigFeature.ADDITIONAL_USER_DIRECTORIES` etc. switches to `FilesystemFeatures`; see
[Migrating to 0.9](migrating-to-0-9.md#092-filesystem-settings-moved-to-the-filesystem-module).

- `FILES_ADDITIONAL_RUNTIME_DIRECTORIES` (`List<String>`; `FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES`; formerly
  `ADDITIONAL_RUNTIME_DIRECTORIES`): Extra filesystem directories (prepended) for `RUNTIME` scope.
- `FILES_ADDITIONAL_USER_DIRECTORIES` (`List<String>`; `FilesystemFeatures.ADDITIONAL_USER_DIRECTORIES`; formerly
  `ADDITIONAL_USER_DIRECTORIES`): Extra filesystem directories (prepended) for `USER` scope.
  Entries of both may carry a scope prefix (`HOST:/opt/app/conf`); `POLICY:` needs `ALLOW_APPLICATION_POLICY_LOCATIONS`
  in productive mode (see [POLICY locations](#policy-locations-registered-by-the-application)). Not used in test mode.
  Set them in code or in the component file; they are not runtime settings, so the environment cannot add
  directories. Use absolute paths: a relative path resolves against the working directory, which depends on how the
  program is started, and `..` leaves the directory it names. Since 0.9.2 such entries are still used, with a
  WARNING.
- `FILES_NO_DEFAULT_DIRECTORIES` (Boolean, code only, since 0.9.1; `FilesystemFeatures.NO_DEFAULT_DIRECTORIES`; formerly
  `NO_DEFAULT_DIRECTORIES`): the filesystem storage searches none of its standard directories, only those in
  `FILES_ADDITIONAL_RUNTIME_DIRECTORIES` / `FILES_ADDITIONAL_USER_DIRECTORIES`; used by `mconfig --exclusive`. Code
  only, because it also leaves out the POLICY directories. Other storages are not affected (limit them with
  `STORAGE_TYPE_PRIORITIES` and `STORAGE_TYPE_ALLOW_ALL_STORAGES`). Default false; before 0.9.1 it had no effect.
- `FILES_MAX_SIZE` (Integer, bytes, default: 16 MiB = 16777216; override `USE_MINIMUM`; since 0.9.0;
  `FilesystemFeatures.MAX_SIZE`; formerly `FILE_MAX_SIZE`): the largest configuration or schema file read from the
  filesystem. A larger file is refused as a whole (WARNING, `SOURCE_UNAVAILABLE` event with detail code
  `FS_DISCOVERY_FILE_TOO_LARGE`); lower layers supply its values. The bound is enforced while reading. Runtime settings
  (`MCONFIG_RUNTIME_FILES_MAX_SIZE`) and the component file may lower it, only code may raise it
  (see [Which way a value may move](#which-way-a-value-may-move-since-090)). JAR resources are not limited.
  Only regular files are read: FIFOs, sockets and device files, also behind a link, are skipped the same way
  (`FS_DISCOVERY_NOT_REGULAR_FILE`).
- `FILES_HOST_CREATE_LOCATION` (String, `OPT` or `ETC`, default `OPT`; since 0.9.1;
  `FilesystemFeatures.HOST_CREATE_LOCATION`; formerly `FILE_HOST_CREATE_LOCATION`): Linux, where a new HOST-scope file
  is created when a write needs one: `OPT` = `/etc/opt/<company>/<app>/`, `ETC` = `/etc/<app>/`. Only where new files
  go; the read order is unchanged, so `/etc/<app>/` stays the lowest HOST location and a value there is overridden by
  the same key in any other HOST location (a write then reports `SHADOWED`). See
  [Where new files are created](how-it-works.md#where-new-files-are-created).
- `FILES_SYSTEMD_CONFIGURATION_DIRECTORY` (Boolean, default: true; component; since 0.9.2;
  `FilesystemFeatures.SYSTEMD_CONFIGURATION_DIRECTORY`): Linux, read the directories
  systemd announces in `$CONFIGURATION_DIRECTORY` (unit setting `ConfigurationDirectory=`). Files are read directly
  from such a directory (`/etc/shop/network.properties`, no company or application appended); it ranks above the
  other directories of its scope: `HOST` under `/etc`, `USER` under the home directory (user units). Several
  directories: the first ranks highest. Used only by the unit's main process (`$SYSTEMD_EXEC_PID`), and only if the
  directory and its parents belong to root (`HOST`) or the current user (`USER`) and are not writable by group or
  others (checked again before each read); otherwise a WARNING. This check is a best effort with known limits (ACLs, mounts, security labels); see
  [Security Model](security-model.md#systemd-configurationdirectory). Set to false where those limits matter.
- `FILES_APPLICATION_DIRECTORY` (String, absolute path, default: unset; component; since 0.9.2;
  `FilesystemFeatures.APPLICATION_DIRECTORY`): the installation's folder for the `APPLICATION` scope, instead of the
  one mConfig detects. mConfig then searches `<dir>/.config/<app>/<subPath>` and `<dir>/<app>/<subPath>`, on every
  operating system (otherwise only Windows and macOS have an `APPLICATION` folder). Without it, mConfig takes the
  folder the program was started from: a jpackage launcher's, a native executable's, or the folder of the JAR started
  (a folder named `lib` stands for its parent); see [How it works](how-it-works.md#filesystem-search-paths-fileconfigstorage).
  It finds none for a start from a class folder (IDE, `mvn exec`), inside a container (servlet container, plugin host)
  and from a jlink image; set this setting there, or for launchers mConfig does not recognise. Relative paths and
  paths with `..` are ignored with a WARNING. Not used in test mode or with `FILES_NO_DEFAULT_DIRECTORIES`. As a
  runtime setting (`MCONFIG_RUNTIME_FILES_APPLICATION_DIRECTORY`) only if the application allows runtime settings.
  Whoever can write to the folder overrides `HOST` values: see
  [Security Model](security-model.md#the-installations-folder-application).

### Bundled defaults on the class path (`mconfigsourcejar`)
Settings of the JAR module (`JarFeatures`, prefix `JAR_`, since 0.9.2):

- `JAR_SHARED_LEVEL_APPLICATION_ONLY` (Boolean, default: false; planned default true from 0.9.10): the shared class
  path level `.config/<config>.<ext>` is read only from the application's own class path entry, i.e. the JAR started
  with `java -jar`, an executable Spring Boot JAR's `BOOT-INF/classes`, or the class folder or JAR of the main class.
  Files at that level in dependency JARs are ignored with a WARNING; schemas there likewise. The levels
  `.config/<company>/<app>/` and `.config/<app>/` are not affected, so libraries keep their configuration there.
  Where the application's own entry cannot be identified (servlet containers, plugin hosts, launchers mConfig does
  not recognise), the level then supplies nothing. A single ("fat") JAR merges its dependencies into one entry, so
  the setting cannot tell them apart there. While the setting is false, a WARNING names a file at the shared level
  that is read from a dependency JAR. See
  [How it works](how-it-works.md#bundled-defaults-on-the-class-path-jar-storage).

### Text files and values
- `DEFAULT_TEXTFILE_CHARSET` (`String`, default: `UTF-8`): Charset for text formats.
- `TRIM_TEXTVALUE_SPACES` (Boolean, default: true): Trim leading/trailing spaces in text values.
- `LENIENT_BOOLEAN_CONVERSION` (Boolean, default: false; component; since 0.8.17): Read Boolean values as
  `Boolean.parseBoolean()` does: `true` in any case is true, every other value, typing errors included, is false.
  By default `getBoolean()` accepts `true/false`, `yes/no`, `on/off` and `1/0` (any case, surrounding blanks) and
  throws `ConfigException` (`CONVERSION_FAILURE`) for anything else, an empty value included. For compatibility with
  files written for the plain Java behaviour. **Limitation:** it acts in the `Configuration` getters only. Code
  that converts a `ConfigEntry` itself (`getValueAsBoolean()`), the ConfigMapper, and the schema check of `BOOLEAN`
  entries always convert strictly. Boolean features themselves (in `mconfig.properties` and runtime settings)
  are always read strictly as well.
- `WRITE_CONDENSED_FORMAT` (Boolean, default: false): Prefer compact output when writing text formats.

### Format priorities
- `FILE_FORMAT_READING_PRIORITIES` (`List<String>`, default:
  `DHALL,TOML,TOMLwithJackson,YAML,YAMLwithJackson,JSON5,JSON5withJackson,JSON,JSONwithJackson,ASN1,properties,INI`):
  the order in which formats read a configuration's files. **Known issue in 0.9.0 to 0.9.2** (to be resolved before 1.0,
  MLIB-182; the intention: earlier entries take precedence, and only one format reads a file): every listed format whose extension matches
  reads the file and adds a layer of its own, so with two modules for one extension (both YAML or both TOML
  modules) a file is read twice; and within one directory a format *later* in the list ranks *higher*, so with the
  default list `app.properties` overrides `app.toml`, and an `.ini` file overrides all. Keep one file per
  configuration per directory, and one module per format, to stay clear of it. Formats not listed (such as
  `YAMLwithSnakeYAML`) are appended when `FILE_FORMAT_READING_ALLOW_ALL_FORMATS` is on.
- `FILE_FORMAT_WRITING_PRIORITIES` (`List<String>`, default: `TOML,YAML,JSON5,JSON,properties`): Write order.
- `FILE_FORMAT_READING_ALLOW_ALL_FORMATS` (Boolean, default: true): Fallback to non-listed formats.
- `FILE_FORMAT_WRITING_ALLOW_ALL_FORMATS` (Boolean, default: true): Fallback to non-listed formats.

### Storage type priorities
- `STORAGE_TYPE_PRIORITIES` (`List<String>`, default: `RAM,declared-secrets,kubernetes-secret-mounts,aws-secrets,vault,envvar,kubernetes,kubernetes-fabric8,kubernetes-mounts,files,registry,registryjni,zookeeper,JAR`): Init/search order within a scope; an earlier entry wins. An entry covers the storage ID itself and the IDs it prefixes up to a `-` or `.` (`RAM` covers `RAM-RUNTIME` and `RAM-SESSION`). Since 0.9.0 the order comes from the [storage categories](how-it-works.md#default-scope-and-source-hierarchy); the default lists mConfig's own storages in that order, so leaving it unset and setting it to the default give the same result for them. A list you set ranks before the categories and may name only some storages; the others follow in category order, storages without a category last.
- `STORAGE_TYPE_ALLOW_ALL_STORAGES` (Boolean, default: true): Allow storages not explicitly listed. Set to `false` to use only the storages covered by `STORAGE_TYPE_PRIORITIES` (same matching as above; the default list if it is not set); the others are not initialised and read nothing. Core's own storages (`defaults`, `RAM-*`) are always used. Storages of other modules (third-party ones, for example) must be added to the list. Sources added with `addSource()` are not affected. The INFO line at factory start lists the storages in use.

### Schemas and defaults
- `CONFIG_SCHEMA_LIST` (`Map<String,ConfigSchema>`): Provide schemas programmatically.
- `SCHEMA_STRICT_MODE` (Boolean, default: false): in a configuration that has a schema, reject keys the schema does
  not declare. Reading one finds no value (a `VALUE_REJECTED` event with reason `UNDEFINED_KEY`, like any rejected
  value); writing one fails with `INPUT_INVALID`. Configurations without a schema are not affected. Works since 0.9.1;
  before, it had no effect.
- `SCHEMA_RESETS_DEFAULTS`: deprecated, without effect, removed in 0.9.10. Giving a configuration another schema always
  replaces the previous schema's defaults (since 0.9.1).

Configurations without a schema are allowed by default; there is no feature flag to switch
that on. Set `SCHEMA_STRICT_MODE` to true if you want unschemad keys rejected instead.

### Missing entry behavior
- `EXCEPTION_ON_MISSING_ENTRY` (Boolean, default: true): Throw when a key is absent. If a configured value was
  rejected by the schema and nothing valid remains, the reason is `INVALID_VALUE`, otherwise `NO_MATCHING_ENTRY`.
- `EXCEPTION_ON_INVALID_ENTRY` (Boolean, default: false; component; since 0.9.0): for schema entries without
  `ON_INVALID`, `true` makes a rejected value throw `INVALID_VALUE` at once (`FAIL`), without lower locations or the
  `DEFAULT`; `false` ignores it as if not set (`FALLBACK`). A rejected value is reported either way. Useful for
  tests and strict deployments. See [Invalid values](configuration-schemas.md#invalid-values-on_invalid).
- `DEFAULT_ON_MISSING_ENTRY` (Boolean): deprecated since 0.8.17, never evaluated, removed in 0.9.0. Schema
  `DEFAULT` values apply anyway; with `EXCEPTION_ON_MISSING_ENTRY=false`, a key with neither value nor default
  returns `null`.
- `EXCEPTION_WHEN_CONFIGURATION_NOT_FOUND` (Boolean, default: false): Throw if a configuration name is not found at all.
- `FALLBACKS_ACROSS_SCOPES` (Boolean): **has no effect**; mConfig does not read it. A lookup always continues through
  all scopes, highest priority first, down to the schema default. To read from some scopes only, pass them:
  `getConfigEntryFromFullKey(key, scopes)`.
- `WRITE_FALLBACK_ACROSS_SCOPES` (Boolean): **has no effect**; mConfig does not read it. A write stays in its scope:
  `put(key, value, scope)` writes there or is refused, and `put(key, value, scopes)` writes to the highest-priority
  scope of the set without trying the others. `findWriteTarget(key, scope)` tells beforehand where a write would go.
  What to do about a refused write: [When a write is refused](writing-configurations.md#when-a-write-is-refused).

Whether these two (and `AUTOMATIC_CONFIG_CREATION` below) are implemented or removed is decided for 0.9.4; until
then, setting them changes nothing, and you can drop them from your code and files.

### Cache and update checks
- `UPDATE_CHECK_FREQUENCY_MS` (Integer, default: 2000): Polling interval for cached sources.
- `UPDATE_CHECK_SCOPES` (`List<String>`, default: all scopes): Limit update checks by scope.
- `CACHE_CONFIGS` (Boolean): **has no effect**, deprecated since 0.9.2, removed in 0.9.3; mConfig has never read it.
  A factory always keeps the configurations it created and hands out the same instance for the same name while it is
  in use; the update checks keep it current, `reload()` re-reads it. Remove the setting; nothing changes.
- `AUTOMATIC_CONFIG_LOADING` (Boolean): **has no effect**, deprecated since 0.9.2, removed in 0.9.3; mConfig has never
  read it. `getConfig()` reads the configuration when it is called. Remove the setting; nothing changes.
- `AUTOMATIC_CONFIG_CREATION` (Boolean): **has no effect**; mConfig does not read it. A write always creates the
  configuration when its scope has a writable location (`findWriteTarget(key, scope)` tells which); missing
  directories are created only with `CREATE_MISSING_PATHS`. Without a writable location the write is refused; see
  [When a write is refused](writing-configurations.md#when-a-write-is-refused).
- `CREATE_MISSING_PATHS` (Boolean, default: false): a write that creates a configuration file also creates the missing
  directories above it. Without it, a directory that does not exist yet is not a write target; if no location of the
  scope is left, the write is refused.
- `WRITE_SYNC` (Boolean): Sync writes immediately (storage-dependent).

### Modules and runtime configuration
- `ALLOW_MCONFIG_RUNTIME_SETTINGS` (Boolean, default: false; code only): Allow `MCONFIG_RUNTIME_*` env overrides.
- `ENABLE_SELF_CONFIGURATION` (Boolean, default: true; code only): Allow classpath self-configuration.
- `DISABLED_MODULE_IDS` (`List<String>`): Disable specific module IDs.
- `ALLOW_INCOMPLETE_SERVICE_REGISTRATION` (Boolean, default: false; component): Start even though core's
  service registrations were lost to faulty single-JAR packaging; the report is logged as a WARNING instead of
  failing `build()`. Fix the packaging instead; see [Packaging as a single JAR](getting-started.md#packaging-as-a-single-jar).
- `LOG_PARSE_ERROR_DETAILS` (Boolean, default: false; code only; since 0.8.17): Add the parser's own message to
  every parse error report, also where the content may hold secret values. For development; by default the message
  is withheld for secret stores, cloud bootstrap configurations and schemas with `SECRET` entries at, above or below
  the error position. See [Logging: parse errors](logging.md#parse-errors).

### Scopes
- `ALLOW_APPLICATION_POLICY_LOCATIONS` (Boolean, default: false; code only): Allow the application to register
  POLICY-scope locations in productive mode. See [POLICY locations](#policy-locations-registered-by-the-application).

### Secret access (mConfigSecrets)
No settings of their own. Until 0.8.x, `SECRETS_PROVIDER_ID`, `SECRETS_PROVIDER_CONFIG` and `ADDITIONAL_SECRETS_PROVIDERS`
configured secrets providers; they are removed in 0.9.0. An instance of a secret access (`ConfigSecretAccess`, single
secrets on request; since 0.9.1, `ConfigSecretsProvider` in 0.9.0) is added with
`addSource(SourceSpec.of(scope, StorageInstanceSpec.builder("<accessID>")…build(), null))`; a `POLICY` scope there
needs `ALLOW_APPLICATION_POLICY_LOCATIONS` in productive mode. See [Handling secrets](handling-secrets.md).

### ZooKeeper (mConfigSourceZooKeeper)
- `ZOOKEEPER_BOOTSTRAP_CONFIG_NAME` (String, default: `zookeeper`): Bootstrap config name.
- `ZOOKEEPER_BYPASS_TEST` (Boolean, default: false): active in test mode too.
  (Available via `ZooKeeperFeatures` in `mConfigSourceZooKeeper`)

The connection (`connectString`, `rootPath`, `sessionTimeoutMs`, `retryBaseSleepMs`, `retryMaxRetries`) is set in the
bootstrap configuration, not as settings; the settings `ZOOKEEPER_CONNECT_STRING`, `…_ROOT_PATH`, `…_SESSION_TIMEOUT_MS`,
`…_RETRY_BASE_SLEEP_MS` and `…_RETRY_MAX_RETRIES` are removed since 0.9.0. The same holds for Vault and AWS Secrets
Manager: their connection settings are keys of the bootstrap configuration, with defaults from the schema each module
bundles (module READMEs).

### Environment variables (mConfigSourceEnvVar)
- `ENVVAR_REAL_ENVIRONMENT_IN_TEST_MODE` (Boolean, default: true; component level): read the real environment in
  test mode too. Set to false to keep variables exported in a developer's shell out of tests; variables set with
  `setTestEnvironment()` are read either way. See [Test Mode](test-mode.md).
  (Available via `EnvVarFeatures` in `mConfigSourceEnvVar`)

### Mounted secrets (mConfigSourceMountedSecrets)
- `MOUNTED_SECRETS_DIRECTORIES` (`List<String>`, default: empty; component level; since 0.9.2): secret directories
  the application declares, for Docker/Compose and Podman secrets and systemd credentials. Entries `[SCOPE:]DIR`
  (`DIR/<config>/<key>`), `[SCOPE:]CONFIG=DIR` (flat, `DIR/<key>`) or `[SCOPE:]CONFIG=DIR/PREFIX*` (flat, only files
  starting with `PREFIX`, which is removed from the key). Scope `SESSION` unless given; absolute paths only. Read by
  the storage `declared-secrets` (category `SECRET_STORE_LOCAL`), which is active only when this list is not empty.
  Not settable through environment variables unless the application delegates runtime settings. Details:
  `mConfigSourceMountedSecrets` README, section "Declared secret directories".
- `MOUNTED_SECRETS_MAX_VALUE_SIZE` (Number, default and ceiling: 1 MiB): the largest value read from a secret
  directory; lowering only (see [Which way a value may move](#which-way-a-value-may-move-since-090)).
  (Available via `MountedSecretsFeatures` in `mConfigSourceMountedSecrets`)

### Vault (mConfigSourceVault)
- `VAULT_BOOTSTRAP_CONFIG_NAME` (String, default: `vault`): Bootstrap config name.
- `VAULT_BYPASS_TEST` (Boolean, default: false): active in test mode too.
  (Available via `VaultFeatures` in `mConfigSourceVault`)

### AWS Secrets Manager (mConfigSourceAwsSecretsManager)
- `AWS_SECRETS_BOOTSTRAP_CONFIG_NAME` (String, default: `aws`): Bootstrap config name. Before 0.9.0: `AWS_BOOTSTRAP_CONFIG_NAME`.
- `AWS_SECRETS_BYPASS_TEST` (Boolean, default: false): active in test mode too. Before 0.9.0: `AWS_BYPASS_TEST`.
  (Available via `AwsFeatures` in `mConfigSourceAwsSecretsManager`)

### Windows Registry (mConfigWinRegistry / mConfigWinRegistryJNI)
- `WINDOWS_REGISTRY_BASE_PATH` (String): Registry root path (default `Software/[<company>/]<application>`; omits company if blank).
  Before 0.9.0: `REGISTRY_BASE_PATH`.
  (Available via `WinRegistryFeatures` in `mConfigWinRegistry` or `WinRegistryJNIFeatures` in `mConfigWinRegistryJNI`)

The old names of renamed features no longer work since 0.9.0. In a component file or the runtime settings an old
name is reported as an unknown feature (WARNING) and ignored; use the new name.

### Class loading
- `USE_CONTEXT_CLASS_LOADER` (Boolean, default: false): Prefer thread context loader.
- `USE_SYSTEM_CLASS_LOADER` (Boolean, default: false): Prefer system class loader.
- 
### Identity and context
- `COMPANY_NAME` (String, optional): Company/organization name used in OS paths. Blank/null/whitespace intentionally omits the company segment across all sources.
- `APPLICATION_NAME` (String, required): Application name used in OS paths.
- `SUB_PATH` (String, optional): Sub-path appended to application paths (e.g. `"profile/tenantA"`).
- `CURRENT_USER_ID` (String, default: OS user): User ID for the current process. **Deprecated since 0.9.2**: the
  fact `user`.
- `CURRENT_PLATFORM_OS` (OperatingSystem, auto-detected): Detected OS family. **Deprecated since 0.9.2**: the fact
  `os` (`org.metabit.platform.support.config.facts.OperatingSystem.fromName()` converts its value).
- `HOSTNAME` (String, auto-detected): Hostname of the current machine/container. Determined when first read,
  without relying on name resolution where the system provides the name directly; `null` if it cannot be determined.
  **Deprecated since 0.9.2**: the fact `host`.
  The three read the facts; set in code they assert them. Read and assert the facts directly instead
  ([Context Facts](context-facts.md)); they are removed by 0.9.10.


## Patterns to avoid boilerplate

- Missing values: give the entry a `DEFAULT` in the schema; it applies automatically. Set `EXCEPTION_ON_MISSING_ENTRY=false` only if a key without value and default should return `null` instead of throwing; avoid manual `try/catch` or `null` wrapping.
- Strict config contracts: set `SCHEMA_STRICT_MODE=true` instead of filtering keys by hand.
- Default overrides: use `STORAGE_TYPE_PRIORITIES` rather than manual "merge" code.
- Scope behavior: no loop over scopes. A plain read already goes through all scopes in priority order; to restrict it,
  pass the scopes (`getConfigEntryFromFullKey(key, scopes)`); to write, name the scope (`put(key, value, scope)`).
