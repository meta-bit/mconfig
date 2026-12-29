---
description: "Deep dive into mConfig internals: self-configuration, 2-phase bootstrapping, storage categories, OS search paths, and validation flow."
---
# 2.2 How it Works

To get library operation started, we need a lot of preparation and settings.
These are collected in a factory builder, `ConfigFactoryBuilder`,
which then builds a `ConfigFactory` with specific settings.
The terms used on this page (storage, location, layer, search list, component) are defined in the
[Glossary](glossary.md).

### Self-Configuration
Before the ConfigFactory is fully operational, it may perform "self-configuration".
During `build()`, the factory searches the classpath for the component file
`.config/<company>/<application>/mconfig.properties` of the company and application it is built for.

This feature is enabled by default. It can be disabled by setting the `ENABLE_SELF_CONFIGURATION` flag to `false` in the `ConfigFactoryBuilder`.

Settings found in this file are used to populate the internal `ConfigFactorySettings`, filling in
features that the code has not set. Because the file is bound to company and application, every
component using mConfig configures only its own factories. Security-relevant switches such as
`ALLOW_MCONFIG_RUNTIME_SETTINGS` can only be set in code. The former global file
`.config/metabit/mConfig/mconfig.properties` is not read since 0.9.0.
See [Self-configuration per component](config-features.md#self-configuration-per-component).

The ConfigFactory in turn produces individual Configuration objects.

### 2-Phase Bootstrapping (Post-Initialization)
For advanced self-configuration, mConfig supports a 2-phase bootstrapping process. Once the `ConfigFactory` is fully initialized and the initial configuration stack is built, a `postInit` hook is called on all storage instances (`ConfigStorageInstance`), factory hooks (`ConfigFactoryHook`) and loggers (`ConfigLoggingInterface`). Secrets providers take part as storages, through the secrets adapter of `mConfigSecrets`. Storage instances receive a `BootstrapConfigContext`; the other module types receive the `ConfigFactory`. Each object's `postInit` runs once.

The execution order for the `postInit` hook is deterministic:
1.  **`ConfigStorageInstance`**: Instances run in storage order (category rank, then `STORAGE_TYPE_PRIORITIES`, then storage ID). They read their own connection settings via `BootstrapConfigContext.getRestrictedConfig(name, scopes)`, limited to scopes they do not serve themselves.
2. **`ConfigFactoryHook`**: Administrative components (e.g., schema exporters) perform their tasks.
3.  **`ConfigLoggingInterface`**: The logger refines its configuration (e.g., remote endpoints) using the complete stack.

This allows modules to use the fully functional `ConfigFactory` to retrieve their own settings from any available source (including other modules) or perform post-startup administrative tasks. For example, a cloud storage module could use `postInit` to fetch its access credentials from a secrets provider that was initialized in the first phase, or a schema exporter component could automatically write discovered schemas to a specific directory. Advanced logging implementations can also use this hook to refine their remote endpoints or tokens using the fully resolved configuration hierarchy.

That's the startup phase; once that is done, you use the Configuration objects.

---
## Concept: Scopes
mConfig uses the concept of hierarchical **Scopes**. This determines the priority and visibility of configuration entries across different environments.

See the dedicated **[Scopes](scopes.md)** section for a detailed explanation of the scope hierarchy and its importance.

### Default scope and source hierarchy

Scope ranks first: a value from a higher scope wins, whatever storage holds it. Within one scope, storages are
ranked by their **storage category** (since 0.9.0): what kind of source a storage is. Each storage declares its
category in its module descriptor; mConfig keeps the order of the categories. A storage does not need to appear in
a list kept by mConfig to get a sensible rank.

| Rank | Category              | Meaning                                                                                                                                               | Storages                                                          |
|------|-----------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------|
| 1    | `IN_MEMORY`           | set by the program at run time                                                                                                                        | `RAM-RUNTIME`, `RAM-SESSION`                                      |
| 2    | `SECRET_STORE_LOCAL`  | a secret store read locally, without network access: the operating system's credential store, secret volumes mounted and kept current by the platform | `declared-secrets`, `kubernetes-secret-mounts`                    |
| 3    | `SECRET_STORE_SHARED` | a remote secret store, read over the network                                                                                                          | `aws-secrets`, `vault`                                            |
| 4    | `DEPLOYMENT`          | injected by the deployment: process environment, pod spec, mounted ConfigMap volumes                                                                  | `envvar`, `kubernetes`, `kubernetes-fabric8`, `kubernetes-mounts` |
| 5    | `LOCAL`               | persistent on this machine                                                                                                                            | `files`, `registry`, `registryjni`                                |
| 6    | `SHARED`              | remote, shared by several machines                                                                                                                    | `zookeeper`                                                       |
| 7    | `BUNDLED`             | shipped with the program                                                                                                                              | `JAR`                                                             |

So in the SESSION scope a value put by code wins over an environment variable, which wins over a SESSION file.

- **Ties within a category:** storages are ordered alphabetically by storage ID, and the ID that sorts first ranks
  higher. "Alphabetically" means character by character, by character code, case-sensitive, and the same in every
  locale (Java's `String.compareTo`). Storage IDs contain only ASCII letters, digits, `-` and `_`, so this is ASCII
  order: `-` before digits, digits before capital letters, capital letters before small ones, `_` between the two.
  An ID ranks above any longer ID it starts with: `kubernetes` above `kubernetes-fabric8`. This rule only makes the
  order repeatable; it says nothing about which storage is better. If the order of two storages in one category
  matters to you, set it with `STORAGE_TYPE_PRIORITIES`.
- **Several instances of one storage** (two Vault servers, say) keep the order in which they were configured.
- **Locations added later**, with `ConfigFactoryBuilder.addSource()` or by factory hooks, are placed at their rank
  too. Among locations of equal rank, the one added later ranks higher.
- **`STORAGE_TYPE_PRIORITIES`**, if set, wins over the categories. It may name only some storages; the ones it does
  not name follow in category order. An entry also covers the IDs it prefixes up to a `-` or `.`: `RAM` covers
  `RAM-RUNTIME` and `RAM-SESSION`. Its default lists mConfig's own storages in category order.
- **Storages without a category** rank below all categories. None of mConfig's own storages is without one; secrets
  providers declare theirs (`SECRET_STORE_LOCAL` or `SECRET_STORE_SHARED`).

The Kubernetes modules read ConfigMaps and Secrets through the API as `kubernetes` (or `kubernetes-fabric8`), in the
`CLUSTER` scope: they are cluster objects. The volumes mounted into the pod come from the pod spec, like environment
variables, so they are read in the `SESSION` scope (since 0.9.0): ConfigMap volumes as `kubernetes-mounts`
(`DEPLOYMENT`), Secret volumes as `kubernetes-secret-mounts` (`SECRET_STORE_LOCAL`, one file per key, every entry
secret; module `mConfigSourceMountedSecrets`). Within `SESSION` this gives: Secret volume > environment variable >
ConfigMap volume. ConfigMap volumes are the pod's structured baseline; a single `env:` entry is how operators
override one key (a Deployment patch, `kubectl set env`, a CI/CD pipeline) without editing the ConfigMap. Local
files (`USER`, `HOST`, `APPLICATION`) no longer shadow the mounts; to let a local directory win, add it at `RUNTIME`
with `FILES_ADDITIONAL_RUNTIME_DIRECTORIES`.

Docker/Compose and Podman secrets and systemd credentials have no module of their own. The application declares their
directories in `MOUNTED_SECRETS_DIRECTORIES` (since 0.9.2), and the storage `declared-secrets` reads them
(`SECRET_STORE_LOCAL`, `SESSION` unless the entry names a scope, every entry secret). It ranks above
`kubernetes-secret-mounts` when both are present. See [Config Features](config-features.md#mounted-secrets-mconfigsourcemountedsecrets).

#### Why secret stores rank above deployment sources

Secret stores are run by people and services trusted specifically with secrets. Environment variables, Helm values
and other deployment values can be changed by everyone who deploys. A component built for secrets therefore takes
precedence for secrets.

Spring Boot, Quarkus and .NET rank the other way round by default: command-line arguments, then environment
variables, then application properties, with a secret store integration (such as Spring Cloud Vault) as just
another property source below the environment. That order comes from the 12-Factor App methodology (around 2011),
which assumed that all environment-specific configuration and secrets come in through the process environment,
within one trust boundary. It did not anticipate dynamic secret engines (short-lived database credentials),
automated rotation, dedicated out-of-process secret managers, zero-trust architectures or multi-tenant clusters.

**Scope still ranks before category.** With the default scopes, environment variables (`SESSION`) and Kubernetes
values (`CLUSTER`) still override Vault and AWS Secrets Manager (`CLOUD`); the category only decides between
storages in one scope. Values that must not be overridden belong in the `POLICY` scope.

#### Changes from 0.8

- Secret stores and Kubernetes have a rank of their own. Before, `kubernetes` and `kubernetes-fabric8` ranked below
  all listed storages, and the mounted volumes were read through `files` and ranked as such.
- `secrets.<provider>` ranked second; without a category it now ranks last.
- Locations added with `addSource()` or by factory hooks always ranked highest in their scope; now they are placed
  at their rank. A file location added in `SESSION`, for example, now ranks below the environment variables.

See [Migrating to 0.9](migrating-to-0-9.md#behaviour-changes-to-check).

The category list is a working list. It is reviewed and completed before 1.0; categories can be added or split
without breaking existing modules.

### Bundled defaults on the class path (JAR storage)

The JAR storage reads the configuration files shipped with the program, from its class path, at `PRODUCT` scope.
It has three levels, each a location of its own, the most specific ranking highest:

1. `.config/<company>/<app>/[<subPath>/]<config>.<ext>`
2. `.config/<app>/[<subPath>/]<config>.<ext>`
3. `.config/<config>.<ext>`

Each level reads its own file, so a key missing from a more specific file comes from a less specific one, as with
the filesystem directories below. The levels are class path paths, not paths within one JAR: at each path the class
loader supplies the first file on the class path, from whichever JAR or class folder comes first. Prefer the first two
levels; `.config/` itself is shared by every JAR on the class path. With `JAR_SHARED_LEVEL_APPLICATION_ONLY`
(since 0.9.2, planned default from 0.9.10) that level is read only from the application's own JAR or class folder,
and files there in dependency JARs are ignored with a WARNING; without it, a WARNING names such a file when it is read
([Config Features](config-features.md#bundled-defaults-on-the-class-path-mconfigsourcejar)). Locations name the resource, e.g.
`config:[PRODUCT]:JAR:/.config/acme/app/network.properties`. The storage runs when mConfig's JAR module is loaded from
a JAR (the usual case, executable Spring Boot JARs included), otherwise only in test mode.

> **Changed in 0.9.2:** until 0.9.1 only the most specific file of a name was read, and it was added several times
> (once per location of the storage); keys missing from it came from the schema `DEFAULT`, never from a less
> specific file.

### Filesystem search paths (FileConfigStorage)

The lists below show the default candidate search paths *as considered for the search list*.
Later entries override earlier ones within the same scope. Where a new file goes is described in
[Where new files are created](#where-new-files-are-created). `SUB_PATH` (if set) is appended to the application paths.
`FILES_ADDITIONAL_*_DIRECTORIES` are prepended to their scope lists.

> **Candidate Search List & Dynamic Discovery**: `getSearchList()` contains all candidate `ConfigLocation`s considered by active storage providers (e.g., standard OS directories). Candidate directories are retained in the search list even if they do not exist on disk at initialization time. When a missing directory or configuration file is created later while the application runs, background change checkers detect it and dynamically attach it to active configurations. Conversely, `configuration.getSourceLocations()` lists only the locations that currently exist and contributed active data layers.

> **Optional Company Segment**: `<company>` omitted if `COMPANY_NAME` blank/null/whitespace (recommended but can be intentionally left blank for app-only paths). Examples below show both forms where applicable.

> **Always below the application's directory**: every location contains the application name (on Android,
> the directory belongs to the app). A configuration named `database` is read from, e.g.,
> `/etc/opt/<company>/<app>/database.properties`, never from a shared `/etc/database.properties`; applications
> do not see each other's files.

> **Order within a scope**: a location further down a list overrides the ones above it in the same scope,
> e.g. on Linux `/usr/local/etc/<app>` overrides `/etc/opt/<app>`. See
> [Priorities and Hierarchies](priorities-and-hierarchies.md).

> **The installation's folder (`<appDir>`, APPLICATION scope)**: the folder one installation of the program keeps
> its configuration in, next to the program. Since 0.9.2 it is `FILES_APPLICATION_DIRECTORY` if set (on every
> operating system, see [Config Features](config-features.md)); otherwise, on Windows and macOS, the folder the
> program was started from:
> - a jpackage launcher: the launcher's folder;
> - a GraalVM native executable: its folder;
> - `java -jar app.jar`, or a launch script whose main class sits in a JAR: that JAR's folder. A folder named `lib`
>   stands for its parent (`bin/` + `lib/` layouts), so `<root>/lib/app.jar` gives `<root>`.
>
> There is none when the program runs from a class folder (IDE, `mvn exec`: the bundled defaults there would be read
> a second time, above HOST), inside a container such as a servlet container or a plugin host (all applications
> would share the container's folder), or from a jlink image. An executable Spring Boot JAR is not a container: its
> launcher class loader counts as the application's own, so `java -jar shop.jar` gives the JAR's folder. The USER and HOST locations are not affected. Until
> 0.9.1, `<appDir>` was the folder of the mConfig filesystem module's JAR, which is right only for a single ("fat")
> JAR; on Windows, a WARNING names configuration still found there.

**Linux, FreeBSD, OpenBSD, NetBSD, DragonFly BSD, Solaris (also illumos), AIX, HP-UX, QNX**

The BSDs, Solaris, HP-UX and QNX get these paths since 0.9.2; before, mConfig did not recognise them and used the
fallback paths below (AIX was taken for Linux). `/usr/local/etc` is where FreeBSD's ports keep their configuration.
iOS, z/OS, IBM i and Haiku are recognised since 0.9.2, but keep the fallback paths until their own layouts are
supported; so does any operating system mConfig does not know.

HOST scope:
- `/etc/<app>/<subPath>`: the traditional place of distribution-packaged software (`/etc/nginx/`). Lowest in HOST,
  so every location below overrides it; read so that existing installations keep working (read in 0.8.0 to 0.8.9,
  not in 0.8.12 to 0.8.17, again since 0.9.0).
- `$XDG_CONFIG_DIRS` (default `/etc/xdg`), each entry: `<dir>/<app>/<subPath>`; the first entry ranks highest, as
  the XDG specification says (since 0.9.1; before, the last entry won)
- `/etc/opt/[<company>/]<app>/<subPath>`
- `/etc/opt/<app>/<subPath>`
- `/usr/local/etc/<app>/<subPath>`

USER scope:
- `$XDG_CONFIG_HOME/[<company>/]<app>/<subPath>` if `XDG_CONFIG_HOME` is set (an absolute path), otherwise
  `~/.config/[<company>/]<app>/<subPath>`
- `~/.<app>/<subPath>`

SESSION scope:
- `$PWD/.config/<app>/<subPath>`

**Windows**

SESSION scope:
- `%CD%\.config\<app>\<subPath>`
- `%CD%\<app>\<subPath>` (legacy side-by-side .ini, .properties, etc.)

USER scope:
- `%XDG_CONFIG_HOME%\<app>\<subPath>` (if set)
- `%AppData%\[<company>\]<app>\<subPath>`
- `%LocalAppData%\[<company>\]<app>\<subPath>`
- `%UserProfile%\.config\<app>\<subPath>`

`%UserProfile%\AppData\LocalLow` is not searched and never written: Windows keeps it for processes running at low
integrity (sandboxed browsers and the like), which Java programs practically never are.

APPLICATION scope (`<appDir>`: the installation's folder, see above; none if not determined):
- `<appDir>\.config\<app>\<subPath>`
- `<appDir>\<app>\<subPath>`

HOST scope:
- `%ProgramData%\[<company>\]<app>\<subPath>`
- `%AllUsersProfile%\[<company>\]<app>\<subPath>`

**macOS (experimental)**

Lowest first within each scope (since 0.9.1). mConfig recognises macOS only since 0.9.2 (it reports itself as
"Mac OS X"); with 0.9.1, macOS got the fallback paths below. Apple's place for an application's configuration files is
Application Support; command-line tools commonly follow the Unix conventions (`~/.config`, Homebrew's `etc`).

USER scope:
- `~/Library/Preferences/[<company>/]<app>/<subPath>` (read only, see below)
- `$XDG_CONFIG_HOME/[<company>/]<app>/<subPath>` if `XDG_CONFIG_HOME` is set (an absolute path), otherwise
  `~/.config/[<company>/]<app>/<subPath>`
- `~/Library/Application Support/[<company>/]<app>/<subPath>`
- `~/.<app>/<subPath>`

HOST scope:
- `/Library/Preferences/[<company>/]<app>/<subPath>` (read only, see below)
- `/Library/Application Support/[<company>/]<app>/<subPath>`
- `/usr/local/etc/<app>/<subPath>` (Homebrew on Intel)
- `/opt/homebrew/etc/<app>/<subPath>` (Homebrew on Apple Silicon)

APPLICATION scope (`<appDir>`: the installation's folder, see above; none if not determined), laid out as on
Windows; not searched when the folder found lies inside an application bundle (`<name>.app/Contents/...`, as for a
jpackage launcher), whose resources are the shipped defaults and whose configuration belongs in Application Support:
- `<appDir>/.config/<app>/<subPath>`
- `<appDir>/<app>/<subPath>`

The Preferences directories belong to macOS's preferences interface (`NSUserDefaults`, CFPreferences); Apple asks
applications not to create files there. mConfig reads files found in the directories above, but never creates
one there. Reading them as plain directories will be replaced by reading the preference domains (property lists)
in a later release.

SESSION scope:
- `$PWD/.config/<app>/<subPath>`

**Android (not used yet)**

Since 0.9.2 mConfig recognises Android (before, it came out as Linux), but uses the Linux paths above there until
the Android paths below have been reviewed on a device. Planned:

APPLICATION scope:
- `/data/data/<app>/files/.config/<subPath>`
- `/data/data/<app>/files/<subPath>`

USER scope:
- `/data/data/<app>/files/<subPath>`
- `/storage/emulated/0/Android/data/<app>/files/.config/<subPath>` (if `EXTERNAL_STORAGE` set)
- `/storage/emulated/0/Android/data/<app>/files/<subPath>`

SESSION scope:
- `/data/data/<app>/cache/.config/<subPath>`
- Plus Linux-style fallbacks.

**Fallback (an operating system mConfig does not recognise)**

USER scope:
- `~/.<app>/<subPath>`

HOST scope:
- `$PWD/.config/<app>/<subPath>`

### Where new files are created

A write goes into an existing file of the scope whenever it can: the highest-ranked writable one holding the key,
otherwise the highest-ranked writable one. Only when there is none does mConfig create a file (since 0.9.1):

1. in the place the platform's conventions name for new configuration files of that scope, if it can be used;
2. otherwise in the highest-ranked writable location of the scope.

| Platform | USER                                                                                                  | HOST                                                    |
|:---------|:------------------------------------------------------------------------------------------------------|:--------------------------------------------------------|
| Linux    | `$XDG_CONFIG_HOME/<company>/<app>/`, else `~/.config/<company>/<app>/`                                  | `/etc/opt/<company>/<app>/` (setting: `/etc/<app>/`)    |
| macOS    | `$XDG_CONFIG_HOME/<company>/<app>/` if set, else `~/Library/Application Support/<company>/<app>/`      | `/Library/Application Support/<company>/<app>/`         |
| Windows  | `%AppData%\<company>\<app>\`                                                                          | `%ProgramData%\<company>\<app>\`                        |

A directory that does not exist can only be used with `CREATE_MISSING_PATHS`; a directory that already holds a file
of the configuration which may not be written is skipped. Other scopes have no preferred place.

**Why not `/etc/<app>/` or `/etc/xdg/<app>/` on Linux?** Many administrators expect a program's system-wide
configuration in `/etc/<app>/`, and XDG users in `/etc/xdg/<app>/`. mConfig reads both, so files placed there keep
working. It creates new HOST files in `/etc/opt/<company>/<app>/` by default because the company name avoids
collisions between programs of the same name from different vendors, and because that location ranks above
`/etc/<app>/`, so the value written is the one read. XDG defines a write location only for the user
(`XDG_CONFIG_HOME`); `XDG_CONFIG_DIRS` is a list of places to search. To create new HOST files in `/etc/<app>/`, set
`FILES_HOST_CREATE_LOCATION=ETC` ([Config Features](config-features.md)); this changes only where new files go,
not which file wins when reading.

Before 0.9.1 a new file went into the *lowest*-ranked writable location of the scope, so on Linux a new HOST file
landed in `/etc/<app>/` whenever that directory existed.


## The Process

### Layered Stack
When you ask for a ConfigEntry (or just its value) by providing a key, 
the library starts searching.
The normal method is using a layered stack, sorted by the aforementioned scopes.

At top, if enabled, is the cache layer, at RUNTIME scope.
Below it follow the other scopes, down to the PRODUCT scope, 
where you can find the defaults layer.

For each layer, the respective configuration source is asked whether it has
an entry matching the key. The topmost layer which has a valid entry wins,
and you get the ConfigEntry it has found.

If you asked for just the value, not the full ConfigEntry, then the library
tries to return the data found in the Java class matching the type of
value you asked for (e.g. Boolean, Integer, byte array).

### validation 
Note the mention of **valid** data.
You can, and should, provide a ConfigSchema which declares the expected
entries, and some information about them.

#### Schema Components
A schema entry typically includes:
- **Key**: The hierarchical name of the configuration entry.
- **Type**: The expected data type (e.g., `STRING`, `NUMBER`, `BOOLEAN`, `BYTES`, `DATE`, `DURATION`).
- **Default Value**: A fallback value used if the entry is missing from all other layers.
- **Description**: Documentation for the entry, used in reports and UI.
- **Flags**: Metadata like `MANDATORY`, `SECRET`, or `HIDDEN`.
- **Validation Rules**: Patterns or ranges (e.g., regex for strings, min/max for numbers) to ensure data integrity.

#### The Validation Process
When a configuration is accessed:
1. **Discovery**: The library searches for the key through the layered stack.
2. **Type Enforcement**: If a schema is active, the raw data from a layer is checked against the type specified in the schema. If it does not fit (e.g., "abc" for a `NUMBER`), the value is invalid.
3. **Constraint Checking**: The value is checked against validation rules (regex, ranges, enums, named formats, arity).
4. **Outcome**:
   - **Valid**: The entry is returned.
   - **Invalid** (since 0.9.0): the value is reported once per location and key, as a WARNING in the log and a
     `VALIDATION/VALUE_REJECTED` event naming key, scope, location, reason and rule, and what is used instead.
     The value itself is shown as `[REDACTED]` for secret entries. Then:
     - with `ON_INVALID: FALLBACK` (the default), the value is ignored as if not set, and the search continues in
       lower priority layers, down to the schema `DEFAULT`;
     - with `ON_INVALID: FAIL` in the schema entry, or `EXCEPTION_ON_INVALID_ENTRY=true` for entries without it,
       reading the key throws `ConfigException` with reason `INVALID_VALUE` at once.
   - **Nothing valid left**: with `EXCEPTION_ON_MISSING_ENTRY=true` (the default), a `ConfigException` is thrown:
     `INVALID_VALUE` if a rejected value was the reason, `NO_MATCHING_ENTRY` if nothing was configured at all.
     With `false`, the getter returns `null`.

To find invalid values at start-up rather than when a key is first read, call `Configuration.validate()` or
`ConfigFactory.validateAll()` ([Configuration Schemas](configuration-schemas.md#invalid-values-on_invalid)).

#### Schema Activation
When a `ConfigSchema` is activated for a `Configuration`:
- It populates the **Default Layer** (PRODUCT scope) with any default values defined in the schema.
- It provides the metadata required for automated documentation and schema export.
- It acts as a gatekeeper for all data entering the `Configuration` facade, ensuring type safety.

## Changes & Monitoring

There's two different aspects to changes.

First, getting notifications when the *value* of a config entry changes.
This is actively checking, even polling, for changes, to notify your code about
such events. It checks across different storages, formats, and the like.

mConfig provides a subscription mechanism via `subscribeToUpdates(Consumer<ConfigLocation>)`. 
This allows applications (and tools like the `mconfig monitor` command) to react
to configuration changes in real-time.

Second, the automated cache flush for some config sources. For most, reading is
not much effort; but certain ones - especially files and parsing their formats -
are not that cheap. So these are read, parsed, and then cached for some time.

But the cache should not stay indefinitely, it needs to detect changes and/or
refresh automatically. → `ConfigFeature.UPDATE_CHECK_FREQUENCY_MS`





## Behind the Scenes

mConfig uses these concepts for separation of concerns:

* **ConfigStorage** (`ConfigStorageProvider` for the kind, `ConfigStorageInstance` for one configured use) is an
  access medium: filesystem, classpath/JAR resources, Windows registry, environment variables, network services
  such as ZooKeeper or Vault. It provides the technical access. Examples: `FileConfigStorage`, `JARConfigSource`, `EnvVarConfigStorage`,
  `WindowsRegistryConfigSource`, `VaultConfigStorage`, `SchemaDefaultConfigStorage`.

* **ConfigFormat** (`ConfigFormatInterface`) is how a configuration is encoded inside a blob-like storage:
  Java properties, JSON, YAML, TOML, INI, and so on. Files, specifically, come in a number of different
  formats; the format handles the actual parsing and writing.
  The Windows registry is a storage, not a format; like environment variables and Vault, it converts
  its own value types and needs no format.

* **ConfigLocation**: a place where a configuration may be found: storage, storage-specific handle
  (e.g. a directory), and scope. The `ConfigSearchList` of a factory is a list of these.

  Since 0.9.0 the public `ConfigLocation` is read-only: scope, location string, URI. Storages and formats work
  with its SPI subtype `ConfigStorageLocation`, which adds the storage, its opaque handle and the format. One
  location type covers two levels, linked by `getParent()`: a *search location* in the search list, and a
  *layer location* for the place one layer was read from (a specific file, for example).

* **ConfigLayer**: the concrete data read from one location, mapped to hierarchical keys.
  For blob-like storages (files, ZooKeeper BLOBs, JAR resources) a format produces the layer;
  storages with structured data of their own (Windows registry, environment variables, Vault)
  produce it themselves.

**Module naming**: a module named `mConfigSource<Name>` (e.g. `mConfigSourceFilesystem`,
`mConfigSourceVault`) provides a storage, despite "Source" in its name.

```mermaid
erDiagram
    Configuration    }|--|| ConfigFactory : "comes from"
    ConfigFactory    ||--|| ConfigSearchList : has
    ConfigSearchList ||--|{ ConfigLocation : contains
    ConfigLocation   }|--|| ConfigStorage : "accessed through"
    Configuration    ||--|{ ConfigLayer : "stacks"
    ConfigLayer      ||--|| ConfigLocation : "holds its (layer) location"
    ConfigLocation   |o--o| ConfigLocation : "parent (search location)"
    ConfigStorage    ||--o{ ConfigFormat : "may use"

    Configuration    ||--o| ConfigSchema : "may use"
    ConfigSchema     ||--o{ ConfigSchemaEntry : contains
```

**Configuration** : the API interface to access configurations; produces/keeps ConfigEntry instances,
and provides simple access to the values.
A Configuration is built by going through the search list of its ConfigFactory; for each location,
the storage adds the layers it finds, sorted by scope.

*A Configuration object is a way to access configurations in a uniform way.*

#### Anchor
The ConfigFactoryBuilder gathers and combines all the settings.
It creates a **ConfigFactoryInstanceContext** and a ConfigFactory to use it.

The ConfigFactoryInstanceContext is passed to several objects the ConfigFactory
uses, so they can get their respective features, settings, access to a logger,
and so on - it is an internally shared resource.


## Security and Secrets
mConfig has built-in support for sensitive data such as passwords, API keys, and private certificates.

### Secret Redaction
Config entries marked as secrets in the `ConfigSchema` are automatically handled with care:
- Their `toString()` representation is redacted (`[REDACTED]`). (using stars could be ambiguous)
- They are stored in specialized `SecretConfigEntryLeaf` objects.
- In-memory storage uses `byte[]` or `char[]` to allow for clearing the data after use.

### The SecretValue API
For programmatically accessing secrets, mConfig provides the `SecretValue` interface. 
This allows retrieving the sensitive data without it being accidentally converted to a standard `String` that might linger in the Java String Pool.

```java
SecretValue password = config.getSecret("database/password");
byte[] rawBytes = password.getValue();
// ... use and then potentially clear the bytes
```

## Binary Data (BLOBs)
Not all configuration is text-based. mConfig supports Binary Large Objects (BLOBs) for things like license files, binary keys, or certificates.

### Hierarchical BLOBs
In modern formats like JSON and YAML, binary data can be embedded directly.
- **YAML** uses the standard `!!binary` tag.
- **JSON** uses Base64 encoded strings. If a `ConfigSchema` is provided that marks a key as `BYTES` type, mConfig will automatically decode the Base64 string into a byte array.

### Flat Binary Files
For legacy support or specific use cases, an entire file can be treated as a single binary blob. This uses the `binary_file` format and is accessed via the empty string key (`""`).

```java
// Retrieving an entire .bin file as a single blob
Configuration licenseCfg = factory.getConfig("license");
byte[] licenseData = licenseCfg.getBytes("");
```


### Failure Handling

If there is no ConfigEntry found at any layer, and no specific default is found,
the reaction is determined by the ConfigFeature flags set.

(a) return a generic default value depending on the type
(b) throw ConfigException (runtime exception type)
(c) return "null" as ConfigEntry handle, your own code wants to handle the details.
— this will still cause an exception if you are asking for the value only. 

It is recommended, though, that you provide for each config entry you are reading
a default value which is sensible and useful in the context of your use case. 








