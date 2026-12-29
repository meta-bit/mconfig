# Changelog

Condensed per release. Behaviour changes are listed one by one; check them before upgrading.

### 0.9.2

**Compatibility**

* **0.9.x releases may change the API, with notice.** Until now, 0.9.1 to 0.9.9 were to stay compatible with 0.9.0.
  Users asked us to keep changing the API where that gets them the functionality they need, so that promise is
  withdrawn. What stays: every incompatible change is listed here and in the migration guide, with the steps to take;
  a deprecation comes first where that is cheap; the build compares each release with the previous one, so none goes
  unlisted. The stability level in each package's Javadoc (stable, evolving, experimental, internal) now says how
  likely a change is, not that none will come. Stricter behaviour that could break running setups still comes as an
  option first, with the default switched in 0.9.10. The API, including the SPI for module authors, is planned to be
  frozen at 1.0. Details: the versions page of the documentation (5.1).
* **The filesystem settings moved to the filesystem module** (`FilesystemFeatures`, in `mconfigsourcefilesystem`),
  so `ConfigFeature` lists only settings that apply whatever modules are installed, and each module documents its
  own. Code changes one import: `ConfigFeature.ADDITIONAL_RUNTIME_DIRECTORIES` becomes
  `FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES`, likewise `ADDITIONAL_USER_DIRECTORIES` and
  `NO_DEFAULT_DIRECTORIES`; `FILE_MAX_SIZE` becomes `FilesystemFeatures.MAX_SIZE`, `FILE_HOST_CREATE_LOCATION`
  `FilesystemFeatures.HOST_CREATE_LOCATION`. In the component file and in runtime settings their names now start
  with `FILES_` (`FILES_ADDITIONAL_USER_DIRECTORIES`, `FILES_MAX_SIZE`, `MCONFIG_RUNTIME_FILES_MAX_SIZE`); the old
  names keep working until 0.9.10, with a deprecation WARNING. Rules are unchanged: `FILES_NO_DEFAULT_DIRECTORIES`
  is code only, `FILES_MAX_SIZE` may only be lowered from outside code. With `mconfigbasic` or `mconfigstandard`
  nothing else changes; a project that has `mconfigsourcefilesystem` only at run time needs it at compile time to use
  the constants, and a `module-info.java` needs `requires metabit.mconfig.source.filesystem`. Steps: migration
  guide, "Changes in 0.9.2".
* **Bundled defaults: each class path level is read, and only once.** Configuration files shipped on the class path
  are read at `.config/<company>/<app>/`, `.config/<app>/` and `.config/`, the most specific ranking highest; now each
  level reads its own file, so a key missing from a more specific file comes from a less specific one, as with the
  filesystem directories. **Behaviour change:** until 0.9.1 only the most specific file was read, and missing keys
  took the schema `DEFAULT`. That file was also added several times, so `get -v` showed it repeatedly and
  `validateAll()` reported one rejected value up to four times. Locations now name the resource
  (`config:[PRODUCT]:JAR:/.config/acme/app/network.properties`), also in WARNINGs about bundled files. Steps:
  migration guide, "Changes in 0.9.2".
* **The log file of `LOGGING_REDIRECT_TARGET` must be a regular file**, or a symbolic link to one, whichever way the
  value is set. A FIFO (named pipe) that no process read from made `build()` hang while opening it, as opening a FIFO
  for writing waits for a reader; a directory failed silently. Now such a target is
  refused with a WARNING, and another logger takes over. **Behaviour change:** devices are refused too; use `quiet`
  instead of `file:/dev/null`, `stderr` instead of `file:/dev/stderr`. A relative path is still resolved against the
  working directory; the first line mConfig writes into the file now names the resolved path, so a log that ends up
  elsewhere than expected can be traced. A value that is not one of `stdout`, `stderr`, `quiet` or `file:…` still
  means stderr, now with a WARNING. Steps: migration guide, "Changes in 0.9.2".
* **`ConfigFeature.FILENAME_EXTENSION_MAPPINGS` is removed.** mConfig never read it, so it had no effect; code that
  sets it no longer compiles, and a component file naming it gets the unknown-setting WARNING. Which file extensions
  are read is set by the installed format modules and `FILE_FORMAT_READING_PRIORITIES`.
* **Old names of module settings work as runtime settings too**, when the setting itself is one (for module authors:
  a `deprecatedAlias` of a feature offered with `runtimeSetting`).
* **`ConfigEntry.getStorageType()` is now `getStoredType()`.** The old name read like the kind of storage (files,
  Kubernetes); the method tells the type a value has where it is stored (`STRING` for `.properties`). The old name
  still works, deprecated, until 0.9.10; entries implemented against 0.9.1 that override it keep answering through the
  new name. Rename calls and overrides.
* **`HOSTNAME`, `CURRENT_USER_ID` and `CURRENT_PLATFORM_OS` are deprecated** (removed by 0.9.10). They are facts, not
  settings: read `factory.getFacts().get(ConfigFactKey.HOST)` (`USER`, `OS`), assert them with `setFact()`. Until
  then they keep working: they read the facts, and set in code they assert them, `CURRENT_PLATFORM_OS` included.
  `COMPANY_NAME`, `APPLICATION_NAME` and `SUB_PATH` stay settings.
* **The package `org.metabit.platform.support.osdetection` is deprecated** (removed by 0.9.10): `PlatformDetector`,
  `OperatingSystem` and `CPUArchitecture` forward to their counterparts in `org.metabit.platform.support.config.facts`
  (below). Change the imports; `new PlatformDetector().getOs()` becomes `PlatformDetection.operatingSystem()`.
* **The operating system whose directories are searched is the `os` fact.** The filesystem module used the setting
  `CURRENT_PLATFORM_OS`; it now reads the fact, which mConfig detects as before. *Behaviour change only* where the
  fact is asserted: `facts/os=` in the component file or `setFact(ConfigFactKey.OS, …)` now changes the search paths;
  before it had no effect on them.
* **`READ_ONLY` and `WRITE_ONLY` are dropped.** They were never enforced, and schemas using them have been refused
  since 0.9.0; the refusal now says "not supported" instead of "not enforced yet", and the constants
  `ConfigEntry.ConfigEntryFlags.READ_ONLY` / `WRITE_ONLY` are deprecated (removed by 0.9.10). `SENSITIVE` stays,
  planned for 0.9.3.
* **`AUTOMATIC_CONFIG_LOADING` and `CACHE_CONFIGS` are deprecated, removed in 0.9.3.** mConfig has never read them:
  `getConfig()` reads a configuration when called, and a factory always keeps its configurations. Remove them from
  code and component files; nothing changes. After the removal, the names in a file are reported as unknown settings
  (WARNING) and ignored.

**New**

* **`FILES_APPLICATION_DIRECTORY` names the installation's folder** for the APPLICATION scope
  (`FilesystemFeatures.APPLICATION_DIRECTORY`; code, component file, or a runtime setting if the application allows
  those). mConfig then searches `<dir>/.config/<app>/` and `<dir>/<app>/` there, on every operating system, e.g. for
  several instances of one installation, or where mConfig cannot tell the folder the program was started from.
  Absolute paths only.
* **Facts: what mConfig knows about where it runs.** `factory.getFacts()` lists them: the host, the user and the
  operating system as detected, plus what code asserts with `ConfigFactoryBuilder.setFact(ConfigFactKey.ROLE,
  "billing")` and what modules publish. Each fact has its value as found, normalized key forms (lower case, RFC 1123
  host-name rules; for a host `[web01.example.com, web01]`), a stability (`STABLE`, `EPHEMERAL`, `UNKNOWN`) and who
  published it. Code wins over modules, modules over detection; two modules disagreeing make the fact conflicted
  (a WARNING, no key forms) instead of the first one winning. Facts are fixed once the factory is built; the host
  name is still looked up only when first read. The component file may assert facts as `facts/<key>=<value>`
  (`facts/environment=prod`), except `host`, `instance` and `node`: the file ships inside the JAR and would give
  every installation the same value. Modules declare the facts they publish in their descriptor (`.fact(key)`).
* **`mconfig facts`** lists the facts: value, key forms, stability, level, publisher, conflicts; all output formats.
  `search-paths` and `show` start with a context line (host, user, OS, test mode); `search-paths` shows the template
  a keyed location was bound from and marks shared locations. Its JSON output now escapes the location string (a
  Windows path with backslashes gave invalid JSON).
* **ZooKeeper reads nodes per host, role and zone.** `<rootPath>/hosts/<host>` (HOST, full name above short name),
  `<rootPath>/roles/<role>` (CLUSTER, above `/cluster`) and `<rootPath>/zones/<zone>` (CLOUD), so one ensemble holds
  the configuration of many machines, each reading its own. Written only for an asserted (`STABLE`) fact; a detected
  host name never creates a node. Bootstrap setting `keyedLocations=false` switches them off.
* **Operators can set facts through the environment**: `MCONFIG_HOSTNAME`, `MCONFIG_ROLE`, `MCONFIG_CLUSTER`,
  `MCONFIG_ENVIRONMENT`, with `mconfigsourceenvvar`, only if the application allows runtime settings
  (`ALLOW_MCONFIG_RUNTIME_SETTINGS`). They count like `setFact()` in code; code and environment disagreeing make the
  fact conflicted.
* **Kubernetes and AWS tell mConfig where it runs.** Both Kubernetes modules publish the namespace as the fact
  `tenant`. With `readOwnPod=true` in their bootstrap configuration they read their own pod once at start: `role`
  (label `app.kubernetes.io/name`, else `app`), `node`, and `host` = the pod name, `STABLE` for StatefulSet pods (so
  ZooKeeper keeps per-host nodes for them) and `EPHEMERAL` otherwise; this needs RBAC `get` on pods. The AWS module
  publishes `instance`, `zone` and `region` from the EC2 instance metadata service (IMDSv2) with `publishFacts=true`
  (off by default: off EC2 the start would wait for `metadataTimeoutMs`, default 1000). The AWS module now includes the
  SDK's small `imds` artifact (same SDK version).
* **For storage modules: locations keyed by a fact.** `ConfigStorageLocations.keyed(scope, storage, format,
  ConfigFactKey.HOST, "/mconfig/hosts/{host}", form -> root + "/hosts/" + form)` registers one place for many hosts;
  each host reads its own. mConfig binds it once the facts are final, one location per key form, the full host name
  ranking above the short one; reads while the factory starts leave it out, and a fact without usable key forms or
  in conflict binds nothing. Locations of storages in a shared category are marked shared
  (`ConfigStorageLocation.isShared()`, `ConfigStorageLocations.shared()` for others); a shared keyed location is
  written only if the fact is `STABLE`, so a pod name of a Deployment leaves nothing behind. A write refused for
  that reason says so, naming the location. Facts are final once the storages have started, before factory hooks
  and loggers get the factory.
* **`HOSTNAME` and `CURRENT_USER_ID` read the facts.** Set in code (or by a runtime setting), they assert the fact;
  `setFact()` wins over them. `HOSTNAME` in the component file is ignored with a WARNING, for the reason above.
* **Docker/Compose and Podman secrets and systemd credentials, without copying them into a file.** Declare the
  directories in `MOUNTED_SECRETS_DIRECTORIES`, in code or in the component file. `DIR` reads `DIR/<config>/<key>`;
  `admin=/run/secrets` reads every file there as a key of configuration `admin`; `admin=/run/secrets/admin_*` only
  the files starting with `admin_`, with the prefix removed (`admin_password` is key `password`), so one directory
  serves several configurations. systemd: `/run/credentials/<unit>`. Every value is a secret (`getSecret()`,
  `[REDACTED]` in output), in `SESSION` scope unless the entry names another: it hides a `HOST` file's value of the
  same key and an environment variable. Only absolute paths; nothing is detected automatically, and an environment
  variable declares a directory only if the application delegates runtime settings in code (otherwise an outside
  value would choose which file is read as a secret). A declared
  directory that is missing at start gives a WARNING and a `SOURCE_UNAVAILABLE` event. A Compose file secret
  written in place on the host reaches the running process; Swarm and Podman secrets and systemd credentials change
  only with a restart. The CLI takes the same entries as `--secrets-dir` (also with `--exclusive`); `search-paths`
  lists a missing one as "declared, not used". Unlike the setting, the CLI accepts relative paths and `..` in
  `--secrets-dir` and `-P`, which you type yourself, and prints the directory it uses on stderr where it differs. `mconfigstandard` now includes `mconfigsourcemountedsecrets`, which
  does nothing until the setting is set. The storage is called `declared-secrets` and ranks above Kubernetes Secret
  volumes.
* **systemd `ConfigurationDirectory=` is read (Linux).** A service whose unit sets `ConfigurationDirectory=shop`
  finds its configuration in `/etc/shop/network.properties`, directly, without company or application in the path;
  that directory ranks above the other HOST directories (user units: USER, under the home directory). mConfig uses
  `$CONFIGURATION_DIRECTORY` only in the unit's main process, so a helper or the CLI started from the service doesn't
  inherit it, and only if the directory and its parents belong to root (for USER: the current user) and nobody else
  can write them; otherwise a WARNING says why. The check runs again before every read, so a directory that became
  writable for others stops delivering values. This check is a best effort from Java: ACLs, mounts in namespaces
  and security labels are not seen. `FILES_SYSTEMD_CONFIGURATION_DIRECTORY=false` (in code
  `FilesystemFeatures.SYSTEMD_CONFIGURATION_DIRECTORY`) switches it off. **Behaviour
  change:** a service that already sets `ConfigurationDirectory=` and keeps configuration files there now reads
  them, above `/etc/opt/<company>/<app>`. `mconfig search-paths` marks such a directory
  `(from systemd ConfigurationDirectory=)` (`"origin"` in JSON, YAML, TOML).
* **For storage modules: why a location was registered.** `ConfigStorageLocation.getOrigin()` returns a short note
  set with `ConfigStorageLocations.withOrigin(location, "...")`, for diagnostics such as `search-paths`; layers found
  through such a location carry it. A default method, so existing implementations are unaffected.
* **A security page in the documentation** (2.8 Security Model): what mConfig guards against, which data it treats
  as outside data, and how far it trusts configuration locations, with the limits of each check. The general part
  moved there from the secrets page.
* **Writing a secret value: `config.put(key, secretValue, scope)`** (also with a set of scopes). The entry is secret
  by its source, with or without a schema marking the key `SECRET`: `getSecret()` returns it with its `SecretType`,
  output shows `[REDACTED]`. mConfig stores a copy, so you may `erase()` your value right after the call, and a
  reader's `erase()` leaves the stored value alone. A schema entry for the key still applies its checks, as for a
  `SECRET` entry. A file keeps the value but no mark: to read it back as a secret in a later run, mark the key
  `SECRET` in the schema. Binary values (DER keys, certificates) can't be stored in files yet; the text formats write
  them as UTF-8 text, which garbles them (this holds for any binary value). Other `Configuration` implementations
  refuse the write (`NOT_WRITEABLE`) until they implement it.
* **The documentation has new addresses and a new order.** Page addresses no longer carry section numbers
  (`20_scopes.html` is now `scopes.html`), so they stay the same when pages move. The old addresses forward to the new
  pages. The parts are now: introduction, core concepts, using mConfig, examples, reference, versions and upgrades,
  project; the "Snippets Reference" is now the "API Quick Reference". mConfig's own messages link to the published
  pages instead of files on GitHub.
* **`JAR_SHARED_LEVEL_APPLICATION_ONLY`: the shared class path level `.config/` from the application only.** The
  level `.config/<config>.<ext>` is shared by every JAR on the class path, so a library's file there could supply
  values to an application. With this setting of the JAR module (`JarFeatures.SHARED_LEVEL_APPLICATION_ONLY`),
  that level is read only from the application's own class path entry (the JAR started, a Spring Boot JAR's
  `BOOT-INF/classes`, the main class's JAR or class folder); files there in dependency JARs are ignored with a
  WARNING. Off by default; planned to be on from 0.9.10. Until then, a WARNING names a file at that level that is
  read from a dependency JAR: move such configuration to `.config/<company>/<app>/`. Inside servlet containers and
  plugin hosts the application's entry cannot be identified, so with the setting the level supplies nothing there.
  What the setting leaves out is also recorded as an event of the new kind `IGNORED` (below).
* **Detection in one place: `org.metabit.platform.support.config.facts`.** What mConfig finds out about its
  environment, the source of its facts, is gathered in this new package: `PlatformDetection` (operating system, with the
  enums `OperatingSystem` and `CPUArchitecture` moved here unchanged, U-Boot numbers included), `HostDetection`,
  `UserDetection`, and `LaunchDetection` (how the program was started: the JAR, the main class with Spring Boot's
  `Start-Class`, whether a module runs in the program's own class loader; used by the filesystem and JAR modules).
  They work on their own, without building mConfig, and read through a replaceable `Environment`, so other programs
  and tests can use them too. The facts are filled from there only.
* **For module authors: `getFacts()` on `ConfigFactoryContext` and `BootstrapConfigContext`**, read-only, so a module
  reads the facts (operating system, host, …) instead of the deprecated fact-like settings. The filesystem, registry
  and Kubernetes modules use it.
* **New event kind `IGNORED`** (`DISCOVERY` domain): configuration was found but deliberately not used, because a
  setting or rule excludes it; the detail code says what and why, the attribute `resource` names it. Its WARNINGs
  count as failures for `EVENTS_DETAIL_LEVEL=FAILURES_ONLY`. Code that switches over all `ConfigEvent.Kind` values
  sees one more.
* **"Where does this value come from, and what does it override?" in one call.** `mconfig … get <key> --trace`
  lists every place that sets a key, highest priority first, with scope, value and file or URI; it marks the entry
  in use, values the schema rejects (with the reason) and the schema default. Secret values stay `[REDACTED]` unless
  `--reveal`; all output formats. In code, `ConfigUtil.traceKey(cfg, key)` / `printKeyTrace(…)` (`mconfigutil`) give
  the same as text. `getEntryTrace()` now also works on the `mconfigutil` views (`withOverrides()`, `remapped()`,
  `fromProperties()`) and on `CheeseConfiguration`; it threw `UnsupportedOperationException` there.
* **Plain keys in a mounted ConfigMap are reported.** A mounted ConfigMap volume is read as a configuration
  directory, so only keys named like a configuration file (`network.properties`) are read. A key such as `log_level`
  was skipped without a word, and the value looked missing for no visible reason. Now each such key gets a WARNING
  naming it and the two ways out (a file key, or reading the ConfigMap through the API), and an `IGNORED` event with
  detail code `MOUNTED_KEY_IGNORED`, when the mount is added. Both Kubernetes modules.
* **The `mconfig` command needs less of Jackson**, so it brings fewer dependencies and fewer security warnings. It
  reads Kubernetes ConfigMaps and Secrets through the plain Kubernetes module instead of the Fabric8 one: same
  settings, same in-cluster login, and no Jackson 2. It reads and writes YAML files through SnakeYAML, so `set` now
  keeps the comments and order of a YAML file, and `-f yaml` output comes from SnakeYAML too: the same data, but
  quoting may differ from before, and numbers are plain YAML numbers. JSON files and TOML output still go through
  Jackson 3. The `mconfigtools` JAR contains its modules, the plain Kubernetes module now among them: don't put it on
  one class path with the Fabric8 module, as only one Kubernetes module may be there.

**Fixes**

* **`ConfigEntry.getURI()` no longer throws for values from Vault and AWS Secrets Manager.** Their URIs were built
  from the location text, whose `[CLOUD]` is not allowed in a URI, so every such call failed, also in the diagnostics
  recipe that prints the URI of each entry. They now name the place in the secret store: `vault:///<engine>/<path>/<key>`
  and `aws-secrets:///<secret>/<key>`. ZooKeeper URIs no longer fail on znode names with spaces or other characters
  a URI must quote. These forms are interim; mConfig's URIs are being formalized for 0.9.3.
* **The documentation no longer promises five settings that do nothing.** `FALLBACKS_ACROSS_SCOPES`,
  `WRITE_FALLBACK_ACROSS_SCOPES`, `AUTOMATIC_CONFIG_CREATION`, `AUTOMATIC_CONFIG_LOADING` and `CACHE_CONFIGS` were
  described, and partly used in examples, as if they worked; mConfig has never read them. The docs now say so and what
  happens instead: a read goes through all scopes (pass scopes to restrict it), a write stays in its scope and creates
  the configuration where the scope has a writable location, a factory keeps its configurations. Code that sets these
  settings keeps working and is unaffected. Whether the first three get implemented or removed is decided for 0.9.4;
  `AUTOMATIC_CONFIG_LOADING` and `CACHE_CONFIGS` are deprecated (see above).
  Two `put()` descriptions were wrong too: the scope-set `put(key, value, scopes)` writes to the highest-priority scope
  of the set (the design page and its Javadoc said it tried each), and `put(key, value)` without a scope, for a key
  without `WRITE_SCOPE` in the schema, goes to POLICY and is normally refused (its Javadoc promised "the most specific
  available scope"). Name the scope, or give the key a `WRITE_SCOPE`; the choice of scope is decided for 0.9.4. What
  to do when a write is refused, and how to fall back to another scope yourself, is now on the page about writing
  configurations; `CREATE_MISSING_PATHS` has its entry in the settings list.
* **The logger choice in the component file takes effect.** `LOGGING_TO_USE_IN_CONFIGLIB` and
  `LOGGING_REDIRECT_TARGET` in `mconfig.properties` were accepted but had no effect, since mConfig chose its logger
  before reading that file; now it chooses after the file, and code still wins. A logger of a module listed in
  `DISABLED_MODULE_IDS`, or refused, is no longer used. A logger named by `LOGGING_TO_USE_IN_CONFIGLIB` is now
  initialised before use (it was used without, so a logger that needs set-up could stay silent); if it fails, or is
  not installed, the logger with the highest priority is used and a WARNING says so. Messages from the start of
  `build()` reach the chosen logger as before.
* **Spring Boot executable JARs: schemas are found, and `validateAll()` checks them.** In a JAR built by Spring Boot's
  `repackage`, the application's bundled configuration and schemas sit in `BOOT-INF/classes`, and mConfig could not
  list them there ("Failed to scan resources", repeated). Opening a configuration still found its schema, but
  `validateAll()`, which checks every configuration with a known schema, found none and reported nothing: a start-up
  check passed with invalid values. `listAvailableConfigurations()` and the CLI listings were empty too. Now these
  JARs are read as any other, with the loaders of Spring Boot 3.2 and later (`jar:nested:`) and of earlier versions.
* **Deeply nested input is a parse error, no longer a crash.** A TOML file (`mconfigformattoml`), a schema file, an
  AWS secret value or a Kubernetes API response nested thousands of levels deep (10 KB are enough) overflowed the
  stack, and the `StackOverflowError` reached the application. Now more than 128 levels are refused like any other
  broken input: a TOML file or schema file is not read and the problem is reported with its line; an AWS secret is
  taken whole under the key `value`, as other secrets that are not flat JSON; a Kubernetes read counts as failed (the
  values read before stay, reported). In TOML, table headers and dotted keys count towards the depth too. The
  Jackson- and SnakeYAML-based formats were already protected by their libraries' limits.
* **A Kubernetes response that could not be parsed gave a partial configuration**: the keys before the broken part,
  with a WARNING. Now it is a failed read, as a server error is.
* **macOS is recognised.** It reports itself as "Mac OS X", which mConfig did not recognise, so the macOS search
  paths of 0.9.1 were never used and macOS got the fallback paths (`~/.<app>`, `./.config/<app>`). **Behaviour
  change** for macOS: Application Support, `~/.config` and Homebrew's `etc` are searched, and new files are created
  in Application Support (USER: `$XDG_CONFIG_HOME` if set). The `os` fact shows `MACOS` (was `INVALID`).
* **The APPLICATION folder is the installation's folder** (Windows, macOS): the folder the program was started from,
  i.e. a jpackage launcher's folder, a native executable's folder, or the folder of the JAR started, where a folder
  named `lib` stands for its parent. Until 0.9.1 it was the folder of mConfig's own filesystem JAR, which is right
  only for a single ("fat") JAR. **Behaviour change** for `bin/` + `lib/` layouts: configuration in
  `<root>/lib/.config/<app>/` moves to `<root>/.config/<app>/`; mConfig names configuration still found at the old
  place in a WARNING (until 0.9.10). Programs started from a class folder (IDE, `mvn exec`), inside a container
  (servlet container, plugin host) or from a jlink image have no APPLICATION folder, rather than a wrong one: in a
  class folder, the bundled defaults would have been read a second time, above the administrator's HOST settings.
  An executable Spring Boot JAR counts as an installation (its folder), not as a container. For these cases and for launchers mConfig does not recognise, set `FILES_APPLICATION_DIRECTORY`.
* **FreeBSD, OpenBSD, NetBSD, DragonFly BSD, Solaris, HP-UX and QNX get the Unix search paths** (XDG, `/etc`,
  `/etc/opt`, `/usr/local/etc`) instead of the fallback paths. **Behaviour change** for these systems. Android is told
  apart from Linux now (fact `os` = `ANDROID`), but keeps the Linux paths for the time being. AIX, which came out as
  Linux, is `AIX` now, with the same paths as before. iOS, z/OS, IBM i and Haiku are recognised (`IOS`, `Z_OS`,
  `IBM_I`, `HAIKU`) and keep the fallback paths until their own layouts are supported.
* **Only known operating system names are recognised.** A name that merely contains another system's name is no
  longer guessed: "Darwin" was taken for macOS, but runtimes on iOS reported it too, and no current Java on macOS
  does; MINIX and other names containing "nix" were taken for Linux. These now get the fallback paths; where the old paths
  are wanted, assert the fact in code: `setFact(ConfigFactKey.OS, "LINUX")`.
* **A `SecretValue` handed to a configuration cursor** (`cursor.put(key, value, scope)`) was stored as the object's
  identity text (`…BasicSecretValue@1a2b`); `cursor.setValue()` and `ConfigEntry.putValue()` stored the object itself
  in a plain entry, unmarked, handed out to every reader. Both now store a secret entry with its own copy.
* **Behaviour change: a `SecretValue` written to a key the schema marks `SECRET` is copied.** Before, the entry held
  the caller's object: erasing it after the write wiped the stored secret, and closing the configuration erased the
  caller's object.
* `OperatingSystem.ELF` had the value 20, which is `UNITY`'s; it is 29 now, as in U-Boot's table the enum follows.
* **The `mconfig` CLI reports unknown options instead of ignoring them.** An option it does not know, or a surplus
  argument, ends it with exit code 2 and a message naming it. Until 0.9.1 such options were dropped without a word:
  `-o JSON`, which the documentation listed by mistake, left the output human-readable, and scripts did not notice.
  **Behaviour change** for scripts that pass such an option: correct it (the output format is `-f`/`--format`,
  with `HUMAN`, `JSON`, `CSV`, `YAML`, `TOML`). The documentation of the shared options is corrected and complete.
* **`FILES_ADDITIONAL_RUNTIME_DIRECTORIES` / `FILES_ADDITIONAL_USER_DIRECTORIES`: a WARNING for relative paths and
  `..`.** A relative entry resolves against the working directory, so the directory searched changed with how the
  program was started, without a word. Such entries are still used; the WARNING names the entry and the working
  directory. Use absolute paths.
* **CLI: `MCONFIG_ADDITIONAL_USER_DIRECTORIES` / `MCONFIG_ADDITIONAL_RUNTIME_DIRECTORIES` are checked like `-P`.**
  The shell environment is outside input, but these variables reached the library unchanged. Now a misspelt scope
  name stops the tool with an error, relative paths and `..` are resolved, stderr notes the directory used where that
  changes the path, and empty entries (an empty path meant the working directory) are skipped.
* **The secret examples wipe the `char[]` from `getChars()`.** Several hand-written examples called only `erase()`,
  which wipes the `SecretValue`'s own buffer but not the copy `getChars()` handed out; they now wipe it in `finally`,
  as the compiled templates did already.

### 0.9.1

**New**

* **`mconfig schema check <file|dir>…` checks schema files before they ship.** It reads them with the same rules and
  parser mConfig uses at run time, without starting an application: each problem on its own line (JSON syntax
  errors with line and column), then the warnings (unknown keys, a `DEFAULT` that does not fit its `TYPE`).
  Directories are searched for `*.mconfig-schema.json`. Exit code 0 if every file would be loaded, 1 if one would be
  refused, 2 if a path does not exist; `--strict` fails on warnings too, `-f JSON` for CI. For a file that mentions
  `SECRET`, a syntax error comes without the parser's text, which may quote a value. Documentation: "4.1.2
  Subcommands". For code: `ConfigSchemaException.getProblems()` lists the reasons a schema was refused one by one.
* **`mconfig` reads directories outside the normal search.** `-P [SCOPE:]DIR` adds a directory (a temporary one, a
  copy from a support case), RUNTIME scope unless one is given; with `--exclusive` only the given directories are
  read, without standard directories, environment variables or bundled files. A file can stand in place of the
  vector: `mconfig show /tmp/case/network.yaml` reads that file's directory only, with `network` as the
  configuration. `%SCOPE` at the end of the vector is short for `-S` (`...@port%HOST`). Documentation: "4.1.3" and
  "4.1.4".
* **`NO_DEFAULT_DIRECTORIES` works** (it had no effect): the filesystem storage then searches only the directories
  in `ADDITIONAL_RUNTIME_DIRECTORIES` / `ADDITIONAL_USER_DIRECTORIES`. Code only, since it also leaves out the
  POLICY directories.

**Fixed**

* **JSON syntax errors name the right line.** Errors in schema files (and other JSON mConfig parses itself, such as
  AWS and Kubernetes responses) gave a line number one too low; the message also ran text and position together
  (`must be strings2:34`, now `must be strings at 2:34`).

* **A configuration directory you may not read no longer goes unnoticed.** A program running with fewer rights than
  the service it inspects, such as `mconfig` run by an operator while the service runs as root, silently showed a
  plausible but different value: one from a lower scope, or the schema default. Now mConfig logs a warning for each
  such directory and records a `SKIPPED_PERMISSION_DENIED` event, also at the default `EVENTS_DETAIL_LEVEL`
  (`FAILURES_ONLY`); the same for a directory hidden by a parent you may not enter. The directory stays in the
  search list, so once its permissions allow reading, its files are read without a restart. *Behaviour changes:*
  `factory.getEvents()` can now contain this event at the default level; a directory you may enter but not list
  (`0711`) used to be ignored and is now read (its files by name), without a warning.
* **`mconfig` says when its result may be incomplete.** Every command warns on stderr about directories it may not
  read; `search-paths` lists them marked `(unreadable)` (`"readable": false` in JSON, YAML and TOML, a `Readable`
  column in CSV) and shows the subdirectory in its heading. `get`, `show`, `list`, `search-paths` and `validate` then
  end with the new exit code 3 instead of 0. Documentation: "4.1.7 Directories You May Not Read, and Exit Codes".
* **An entry reports the type its schema declares.** `ConfigEntry.getType()` answered the storage's type: STRING for
  every value from a `.properties` file or an environment variable and for every schema default, although its
  documentation promised the schema's type. `mconfig get` therefore showed `Type: STRING` for booleans and numbers,
  and `-f JSON` gave `"true"` and `"5"` instead of `true` and `5`. Now `getType()` answers the declared type, the new
  `ConfigEntry.getStorageType()` answers the stored one, and `mconfig get` shows both where they differ
  (`Stored as:`). An entry without `TYPE` declares STRING. *Behaviour changes:* code that switched on `getType()`
  sees the declared type for entries a schema covers; schema checks still look at the stored type, so what is
  accepted or rejected is unchanged.
* **Schema defaults are typed when the schema is loaded**: `"DEFAULT": 5` of a NUMBER is a number, a BYTES default
  is the bytes its Base64 or hex text stands for (`getString()` of a BYTES value held as bytes gives Base64). A
  default that does not match its own TYPE or PATTERN is now named in a warning at load; as before, it is not used
  and `validate()` reports it. Their location is named after the configuration (`schema-defaults:/<config>`)
  instead of an internal object name that changed on every run.
* **BYTES values stored as text are decoded when read**, also by `getSecret()`: a key declared
  `"TYPE": "BYTES", "SECRET": true` with a Base64 line in a `.properties` file gives the key's bytes, no longer the
  bytes of its Base64 text. *Check this if you read such keys and decoded them yourself.*
* **A schema entry without `TYPE` no longer fails when its key is read** (it threw a `NullPointerException`); it is
  checked as STRING.
* **`mconfig show` no longer stops at a key without a valid value**; the key is left out, the library warns about the
  rejected value.
* **Linux: the `XDG_CONFIG_DIRS` directories (default `/etc/xdg/<app>`) now respect the subdirectory** of a
  `company:app:sub:config` lookup, like every other location; before, files there were found for the subdirectory's
  configurations too.
* **Linux: the first `XDG_CONFIG_DIRS` entry now ranks highest**, as the XDG specification says; mConfig let the last
  one win. This matters only when the variable lists two or more directories, as Ubuntu desktop sessions do
  (`/etc/xdg/xdg-ubuntu:/etc/xdg`). *Behaviour change:* if the same key is set in two of these directories, the value
  from the earlier-listed one is now used.
* **A configuration file written or changed while the program runs keeps its rank.** A file created by `put()`, or
  a file changed on disk and read anew, was placed above every other file of its scope until the next restart; after
  the restart the file's usual rank applied, so the program could read a different value than before. A changed file
  also left its previous content in place, below the new one. Now such a file ranks as at start-up, in the running
  program and after a restart.
* **Test mode: your own test directories override the bundled test resources.** Directories given with
  `setTestConfigPaths()` or `TESTMODE_DIRECTORIES` ranked below `src/test/resources/config/<SCOPE>`, although they
  are meant as overrides; a `put()` could then write into a bundled test file in your source tree. Now they rank
  highest in their scope, the first one listed highest, and a `put()` at their scope writes only into them, also for
  a key a bundled test file holds. *Behaviour change (tests only):* where a test directory and a
  bundled test file hold the same key, the test directory's value is now used.
* **A write that does not take effect is reported.** When a layer ranking higher than the one written to holds the
  same key, reads keep returning that layer's value; the write succeeded, and nothing said so. Now mConfig logs it and
  records a `WRITE/SHADOWED` event naming both locations, never a value: a WARNING when the winning layer is in the
  same scope (typically a read-only file), also at the default `EVENTS_DETAIL_LEVEL`; INFO when it is a higher scope.
  New constant `ConfigEvent.Kind.SHADOWED`.
* **New files go where the platform expects them.** When a write needs a new file, mConfig now creates it in the
  place the platform's conventions name for that scope: on Linux `~/.config/<company>/<app>/` (or
  `$XDG_CONFIG_HOME`) and `/etc/opt/<company>/<app>/`, on macOS Application Support, on Windows `%AppData%` and
  `%ProgramData%`; if that place cannot be used, in the highest-ranked writable location of the scope. Before, the
  *lowest*-ranked writable location was used, so on Linux a new HOST file landed in the legacy `/etc/<app>/` whenever
  it existed. New setting `FILE_HOST_CREATE_LOCATION=ETC` creates new Linux HOST files in `/etc/<app>/` instead; the
  read order is not changed. *Behaviour change:* new files may be created in another directory than before; existing
  files are written where they are. Documentation: "2.1 How it works", "Where new files are created".
* **No second file next to a read-only one.** A write that needed a new file could create one in another format
  (`app.ini`) beside an existing read-only `app.properties` in the same directory, or read the read-only file a second
  time as if it had been created. Now such a directory is skipped and the next location is tried.
* **Writes go only where they can be kept.** Whether an existing file could be written to was left to its format, and
  most formats did not ask whether the place may be written to. So a `put` could change a value that could never be
  saved, and the change was lost at the next start. Now mConfig writes into an existing configuration only if its
  format can write the content back *and* its location may be written to. *Behaviour changes:* a `put` is refused
  (`ConfigException`, reason `NOT_WRITEABLE`) instead of changing a value in memory only for
  * a JSON or YAML file bundled in the JAR (PRODUCT scope);
  * the Windows registry, both modules;
  * a file in a macOS `Library/Preferences` directory (read-only since this release), which was written to before.

  `findWriteTarget()` and `isWriteable()` of a configuration agree with this, and `mconfig list` shows a file in a
  read-only location as not writeable.
* **`SCHEMA_STRICT_MODE` works.** It had no effect: keys a schema does not declare were read as if it were off. Now,
  in a configuration that has a schema, reading such a key finds no value (a `VALUE_REJECTED` event, reason
  `UNDEFINED_KEY`) and writing one fails with `INPUT_INVALID`; configurations without a schema are not affected.
  *Behaviour change:* if you set it, undeclared keys are now refused, including in the bootstrap configurations of
  modules (`vault.properties`, …) that declare a schema.
* **Giving a configuration another schema replaces the previous schema's defaults**; they stayed and mixed with the
  new ones. `SCHEMA_RESETS_DEFAULTS`, meant to choose this, never had an effect; it is deprecated and goes in 0.9.10.
  `ConfigSchema.init()` was never called; it is deprecated too and does nothing now.
* **A refused schema says why.** When a schema was refused with an unexpected error, for example an unknown feature
  in a `MANDATORY` block, the message was only "No ConfigSchemaFactory found that can parse the provided JSON". Now
  the actual refusal is the exception's cause.
* **A schema entry without `KEY` refuses the schema**, like a mistyped property; it was a warning, and the entry
  applied to nothing. This also catches the shape `[ { "NAME": ..., "ENTRIES": [ ... ] } ]`, which was read as one such
  entry, so the whole schema silently did nothing. The refusal names the entry's properties. *Behaviour change:* a
  schema that loaded with that warning is now refused; write it as an array of entries, or as an object with `NAME`
  and `ENTRIES` (2.3 Configuration Schemas).
* **A schema property with a value of the wrong kind refuses the schema, with a reason.** `"SECRET": "yes"` meant
  `false`, so the value was not protected and nothing said so; `"MANDATORY": true` was ignored, so the entry was not
  mandatory; `"EXISTS": "true"` in a `MANDATORY` block switched the check off. Other wrong kinds ended in a Java
  message such as "class java.lang.String cannot be cast to class java.lang.Number" or "No enum constant". Now
  `SECRET` and `HIDDEN` take `true` or `false` only, `TYPE`, `FLAGS`, `WRITE_SCOPE` and `ON_INVALID` one of their
  values, `MINARITY`/`MAXARITY` an integer, `ARITY` a number or a range such as `1..*`, and the reason names entry,
  property and what is allowed. `mconfig schema check` shows it, also for files that mention `SECRET`. A `DEFAULT`
  given as an object (stored as the text `{x=1}`) is refused as well; inside a list, objects and lists were dropped
  without a word. A `PATTERN` that does not compile as a regular expression, and a `NAME` that is not a string, are
  refused with such a reason too (they ended in Java's own message). Where a whole number is expected, `2.0` counts
  as `2`, as in JSON itself.
  *Behaviour change:* a schema with such a value is refused instead of loading with the value misread.
* **Meta-schema for schema files.** `mconfigschema` contains `META-INF/mconfig/mconfig-schema.meta.json`, a JSON
  Schema (draft-07) for `.mconfig-schema.json` files in their canonical form, for editors and CI checks. Every file it
  accepts, mConfig accepts too; the build checks this. It flags what mConfig reads leniently, such as lower-case
  property names. One limit: mConfig reads `PATTERN` as a Java regular expression, so a validator using JavaScript
  regular expressions may accept a rare pattern that mConfig refuses. It is published at
  `https://meta-bit.github.io/mconfig/schemas/mconfig-schema.meta.json` and listed in the SchemaStore catalog, so
  IntelliJ IDEA, VS Code and other editors using that catalog check and complete `*.mconfig-schema.json` files
  without any setting.
* **JSON numbers with a large exponent keep it.** mConfig's own JSON reader (schema files; AWS and Kubernetes
  responses) read a number with an exponent beyond ±307, such as `1e400`, as `1`.
* **A check in a `MANDATORY` block on a type it does not apply to refuses the schema**, such as `EXISTS` on a
  `STRING` entry or `REQUIRE_OFFSET` on a `DATE`; it was ignored, so the requirement was never checked.
* **`SCOPES` in a schema entry refuses the schema** as not enforced yet. It was read, but never applied: the value
  was taken from any scope. Enforcing it is planned.
* **`SCHEME` and `REQUIRE_PATH` in a `MANDATORY` block refuse the schema** (`UNKNOWN_MANDATORY_FEATURE`). They were
  accepted, but nothing checked them, while the block promises that every requirement in it is met. The temporal
  checks `AFTER`, `BEFORE` and `REQUIRE_OFFSET` work inside the block only; the documentation said they worked directly
  on the entry too, where they are ignored with a warning.
* **JSON Schema (`mconfigformatjsonschema`) accepts numbers and booleans from text formats.** A value from a
  `.properties` or INI file or an environment variable is text, and a JSON Schema `"type": "integer"`, `"number"` or
  `"boolean"` rejected every such value, so the key fell back to its default or had none. Now such text is checked as
  the number or boolean it stands for (`5`, `0.5`, `true`, `yes`), including `minimum`/`maximum`; text that is neither
  is still rejected. A key whose type admits strings (`["integer", "string"]`) is checked as text, as before.
* **`getSecret()` keeps a secret store's value intact when a schema covers the key.** A secret from Vault, AWS
  Secrets Manager, Kubernetes or a secret access came back as `PLAIN_TEXT`, copied through a `String`, as soon as a
  schema named its key, also with `"SECRET": true`. Now it comes back as the store delivered it, with its secret type
  (a `PRIVATE_KEY` stays one) and without the copy; a schema `"TYPE": "BYTES"` over a key the store keeps as Base64
  text still gives the decoded bytes. A secret kept in memory (written at RUNTIME or SESSION) is handed out as a copy,
  so calling `erase()` after use, as recommended, no longer wipes the stored value for later reads. *Behaviour change:* for a mounted Kubernetes Secret file under a schema,
  `getSecret().getValue()` now gives the file's bytes exactly, a trailing line break included, as without a schema;
  `getChars()` drops it, as documented.
* **Changes in Vault, AWS Secrets Manager, the Kubernetes API and ZooKeeper reach running configurations.** These
  storages noticed changes (by polling or a watch), but the configuration was never read again, so new values,
  rotated secrets included, arrived only after a restart; hot reload worked for files only. Now a noticed change is
  read anew. If reading anew fails (server unreachable, an error status), the values read before stay in use and a
  `SOURCE_UNAVAILABLE` event says so; mConfig tries again later. "Not found" and "access refused" are answers: those
  values go. *Behaviour change:* Vault and AWS Secrets Manager now read each secret path every `pollIntervalMs`
  (defaults 60 s and 5 min); each read is a call to the service. Set the interval to what you want to pay for, or 0.
* **Every configuration reading a changed source is told, after it has the new values.** Where several
  `Configuration` instances read one source (the same configuration opened with different schemas), only the first
  to check was told and re-read it. Subscribers (`subscribeToUpdates`) were sometimes told before the new values were
  read; entry subscribers were one change behind, reading the old value. Now every instance reads the change, and
  subscribers are told afterwards, once per changed layer, and only when a value actually differs; a configuration
  file created after subscribing, or a layer `put()` creates, tells them too. For the comparison mConfig keeps a
  keyed hash of each value while anyone is subscribed, no longer the values themselves (secrets were kept as text).
  One background thread per factory checks for changes, instead of one per configuration; a closed configuration
  leaves no thread behind.
* **Kubernetes watches no longer go quiet.** A watch the API server ends (after its timeout, typically 30 to 60
  minutes, or on an error) is started anew after the resource is read again, so changes made meanwhile arrive;
  before, nothing was watched until the configuration was opened again. The start of a watch no longer counts as a
  change, and only the event type counts (before, the word "ADDED" in a value did). Changes are noticed per
  ConfigMap or Secret; one change could be taken by another resource's configuration before. A rotated mounted
  Secret volume is noticed too, without reading the files' contents for the check.
* **`UPDATE_CHECK_FREQUENCY_MS = 0` sees changed files.** This setting means "check on every read"; changed files
  were never seen in it.
* **Test mode: writing a key several times no longer loses values.** Each `put()` at a scope created one more layer
  in the test location; a later re-read of the location then found only the newest, empty one.
* **Windows registry:** it reported a change at every check, which had no effect but would now mean reading the
  registry at every interval. It reports none; registry changes are read at the next start, as before.

**Changed (macOS, experimental)**

* **macOS search paths follow Apple's and the command-line conventions** (behaviour change for existing macOS
  setups). New: `~/.config/[<company>/]<app>/` also without `XDG_CONFIG_HOME`, as the documentation already said;
  Homebrew's `/usr/local/etc/<app>/` and `/opt/homebrew/etc/<app>/` at HOST scope. The locations next to the JAR
  (APPLICATION) are laid out as on Windows, `<appDir>/[.config/]<app>/<sub>`, and are not searched inside an `.app`
  bundle. The `Library/Preferences` directories are still read, but now rank lowest in their scope and mConfig no
  longer creates files there: they belong to macOS's preferences interface, and Apple asks applications not to
  create files in them. *Why:* Application Support is Apple's place for configuration files; Preferences is not.
  Documentation: "2.1 How it works", macOS.

**Changed: `put()` tells what it did** (incompatible with 0.9.0 for compiled code; your source compiles unchanged)

* **`put()` returns a `ConfigWriteResult`**: where the value was written (`getLocation()`, `getScope()`), whether a
  file was created for it (`isCreated()`), and whether reads now return it (`isEffective()`); if not, which location
  wins (`getShadowingLocation()`), and the events of the write. All `put` variants of `Configuration`, and
  `ConfigCursor.put`. *Why:* a write could succeed and still not take effect, and the caller had no way to see it
  short of reading back and comparing; for a configuration library, "where did my value go" is the question after
  every write. *Why now and not at 1.0:* a separate method now and a changed `put()` later would mean two changes
  for everyone. *Upgrading:* recompile code that calls `put()`, also libraries built against 0.9.0 (otherwise
  `NoSuchMethodError` at the first write); own `Configuration` implementations and wrappers return the result.
  "4.8 Migrating to 0.9", "Changes in 0.9.1".
* `mconfig set` warns on stderr when the value written is not the one read, naming the location that wins.
* *Behaviour changes:* `put(key, value, scopes)` with an empty set of scopes, and a `null` value written to a BLOB
  configuration, throw `ConfigException` (`ARGUMENT_INVALID`) instead of doing nothing silently. A BLOB write goes
  into the first writable blob of its scope only (it went on to create another file in the same scope), and throws
  `NOT_WRITEABLE` when nothing could be written (it reported nothing).

**For module authors**

* **New: preferred creation locations.** `ConfigStorageInstance.isPreferredCreationLocation(location)` (default false)
  marks the search location where new configurations of its scope are best created; mConfig tries those first, then
  the other writable locations of the scope, highest-ranked first. The filesystem storage marks the platform's places
  ("Where new files are created").
* **New: read-only search locations.** `ConfigStorageLocations.readOnly(scope, storage, format, handle)` makes a
  location that is read, but where no configuration is created and which is never named as a write target, even if
  its storage could write. `ConfigLocation.isWriteable()` is false for it and for every location found through it.
  `isWriteable()` of other locations now asks the storage when called rather than when the location was made, so a
  storage that becomes writeable later (a secret store once opened) is reflected. The filesystem storage uses this for
  the macOS Preferences directories.
* **A layer's `isWriteable()` answers only for its format**: whether the format can write this content back (false,
  for example, for a JSON document whose root is an array). Whether the place may be written to is the location's
  `isWriteable()`; mConfig combines both before every write. Formats need not copy the location's answer into their
  layers; the TOML and INI formats no longer do. A storage that lists configurations should report one in a
  read-only location as not writeable.
* **Renamed: the interface for single secrets on request** (incompatible with 0.9.0, without a deprecation period).
  `ConfigSecretsProvider` is now `ConfigSecretAccess` (`getProviderID()` → `getAccessID()`), `ConfigSecretsInstance`
  is now `ConfigSecretAccessInstance`, the descriptor method `.secretsProvider(…)` is `.secretAccess(…)`
  (`ContributionKind.SECRET_ACCESS`), and the event detail code `SECRETS_PROVIDER_UNAVAILABLE` is
  `SECRET_ACCESS_UNAVAILABLE`. Methods and behaviour are unchanged. *Why:* "secrets provider" commonly means any
  integration that supplies secrets, Vault included; using it for this one interface made the documentation say that
  mConfig has no secrets provider, while it reads secrets from Vault, AWS Secrets Manager and Kubernetes. *Why without
  deprecation:* the interface is marked *evolving*, and no implementation outside mConfig for this interface is known; 
  if you have one, rename the types and the descriptor call. The documentation now says *secret store* for the external system,
  *connector* for the module that reaches it, and *direct* or *mediated access* for whether an external system sits
  between mConfig and the secret (Glossary).

### 0.9.0

0.9.0 is the base of the 0.9 line. It contains every incompatible change planned for 0.9, so that 0.9.1 and later
releases of the line up to at least 0.9.10 stay compatible with it; removals announced for later are marked with their release (0.9.10).
(0.8.18 was not released; its content is in this release.) Who is affected, and what to change step by step: the
documentation page "4.8 Migrating to 0.9" (`documentation/src/site/markdown/migrating-to-0-9.md`).

**Overview**

0.8 grew feature by feature. 0.9.0 puts the parts on a common footing before 1.0, along seven decisions; the
sections below are grouped by them where it helps.

1. **Modules announce themselves.** Every module describes itself (its settings, what it contributes, which job it
   does) before the factory starts. *Why:* modules used to be discovered as their classes happened to load; settings
   were silently ignored, the module path behaved differently from the class path, and nobody could see which parts
   were active. *Decisions:* a part that can't start is left out with a warning instead of stopping the application;
   two modules doing the same job are both refused rather than one chosen silently; `mconfig modules` shows every
   decision.
2. **Each component configures itself.** mConfig settings come from the component's own file; a module's connection
   settings (Vault, AWS, ZooKeeper, Kubernetes) are ordinary configuration of the application, with defaults in a
   schema the module bundles. *Why:* several libraries using mConfig in one process must not configure each other.
3. **A schema is a contract.** What a schema promises is enforced, or the schema is refused; never silently ignored.
   Rejected values are reported, "invalid" is told apart from "missing", and the whole configuration can be checked at
   start-up. *Why:* a value silently replaced by a default is worse than an error.
4. **Deployment sources rank where operators expect them.** Environment variables and mounted Kubernetes volumes are
   session configuration from the deployment; within a scope, storages rank by kind (secret store > deployment >
   local files > bundled). *Why:* what the pod spec or the CI job sets should win over a file left on a disk.
5. **Secrets stay secret, values stay traceable.** Secret values are `SecretValue` everywhere, never `String` tokens,
   and are wiped at close; secret stores share one interface. Where a value comes from always stays visible. *Why:*
   accidental disclosure is the realistic risk, and a value you can't trace you can't correct.
6. **Outside data is bounded.** Size limits, regular files only, UTF-8, strict INI, checked Kubernetes names. A limit
   can be tightened from outside, loosened only in code. *Why:* files and the environment can come from anyone; code
   is the application's own decision.
7. **A clear public API.** Stable module names, internal packages no longer exported, a stability level for every
   package, reproducible builds. *Why:* users need to know what they can rely on. Compatibility within the line is
   planned up to 0.9.10 at least; if feedback brings important suggestions for the API, they go in before 1.0.

**New**

*Validation and tracing*
* **Validation at start-up:** `factory.validateAll()` (every configuration with a known schema, opened or not) and
  `Configuration.validate()` return the `VALUE_REJECTED` events of all values, without throwing: refuse to start on
  invalid configuration instead of finding out on first use. A schema entry with `"ON_INVALID": "FAIL"` (JSON Schema:
  `x-mconfig-on-invalid`; or `EXCEPTION_ON_INVALID_ENTRY=true` for entries without it) makes reading a rejected value
  throw `INVALID_VALUE` at once, without falling back; the default stays `FALLBACK`. `ValidationResult` gives reason
  and rule, never the value. The `mConfigUtil` views don't validate; validate their source.
* **Where does a value come from?** `Configuration.getEntryTrace(key)` lists every entry for a key, highest priority
  first, schema default last, including rejected values (`ConfigEntry.getValidationResult()`).
  `Configuration.findWriteTarget(key, scope)` says where `put(key, value, scope)` would write, without writing.
* **Entry URIs point at the entry:** for JSON, JSON5, YAML and TOML files `ConfigEntry.getURI()` ends with a JSON
  Pointer fragment (`…/net.json#/server/port`). Fragments are encoded per RFC 3986 (`/` and `~` stay readable, a space
  is `%20`).
* **Schema file edition:** a schema may carry `"EDITION": <integer>` (absent = 1). This release reads edition 1 and
  refuses a higher one, so that a future incompatible schema format is refused by older readers, not misread.

*Formats and sources*
* **Lists in JSON, YAML and TOML (Jackson) files** are read as one `MULTIPLE_STRINGS` entry (`getListOfStrings()`),
  each element in its text form (`[80, 443]` → `"80"`, `"443"`). Arrays of objects or arrays are not readable and not
  listed.
* **`FilesSource.directory(path).scope(scope).build()`** adds a directory of configuration files with
  `addSource(…)`, read and written like the standard directories; it need not exist yet.
* **Module `mconfigsourcemountedsecrets`:** secret directories with one file per key (Kubernetes Secret volumes, and
  any platform that mounts secrets this way).

*Diagnostics and tools*
* **Diagnostics:** `ConfigFactoryDiagnostics.of(factory)` reports every decision about modules and their contributions
  (accepted or refused, and why), the storage order within each scope, and the storage instances; `mconfig modules`
  shows it on the command line. For people, not for parsing (stability: evolving).
* **CLI:** with company and application given (`MCONFIG_COMPANY` / `MCONFIG_APP` or `-c` / `-a`), a single word is the
  configuration name (`mconfig mailer show`). `mconfig list` warns about search-path directories it can't read; the
  storage records them as `DISCOVERY/SKIPPED_PERMISSION_DENIED` events.

*Project*
* **API stability in the Javadoc:** every exported package says how far you can rely on it: stable, evolving,
  experimental or internal ("Versions" page).
* **Reproducible builds:** the same sources give byte-identical JARs.
* **Documentation:** new pages "1.6 Configuring mConfig" (mConfig settings vs. module bootstrap configurations),
  "4.6 Glossary" and "4.8 Migrating to 0.9"; "Invalid values" in "Configuration Schemas"; search paths in "How it
  Works" corrected.

**Security**

*Outside data*
* Size limits on outside input: configuration and schema files (`FILE_MAX_SIZE`, 16 MiB; lowered from anywhere,
  raised only in code), Kubernetes values and mounted secrets (at most 1 MiB, lowering only).
* YAML (SnakeYAML) is read with `SafeConstructor`, so a file can't instantiate classes, now or with future parser
  changes (CodeQL "unsafe deserialization"; reading was not exploitable before).
* Text from outside mConfig is escaped in all log lines, including the component file and the schema export (CWE-117).

*Kubernetes*
* Namespace and resource names go into an API request only if they follow the Kubernetes naming rules; an invalid
  namespace from the ServiceAccount file is ignored with a WARNING (`default` is used). API responses are read with a
  bound (3 MiB, JDK-client module); a refused Secret value is wiped. Certificate checks stay on unless
  `KUBERNETES_TRUST_ALL_CERTIFICATES` is set in code (CWE-295).

*Vault*
* Failed logins and start-ups log error type and HTTP status only, never the driver's text, which may quote Vault's
  response.

**Upgrading**

Most applications need no code change: recompile, and read "Configuration and deployment" below, as some changes
alter which value is used without any change in your code. Who is affected, with a checklist and a search command for
your sources: "4.8 Migrating to 0.9".

**Upgrading: configuration and deployment**

*Deployment sources*
* **Environment variables override configuration in every factory.**
  *If environment variables are enabled* by including the respective mconfig module, with `mconfigsourceenvvar` (included in
  `mconfigstandard` and the CLI), 
  then `<APP>_<CONFIG>_<KEY>` sets a value in the SESSION scope. 
  Escaping: `/` in the key becomes `_`,  a literal `_` becomes `__` (`…_MAX__CONNECTIONS` for `max_connections`).
  Within SESSION: values set in code > environment variables > SESSION files. 
  Earlier releases read environment variables only for a source added in code.
  **Check** what your deployments, CI jobs and containers export with the application's prefix: it now applies. In test
  mode the real environment is read too, plus the variables a test supplies with `setTestEnvironment()` (these win per
  name); `ENVVAR_REAL_ENVIRONMENT_IN_TEST_MODE=false` (`EnvVarFeatures.REAL_ENVIRONMENT_IN_TEST_MODE`) leaves the real
  environment out, and an INFO line names the variables used.
* **Linux: `/etc/<app>/` is read**, as the lowest HOST location: the traditional place for distribution-packaged
  software. 
  `$XDG_CONFIG_DIRS/<app>`, `/etc/opt/[<company>/]<app>/` and `/usr/local/etc/<app>/` override it; a new HOST
  file is created there if the directory exists and is writable. A plain `/etc/` is never searched. **Check** for
  files in `/etc/<app>/`: 0.8.12 to 0.8.17 did not read this directory, so they apply again.
* **Within a scope, storages rank by the kind of source:** `IN_MEMORY` > `SECRET_STORE_LOCAL` > `SECRET_STORE_SHARED` >
  `DEPLOYMENT` > `LOCAL` > `SHARED` > `BUNDLED`; so a secret store outranks deployment values, which outrank local
  files. Scope still ranks first. The default `STORAGE_TYPE_PRIORITIES` is
  `RAM,aws-secrets,vault,envvar,kubernetes,kubernetes-fabric8,kubernetes-mounts,files,registry,registryjni,zookeeper,JAR`;
  a list you set ranks first, other storages follow by kind. It matters only where storages share a scope; Kubernetes
  values, for example, now rank as a deployment source, above files. Reasons and table: "How it works".
* **Locations added with `addSource()` or by factory hooks take their rank in their scope**; among equal ranks the
  one added later wins. Earlier releases put them above everything in their scope: a file location added in SESSION now
  ranks below the environment variables.
* **`put(key, value, SESSION)` of a key that no SESSION file contains stays in memory**; the in-memory layer ranks above
  the files of its scope. A key a writable SESSION file already contains is updated in that file, and an environment
  variable for it still wins. For an in-memory override that always wins, write to `RUNTIME`.

*mConfig settings*
* **mConfig settings come from code, runtime settings and the component file**
  `.config/<company>/<app>/mconfig.properties`, which applies only to the factories of that company and application.
 
  Removed: The global `.config/metabit/mConfig/mconfig.properties` was applied to every factory in the process, other components'
  included; it is no longer read (deprecated since 0.8.15), and each copy found gets a WARNING. 

  Move its settings to the component file. Unknown names in the component file get a WARNING, so a typing error shows.  
  Module settings (`VAULT_…`, `KUBERNETES_…`, `ENVVAR_…`, …) in the component file or runtime settings now take effect reliably.
* **Renamed and removed mConfig settings.** Renamed to their module's prefix: `REGISTRY_BASE_PATH` →
  `WINDOWS_REGISTRY_BASE_PATH`, `AWS_BYPASS_TEST` → `AWS_SECRETS_BYPASS_TEST`, `AWS_BOOTSTRAP_CONFIG_NAME` →
  `AWS_SECRETS_BOOTSTRAP_CONFIG_NAME`, `KUBERNETES_MAX_KEY_SIZE` → `KUBERNETES_MAX_VALUE_SIZE`. Removed, as they had
  no effect: `DEFAULT_ON_MISSING_ENTRY`, `ADDITIONAL_MODULE_PATHS`, `TESTMODE_PARAMETERS`,
  `KUBERNETES_ALLOW_ENV_SECRETS`. Removed with the move to bootstrap configurations: see below. An old name in the
  component file or runtime settings gets the unknown-name WARNING, as does any unknown `MCONFIG_RUNTIME_…` runtime
  setting.

*Schemas and validation*
* **A schema is a contract, like code.** 
  If invalid, it is refused as a whole (`ConfigSchemaException`, naming every offending entry).
  It is refused if it promises something mConfig does not enforce, so a protection can't silently be missing: 
 `FLAGS` with `READ_ONLY`, `WRITE_ONLY`, `SENSITIVE`, or `SECRET` without `"SECRET": true`; an entry key that looks like a typing
  error of a known one (`SECERT`, `DEFUALT`); any key containing `SECRET` (`IS_SECRET`); `SENSITIVE`, `READ_ONLY` or
  `WRITE_ONLY` written as a property.
 For secrets write `"SECRET": true`. 
 Other unknown keys get a WARNING, so schemas written for newer versions still load;
 keys starting with `x-` or `$` are annotations.
 Legacy: Check your schemas - 0.8.15  to 0.8.17 only warned.

* Schema hierarchy: **A schema on the class path applies to the configurations of its own directory level:** `.config/<company>/<app>/`,
  `.config/<app>/`, `.config/`, the most specific first, as for configuration files. It is also looked up by exact name
  when its configuration is opened, so it is found in JARs without directory entries and on the module path. **Move**
  a schema that sits under another company's or application's directory next to its configuration: it no longer
  applies there. (Earlier releases applied any `<name>.mconfig-schema.json` below `.config/` to every component, the
  class-path order deciding between them.)
* **A configured value the schema rejects is reported:** a WARNING and a `VALIDATION/VALUE_REJECTED` event with key,
  scope, location, reason, rule and what is used instead (the value itself is `[REDACTED]` for secrets and never in
  exception messages), once per location and key. Lower layers or the schema `DEFAULT` apply as before. If nothing
  valid remains, reading throws `ConfigException` with the reason `INVALID_VALUE`, naming the rejected locations, so
  "invalid" and "missing" can be told apart. **Check** code that catches `NO_MATCHING_ENTRY` (or, for `getSecret()`,
  `NO_CONFIGURATION_FOUND`) for such keys. In `SCHEMA_STRICT_MODE`, reading a key the schema does not define is
  reported the same way (`UNDEFINED_KEY`).

*Files and formats*
* **Files are read up to `FILE_MAX_SIZE` (default 16 MiB), and only regular files.** A larger configuration or schema
  file is refused as a whole, with a WARNING naming it and a `SOURCE_UNAVAILABLE` event (`FS_DISCOVERY_FILE_TOO_LARGE`);
  lower layers supply its values. The limit holds while reading, so a growing file or a link to an endless device
  can't exceed it. A FIFO, socket or device file named like a configuration file is skipped the same way
  (`FS_DISCOVERY_NOT_REGULAR_FILE`). To read larger files, raise `FILE_MAX_SIZE` in code; runtime settings and the
  component file may only lower it, so whoever controls only files or the environment can't loosen the protection.
  JAR resources are not limited.
* **INI files are strict and round-trip safe.** A malformed line (unclosed `[section`, a line without `=`, an empty
  key) makes the whole file invalid: a WARNING with the line number (never the line's content), and the file is left
  out, so a half-read file can't go unnoticed. Values are written in double quotes where needed (line breaks, `;` or
  `#`), git-config style, and read back unchanged. **Check** hand-written files: a value starting with `"` is read as a
  quoted value (`name = "My App"` gives `My App`; inside quotes `\n`, `\t`, `\"`, `\\` are escapes), and text after
  the closing quote makes the file invalid.
* **INI, YAML (SnakeYAML) and filesystem schema files are UTF-8**, whatever the platform charset; a leading byte order
  mark is ignored. INI and TOML content that is not valid UTF-8 is refused with a WARNING, from any source. **Convert**
  files that earlier releases wrote in a non-UTF-8 platform charset (e.g. Windows cp1252) with non-ASCII content.
* **YAML with SnakeYAML: unquoted `yes`, `no`, `on`, `off` keep their text** (`getString()` gives `NO`), as in the
  Jackson YAML format, avoiding the "Norway problem"; `getBoolean()` still reads them as `true` / `false`. Only `true` and `false` are Boolean
  entries.

*Modules*
* **Two modules that do the same job are not used together:** with both Kubernetes modules, or both Windows registry
  modules on the class path, mConfig uses **neither**, with a WARNING naming the fix and a `SOURCE_UNAVAILABLE` event
  (`MODULE_CAPABILITY_CONFLICT`); `build()` still succeeds. Remove one, or list one by module ID in
  `DISABLED_MODULE_IDS` (`source-kubernetes`, `source-kubernetes-fabric8`, `source-winregistry`,
  `source-winregistry-jni`). Earlier releases ran both side by side.
* **A format or storage that can't start no longer stops the factory**, e.g. a Jackson 3 format on Java 11 or a
  module with a missing dependency: it is left out with a WARNING showing the cause and a `SOURCE_UNAVAILABLE` event
  (`CONTRIBUTION_UNAVAILABLE`). Only a failure in core fails `build()`.

**Module connection settings (Vault, AWS Secrets Manager, ZooKeeper, Kubernetes)**

*Bootstrap configurations*
* A module that connects to an external system reads its connection settings from a **bootstrap configuration of the
  application** (`vault`, `aws`, `zookeeper`, `kubernetes`; renamable with `*_BOOTSTRAP_CONFIG_NAME`), resolved through
  the usual scopes and storages like any configuration. The module bundles its schema, so defaults and types apply
  wherever the configuration comes from; an application's own schema of the same name replaces it, with a WARNING.
  mConfig settings remain only for module-wide switches (bootstrap configuration name, `*_BYPASS_TEST`, size limits).
  Keys have no module prefix, group with `/` (in properties files a dot is part of the key), are camelCase, and
  durations carry their unit. Old keys are ignored. Renamed:
  * Vault (`vault.properties`): `auth.kubernetes.role` → `auth/kubernetes/role`, `auth.kubernetes.mount` →
    `auth/kubernetes/mount`, `auth.kubernetes.tokenPath` → `auth/kubernetes/tokenPath` (default: the standard
    ServiceAccount token path), `auth.allowInsecureTransport` → `auth/allowInsecureTransport`, `pollInterval` →
    `pollIntervalMs`. Vault no longer takes the Kubernetes module's token path.
  * AWS Secrets Manager (`aws.properties`): `pollInterval` → `pollIntervalMs`. Without `region`, the AWS SDK's default
    region chain applies.
  * ZooKeeper (`zookeeper.*`): `zookeeper/connectString` → `connectString`, likewise `rootPath`, `sessionTimeoutMs`,
    `retryBaseSleepMs`, `retryMaxRetries`. The settings `ZOOKEEPER_CONNECT_STRING`, `ZOOKEEPER_ROOT_PATH`,
    `ZOOKEEPER_SESSION_TIMEOUT_MS`, `ZOOKEEPER_RETRY_BASE_SLEEP_MS`, `ZOOKEEPER_RETRY_MAX_RETRIES` are removed.
  * Kubernetes, both modules (`kubernetes.*`): `apiEndpoint`, `namespace`, `configDirs`, `secretsDirs`
    (comma-separated), `serviceAccount/tokenPath`, `serviceAccount/namespacePath`, `serviceAccount/caCertPath`,
    `allowInsecureTransport`. They replace the settings `KUBERNETES_API_ENDPOINT`, `KUBERNETES_NAMESPACE`,
    `KUBERNETES_CONFIG_DIR_PATHS`, `KUBERNETES_SECRETS_DIR_PATHS`, `KUBERNETES_SA_TOKEN_PATH`,
    `KUBERNETES_SA_NAMESPACE_PATH`, `KUBERNETES_SA_CA_CERT_PATH`, `KUBERNETES_ALLOW_INSECURE_TRANSPORT` and the
    runtime settings `MCONFIG_RUNTIME_KUBERNETES_…`, which are removed. Kept as settings: `KUBERNETES_BYPASS_TEST`,
    `KUBERNETES_MAX_VALUE_SIZE`, `KUBERNETES_TRUST_ALL_CERTIFICATES`, and the new `KUBERNETES_BOOTSTRAP_CONFIG_NAME`.
    In a pod, set keys as environment variables (`<APP>_KUBERNETES_APIENDPOINT`, …). Whether the module runs is
    decided by the standard ServiceAccount token path (or `KUBERNETES_BYPASS_TEST`).

*Kubernetes*
* **Kubernetes mounted volumes are SESSION scope**, as they come from the pod spec, like environment variables. Local
  files in USER, HOST or APPLICATION (also values written by `mconfig set`) don't shadow them;
  `ADDITIONAL_RUNTIME_DIRECTORIES` gives a local directory precedence. Within SESSION: Secret volume > environment
  variable > ConfigMap volume. Earlier releases read them as CLUSTER scope.
* **Kubernetes Secret volumes hold one file per key:** `<secrets dir>/<config>/<key>`; the path below the
  configuration's directory is the key, unchanged (`db.password` and `db/password` differ). Every value is a secret,
  never parsed, wiped when the factory closes, at most 1 MiB (`MOUNTED_SECRETS_MAX_VALUE_SIZE`, lowering only).
  **Move** configuration files that lie directly in the secrets directory (`/etc/secrets/network.properties`): they are
  not read. Details: README of `mConfigSourceMountedSecrets`, the new module that both Kubernetes modules now use.
* **Kubernetes value size:** `KUBERNETES_MAX_VALUE_SIZE` can only be lowered, with a ceiling of 1 MiB, also from code;
  a larger value is ignored with a WARNING.
* **Kubernetes certificates:** `allowInsecureTransport` only permits sending the ServiceAccount token over `http`.
  Accepting any certificate needs `KUBERNETES_TRUST_ALL_CERTIFICATES`, settable in code only; tests against an `https`
  mock server with a self-signed certificate need its CA file (`serviceAccount/caCertPath`) or that setting.

**Upgrading: code**

*Builder and test mode*
* **Recompile:** `ConfigFactoryBuilder.setTestMode()` and `setTestConfigPaths()` return the builder, so they chain like
  `setFeature()`; source-compatible, but not binary-compatible. Instead of `setTestParameters()`, use
  `setTestEnvironment(Map)`: it supplies environment variables to a test.

*Locations*
* **`ConfigLocation` is read-only** now: `getScope()`, `isWriteable()`, `toLocationString()`, `getURI()`, `toString()`;
  it tells where a value comes from, it is not a handle to change storages through. `ConfigSource` is removed.
  `ConfigFactory` no longer has `prependSearchEntry()`, `appendSearchEntry()`, `initialize()`,
  `evaluateRequirements()` or `notifyConfigurationClosed()`. Code that only reads locations is not affected.

*Sources and secrets*
* **Vault and AWS sources are added with spec builders:** `VaultSource.at(address)` / `VaultSource.configured()` with
  `.token(SecretValue | char[])`, `.engine()`, `.kvVersion()`, `.path()`, `.scope()`, `.name()`;
  `AwsSource.inRegion(region)` / `AwsSource.configured()` with `.secret()`, `.scope()`, `.name()`; then
  `addSource(…)`. They replace `VaultConfigSource.builder()` and `AwsSecretsManagerConfigSource.builder()`. A Vault
  token is never a `String`; a token given in code is erased when the factory closes, so such a source serves one
  factory. Settings given in code win over the bootstrap configuration key by key; sources with equal settings share
  one connection; invalid settings fail `build()` with `ARGUMENT_INVALID`, without showing values.
* **Secrets providers:** `addSecretsProvider()`, `setSecretsProviderConfig()`, `ConfigSecretsProviderInterface` and the
  settings `SECRETS_PROVIDER_ID`, `SECRETS_PROVIDER_CONFIG`, `ADDITIONAL_SECRETS_PROVIDERS` are removed. A secrets
  provider comes as a module (see "For module authors"); its instances are added with `addSource(SourceSpec)`.
  mConfig ships no secrets provider.
* **A schema-`SECRET` entry always holds a `SecretValue`**, with or without `mconfigsecrets`; Vault, AWS and the
  Kubernetes modules no longer need that module.

*Removed and moved*
* **Removed constants:** `ConfigFeature.DEFAULT_ON_MISSING_ENTRY` (schema `DEFAULT` values apply as before),
  `ADDITIONAL_MODULE_PATHS`, `ConfigFeature.SettingLevel.ANY` and `SettingLevel.allowsGlobalFile()` (the default
  level is `COMPONENT`),
  `WinRegistryFeatures.REGISTRY_BASE_PATH` and `WinRegistryJNIFeatures.REGISTRY_BASE_PATH`, and the Kubernetes and
  ZooKeeper constants of the removed settings. Deprecated, removed in 0.9.10: `ConfigFeatureRegistry` and `ConfigUtil.copySchemeDefinedEntriesToJavaProperties()` (now `copySchemaDefinedEntriesToJavaProperties()`).
* **Kubernetes settings classes are public API:** `….config.source.kubernetes.KubernetesFeatures` and
  `….source.kubernetes.fabric8.KubernetesFabric8Features` (formerly in internal packages); `EnvVarFeatures` is exported.

*Packaging*
* **Module path (JPMS):** module names follow `metabit.mconfig.<kind>.<name>`, e.g. `metabit.mconfig.format.raw`,
  `metabit.mconfig.format.json.jackson`, `metabit.mconfig.format.yaml.snakeyaml`, `metabit.mconfig.logging.slf4j`,
  `metabit.mconfig.source.envvar`, `metabit.mconfig.source.vault`, `metabit.mconfig.source.winregistry`,
  `metabit.mconfig.tools`; full list on the migration page. Adapt `requires` lines. Internal packages (`config.impl`
  and below, `config.source.core`, the implementation packages of formats and of `mConfigSchema` / `mConfigUtil`) are
  no longer exported; replacements are on the migration page. Class-path users are not affected.
* **`mconfigbasicbinary` is for the class path only:** it bundles several modules in one JAR, so it carries no
  `module-info`; for the module path use `mconfigbasic` (type `pom`). Its POM no longer lists the bundled modules,
  which put every class on the class path twice.
* **`mconfigloggingslf4j` has the groupId `org.metabit.platform.support.config`**, like all other modules (up to 0.8.17:
  `…config.logging`). Through `mconfigstandard` nothing changes.

**For module authors**

*Module descriptor*
* **A module announces itself through a descriptor:** implement `ConfigModuleInterface.describe()`, returning a
  `ConfigModuleDescriptor` (module ID, capabilities with their setting prefix, settings, contributions), and register
  only `ConfigModuleInterface` (`META-INF/services` and `provides`). Storages, formats, loggers, factory hooks, schema
  providers and secrets providers are contributions of the descriptor (`.storage(id, category, supplier)`,
  `.format(…)`, `.logger(…)`, `.factoryHook(…)`, `.schemaProvider(…)`, `.schemaFactory(…)`, `.secretsProvider(…)`),
  created through suppliers, so `describe()` has no side effects. Per-kind service files are not read; one without a
  module service file next to it gets a WARNING naming the migration page. This way mConfig knows a module's settings
  before `build()`, on the class path and the module path alike, and can refuse a module as a whole.
* A module that breaks the module rules (a setting outside its prefix, overlapping prefixes, a core setting name, one
  setting defined differently by two modules) is refused with a WARNING. Each factory knows the settings of the modules
  it accepted; a refused or disabled module's settings are unknown there. `DISABLED_MODULE_IDS` takes module IDs (the
  JPMS name without `metabit.mconfig.`, dots as hyphens: `source-vault`, `format-yaml-jackson`, …) and leaves all of a
  module's contributions out; storage and format IDs still work for single contributions.
* **Bootstrap configuration:** `.bootstrapConfig(nameSetting, "/META-INF/mconfig/<module ID>.mconfig-schema.json")`
  declares the module's own configuration and its schema; mConfig loads the schema through the module's class and
  applies it from the first read in `postInit()`. A missing schema is reported (`SCHEMA_ERROR`).

*Storages, formats, locations and hooks*
* **Storages** implement `ConfigStorageProvider` / `ConfigStorageInstance`; `ConfigStorageInterface` and
  `addSource(ConfigStorageLocation)` are removed. Sources are added as `SourceSpec`, and the factory creates or shares
  the instance. Each storage declares its kind (`StorageCategory`), which decides its rank within a scope.
* **Formats** parse streams: `readStream(stream, location)`; `readFile()` is removed. The storage opens the content and
  makes the layer's location (`location.child(format, handle)`); the format reports that location as is. As since
  0.8.17, a format throws `ConfigParseException` instead of returning `null` and does not log; the storage reports through
  `ParseProblemReporter`, which keeps text that may quote a secret out of logs.
* **Locations:** the storage-facing part of a location is `ConfigStorageLocation` (`getStorage()`, `getHandle()`,
  `getStorageFormat()`, `getParent()`, `child()`, `derive()`), immutable. Two locations are equal when storage and
  handle are equal, so a file found at two scopes is one place. Layers hold their location (`getLocation()`).
  `LayeredConfigurationInterface.getLayers()` is new; implementations must add it.
* **Schemas:** `ConfigSchemaProvider.findSchema(configName, ctx)` looks up one configuration's schema by name when it
  is opened.
* **Factory hooks:** `ConfigFactoryComponent` is now `ConfigFactoryHook`, `getComponentID()` is `getHookID()`
  ("component" means a program or library using mConfig).

*Secrets providers*
* **Secrets providers** implement `ConfigSecretsProvider` / `ConfigSecretsInstance` (core) and are contributed with
  `.secretsProvider(id, category, supplier)`; the module depends on `mconfigsecrets`, which turns each provider into a
  storage. Without it the provider is refused (`SECRETS_ADAPTER_MISSING`). For every provider mConfig then enforces:
  lookups per configuration name, no silent writes, one instance per spec, locations naming provider and instance,
  closing with the factory, and failed lookups reported as `SOURCE_UNAVAILABLE` instead of "absent". A default
  instance is read in the scope of its category (`SECRET_STORE_LOCAL`: USER, `SECRET_STORE_SHARED`: CLOUD) unless the
  provider overrides `defaultScope(spec, category)`. Whole configurations belong in the storage SPI; single secrets on
  request in the secrets SPI.

*Settings and helpers*
* **Settings of a module:** `ConfigFeatureBase` takes a `SettingLevel`, so module settings can be restricted to code;
  `ConfigFeature.SettingOverride` (`REPLACE`, `USE_MINIMUM`, `USE_MAXIMUM`) says which way runtime settings or the
  component file may move a value against code, so limits that protect against outside data can only be tightened from
  there; `.runtimeSetting(name, feature)` declares an `MCONFIG_RUNTIME_<name>` alias; `.deprecatedAlias(…)` keeps an
  old name working after a rename.
* **Public helpers in `config.spi`** (stability: evolving), moved from internal packages with unchanged names:
  `GenericConfigEntryLeaf`, `ConfigEntryMetadata`, `AbstractConfigEntry`, `ConfigEntryFactory`, `BasicSecretValue`,
  `BooleanLiterals`, `SecretRedaction`, `LogSafe`, `ParseProblemReporter`, `EventRecorder`, `UriFragments`,
  `SecretConfigEntry`, `SecretConfigEntryLeaf`, `InMemoryLayer`, `PolicyLocationGuard`. They take public interfaces
  (`ConfigFactoryContext`, `LayeredConfigurationInterface`). New: `ConfigStorageLocations.of(…)` and `.detached(…)`,
  `ConfigEventBuilder.create()`, `ConfigLoggers.none()` / `.console()`, `ConfigToolContexts` (a context to run a
  format, schema or storage outside a factory), `FactorySettings.of()`, `ConfigFactoryDiagnostics.settingsOf(factory)`
  (a factory's effective settings, read-only).

**Fixed**

*Core*
* Default list settings (`FILE_FORMAT_READING_PRIORITIES`, `FILE_FORMAT_WRITING_PRIORITIES`,
  `STORAGE_TYPE_PRIORITIES`, …) apply in the first factory of a JVM too. From 0.8.10 to 0.8.17 they were empty there,
  so a new file could be written in whichever format came first (e.g. `.ini` instead of `.properties`).
* Secret entries: `putValue()` / `putString()` store the new value (before, the old one was written back);
  `getValueAsString()` decodes UTF-8.
* Factory hooks are initialised once per factory (before: twice); the filesystem schema exporter also runs on the
  module path; storages finish starting in a defined order; the spurious "No config storages provided" log line is
  gone.

*Vault and AWS Secrets Manager*
* Vault starts with the defaults of its bundled schema (`engine`, `kvVersion`, poll interval), its bootstrap `token`
  is a secret from the first read, and the bundled schemas are found on the module path and follow a renamed bootstrap
  configuration. Before, Vault failed to start unless every key was set.
* AWS Secrets Manager: a JSON secret with nested objects or arrays, or invalid JSON, is kept whole under the key
  `value`, as documented; before, nested members with the same name overwrote each other, and a broken secret was
  partly read.

*Kubernetes*
* Fabric8 module: Secret values read through the API are the decoded secret; before, `getSecret()` returned the
  Base64 text. ConfigMaps are read exactly as by the JDK-client module (`binaryData`, keys with a format extension
  parsed), so switching between the two modules doesn't change the configuration.
* JDK-client module: a ConfigMap's `binaryData` keys are binary entries (`getBytes()`); watches for handles spelled
  `secrets/…` or in mixed case report changes.

**Dependencies**: Jackson 3.3.0, SnakeYAML 2.7, `json-schema-validator` 3.0.9, jnr-ffi 2.3.7, AWS SDK 2.60.1 (it brings
Apache HttpClient 5 instead of 4); unchanged: slf4j 2.0.20, Fabric8 6.13.5 with Jackson 2.18.12, ZooKeeper 3.9.7 with
Netty 4.1.140.Final. No known vulnerabilities in the dependencies at release. Java 11 for the core and the file-based
modules (`mconfigbasic`), Java 17 for the Jackson-based modules.

**Known issues**
* **File format precedence** (to be resolved before 1.0; present in earlier releases): every format whose extension
  matches reads a configuration file, so with both YAML (or both TOML) modules a file is read twice; and within one
  directory a format later in `FILE_FORMAT_READING_PRIORITIES` ranks higher (default: `app.properties` overrides
  `app.toml`, `.ini` overrides all). Intended: the first listed format wins, and only one format reads a file. Until
  then keep one file per configuration per directory, and one module per format.
* **Change detection** (fixes planned for 0.9.1; mostly present in earlier releases): with several `Configuration`
  instances on one source, a change may reach only one of them; entry subscribers may not be notified; Vault and AWS
  Secrets Manager re-read on every poll interval; ZooKeeper reports one spurious change after start; the JDK-client
  Kubernetes watch is not renewed after the API server closes it; a rotated Kubernetes Secret volume is seen only when
  the configuration is read anew. Details: documentation "Updates", 3.2.3.

### 0.8.17
First public release since 0.8.13. It also carries the changes of 0.8.14, 0.8.15 and 0.8.16, which were not published on their own; read all four sections.

**Behaviour changes**
* `build()` fails with `JAVA_SERVICE_CONFIGURATION_ERROR` when the application was packed into a single JAR without merging `META-INF/services` files (MLIB-156), e.g. with the Maven assembly descriptor `jar-with-dependencies`. Such packaging keeps one file per service interface, so storages, formats or components went missing without notice: bundled defaults or configuration files were not read. The check recognises it when core's own registrations are among the lost ones; fix the packaging (see "Packaging as a single JAR" in Getting Started). New feature `ALLOW_INCOMPLETE_SERVICE_REGISTRATION` starts anyway, with a WARNING.
* the INFO line at factory start lists the active storages and formats.
* `STORAGE_TYPE_ALLOW_ALL_STORAGES=false` takes effect (MLIB-138, M2): only storages covered by `STORAGE_TYPE_PRIORITIES` are used; it had no effect before. An entry covers the ID and the IDs it prefixes up to `-` or `.` (`RAM` covers `RAM-SESSION`); core's own storages are always used. Storages missing from the default list, such as `envvar`, must be listed.
* `getConfig(name, schema)` applies the requested schema when a configuration of that name is already open with a different schema (MLIB-138, M6): it returns a separate instance with that schema, closed with the factory. Before, it returned the open instance and ignored the schema.
* environment variables (`mConfigSourceEnvVar`): an underscore in a key is written doubled in the variable name, as documented (MLIB-138). The key `max_connections` is read from `<APP>_<CONFIG>_MAX__CONNECTIONS`; before, it was read from `..._MAX_CONNECTIONS`, the variable of `max/connections`, so the two keys could not be told apart. Rename variables set for keys containing an underscore. A WARNING names the variable when such a key is requested and only the old name is set (removed in 0.9). Listed keys are decoded the same way.
* `mConfigUtil` views (`ConfigUtil.remapped()`, `withOverrides()`, `fromProperties()`) are read-only without exception (MLIB-138): every `put` throws `ConfigException` with reason `NOT_WRITEABLE`; it was `UnsupportedOperationException`, and `RemappedConfiguration` wrote through to its source for `put` without a scope and for lists. `OverridingConfiguration`: an override that cannot be converted to the requested type throws `ConfigException` (`CONVERSION_FAILURE`) instead of returning `null`, and one that does not match the parent's schema throws `ConfigException` (`ARGUMENT_INVALID`); that check was documented but had no effect. `RemappedConfiguration` and `OverridingConfiguration` pass on `getSourceLocations()`, `isClosed()`, `reload()` and update subscriptions of the configuration behind them; they returned empty or fixed answers, or threw. `PropertiesConfiguration` behaves like the `Properties` behind it: a missing key still gives `null`, but a value that cannot be converted throws `ConfigException` (`CONVERSION_FAILURE`) instead of returning `null`, and `getSecret()` returns the property as a `SecretValue` instead of always `null`; the first such access is logged at INFO level, once per JVM, since the value is an unprotected String in the `Properties`.
* Windows registry storage (`mConfigWinRegistry`, part of `mConfigStandard`): it is now found on the classpath as well; its service registration was outside `META-INF/services` and took effect on the module path only. On Windows, applications on the classpath now read configuration from the registry, including the POLICY scope from `Software\Policies\<company>\<application>` under HKCU and HKLM (Group Policy), which overrides every other scope. Other systems are unaffected.
* `getBoolean()` reads `true/false`, `yes/no`, `on/off` and `1/0`, in any case and with surrounding blanks; any other value, an empty one included, throws `ConfigException` (`CONVERSION_FAILURE`). Before, it followed `Boolean.parseBoolean()`: anything but `true` was `false`, so `yes`, `on` and `1` read as `false`, and typing errors went unnoticed. Under a schema that declares the entry `BOOLEAN`, an invalid value is skipped and the next layer or the schema default applies; the schema check accepts the same literals (it rejected `yes/no/on/off/1/0` before). Without a schema, the first value found is used and the exception is thrown. New feature `LENIENT_BOOLEAN_CONVERSION` (level `COMPONENT`) restores the old behaviour in the `Configuration` getters; code converting a `ConfigEntry` itself and the ConfigMapper always convert strictly. The same literals apply to Boolean features set in `mconfig.properties` (an invalid value is logged as ERROR and not applied), in `setTestParameters()` (`ConfigException`), and to `mconfig set` on a `BOOLEAN` key (rejected; it wrote `false`).
* Kubernetes storage (`mConfigSourceKubernetes`), ConfigMaps read from the API: values arrive as written. They were Base64-decoded like a Secret's, so a value containing `:`, a blank or a line break was dropped with a "not base64" WARNING, and one that happened to be valid Base64 (such as `abcd`) was decoded into other bytes. Secret `data` and `binaryData` are Base64, as before. The Fabric8 storage and mounted directories are not affected.
* Kubernetes storage (`mConfigSourceKubernetes`): a ConfigMap key with an extension a structured format on the classpath claims, such as `app.yaml` or `db.properties`, is parsed with that format, as documented; its entries become keys of the configuration. The extension was never recognised (compared without its dot), so such a key was one string entry named `app.yaml`; code reading it that way must change. The raw formats (`.txt`, `.cfg`, `.bin`) are not used for this; such keys stay one entry named as the key. Secrets are not parsed, whatever the key's extension: each key stays one secret entry (`SecretValue`, redacted, wiped), as before.
* `mConfigFormatJsonSchema`: a JSON Schema `pattern` matches anywhere in the value, as JSON Schema defines it, unless anchored; it was checked against the whole value. A `.` in it does not match a line break, as in JSON Schema. It applies to every string value, and is no longer read as an mConfig validator keyword (`port`, `email`). A pattern on a non-string type (`integer`, `boolean`, ...) is ignored, as JSON Schema defines it. A pattern Java cannot compile fails the schema instead of dropping the entries after it silently, `x-mconfig-secret` ones included.
* `mConfigFormatJsonSchema`, `pattern` together with `format`: a value is checked when read (the JSON Schema validator, on the schema as written) and when written (`put()`, `mconfig set`, `mconfig validate`). For `uri`, `date`, `time` and `date-time`, both checks require the value to be of that type **and** to match the pattern. For any other `format` (`email`, `hostname`, ...), reading also asserts the format, while writing checks the pattern only; so a value that matches the pattern but not the format can be written and is then skipped when read. Mapping these formats onto mConfig's own validators is planned for 0.9.x.

**Security**
* `RemappedConfiguration` (`mConfigUtil`) read every value as a `String` first, secrets requested with `getSecret()` included, for a schema check that had no effect (MLIB-138). The view now hands values on as they come, so a secret stays a `SecretValue`. `OverridingConfiguration` no longer puts the override's value into the message of a failed check.
* parse errors no longer carry secret values into the log. A parser's own message may quote the content it failed on; it is now withheld for secret stores (Kubernetes Secrets), the cloud modules' bootstrap configurations, and where the schema has a `SECRET` entry at, above or below the error position (anywhere, if the parser cannot tell the position). Configuration, location, format, error type, line, column and key path are always reported. New feature `LOG_PARSE_ERROR_DETAILS` (code only) shows the parser's message regardless, for development. Failed reads of Kubernetes Secrets and Vault are reported by error type and HTTP status only, without the client's message, which could quote the response.
* API change for format and storage modules: `ConfigFileFormatInterface.readFile()` and `readStream()` return a layer or throw the new checked `ConfigParseException`; they no longer return `null` and no longer log parse errors. Storages report the exception through `ParseProblemReporter`. `LayeredConfigurationInterface` has two new methods, `getConfigSchema()` and `isBootstrapLookup()`. Third-party formats and storages must be adapted.
* outside text in log lines is escaped in all storages and format parsers (MLIB-138, A8 follow-up; CWE-117): Windows registry, ZooKeeper, Kubernetes (both), JAR/classpath, and the JSON, YAML, TOML, INI and raw-text formats, including exception messages quoting file content. 0.8.15 did this for the filesystem storage.

**Fixes**
* an invalid or `null` company name, application name or sub-path gives `ARGUMENT_INVALID` naming the argument.
* `ConfigFactoryBuilder.create()` no longer fails where the host cannot resolve its own name, e.g. in an isolated container without DNS or an `/etc/hosts` entry for it (MLIB-138). The `HOSTNAME` feature is determined when first read, from the system's host name where available, with name resolution as the last resort; `null` if none works. Factory start no longer waits for a DNS lookup. A missing `user.name` system property no longer fails the start either.
* `mConfigFormatJsonSchema`: a pattern that is invalid on its own, such as `a)|(.*`, fails the schema; wrapped for search semantics it compiled into one that matched everything. A type list such as `"type": ["integer", "null"]` failed the whole schema. Now a list containing `"string"` is read as a string, with its `pattern` (values read from files are text, and are checked as strings when read); any other list by its first type other than `null`, so `["integer", "null"]` is a number.
* YAML with SnakeYAML: `yes`, `on` (and `Yes`, `ON`, ...) read as `false`. SnakeYAML resolves them as YAML 1.1 booleans, and the layer converted them with `Boolean.valueOf()`; they now read as `true`, `no` and `off` as `false`.
* environment variables: a variable whose name has lower-case letters after the prefix, such as `MYAPP_NET_Server_Port`, is no longer listed as a key on Linux and macOS; the lookup uses the upper-case name, so the listed key could not be read.
* `OverridingConfiguration` (`mConfigUtil`): an override on a key the schema marks `SECRET` is a secret entry, redacted in `toString()` and left out of exports; it was a plain entry. List and `byte[]` overrides keep their form; they were turned into their `toString()`. The view copies the overrides when it is created, so later changes to the caller's map or arrays do not reach it.
* `PropertiesConfiguration.isEmpty()` (`mConfigUtil`) counts the `Properties` defaults, as the getters do.
* single-JAR packaging check: optional first-party modules (filesystem, JAR, environment variables, Vault, AWS, Kubernetes, ZooKeeper, Windows registry, slf4j and util loggers) are now recognised as lost when their classes are present but no service file registers them, also where core's own registration survived.
* environment variables: names are built independently of the default locale; under a Turkish locale, variables for names containing `i` were not found (MLIB-138). A lower-case variable no longer adds a layer in which nothing is found (Linux, macOS).
* `getScope()` on an entry that was not read from a source (an override or a `Properties` value in the `mConfigUtil` views) returns `null`; it threw `NullPointerException`.
* CLI: `search-paths` and `validate` set up the factory like the other commands, so they honour the sub-path, `MCONFIG_ADDITIONAL_USER_DIRECTORIES` / `MCONFIG_ADDITIONAL_RUNTIME_DIRECTORIES` and test mode; `search-paths` could list a different search list than `get` and `show` used.
* CLI, jlink runtime (`-Pjlink`, the `mconfig-tools-jlink` package): the runtime lacked `java.net.http`, which the bundled Fabric8 Kubernetes client needs, so inside a pod the CLI most likely aborted with `NoClassDefFoundError`; `jdk.crypto.ec` is added for TLS with EC keys. The profile also runs again without `clean`; `jlink` refused the existing output directory.
* CLI: `--debug` had no effect, since the bundled slf4j logger ignores `LOGLEVEL_NUMBER`. It now routes mConfig's own log output to stderr at trace level; command output on stdout is unchanged.

**Known issues**
* change detection (MLIB-129, to be fixed in 0.9.1, first planned for 0.8.18, which was not released; present in all earlier releases): where several `Configuration` instances watch the same source, only the first to check may see a change, so the others are not reloaded and their subscribers not notified; the Fabric8 Kubernetes storage stops detecting changes to a ConfigMap or Secret after its watch closed with an error, until a configuration using it is opened again; subscribers are not notified of configuration files created after they subscribed. See "Known issues" in the Updates documentation.

**Deprecated**
* `ConfigFeature.ALLOW_LOCAL_SCHEMA_OVERRIDE`: replaced in 0.9.0 by an allowlist of schema sources. It keeps working in 0.8.x.
* `ConfigFeature.DEFAULT_ON_MISSING_ENTRY`: never evaluated, setting it had no effect; removed in 0.9.0. Schema `DEFAULT` values apply anyway. Several documentation pages recommended it; corrected.

**Documentation**
* `snippets.md` at the repository root is gone; links to it must be changed. Its content is split (MLIB-139): code templates to copy are in `examples/snippets.md`, whose Java blocks are taken from compiled sources under `examples/snippets/` and compared with them on every build; API names, schema fields, settings and scopes to look up are in the documentation as "Snippets Reference" (`documentation/src/site/markdown/api-quick-reference.md`).
* "Code Improvements and Best Practices" is rewritten as "Better Practice: Replace This With That" (`code-improvements.md`): pairs of "instead of" and "do this", part 1 for code that does not use mConfig yet, part 2 for code that does.
* `AGENTS.md` has a "Quick Answers" block and routes to the three pages above. `.junie/guidelines.md` is removed; it was outdated, and Junie reads `AGENTS.md`.

### 0.8.16 (not published separately; released as part of 0.8.17)

**Java:** the Jackson-based modules (`mConfigFormatJSONwithJackson`, `-YAMLwithJackson`, `-TOMLwithJackson`, `mConfigFormatJsonSchema`) and everything that includes them, such as `mConfigStandard` and `mConfigTools`, need Java 17 (Jackson 3). The other modules run on Java 11.

**Behaviour changes**
* a schema without entries fails to load instead of loading empty (M5). That is what the object-keyed-by-configuration-key shape parses to; its entries went without schema, including `SECRET` protection. Discovered files are reported as ERROR and skipped.
* security (MLIB-138): the Fabric8 Kubernetes storage configures its client from the module's settings only (`KUBERNETES_API_ENDPOINT`, `KUBERNETES_NAMESPACE`, token, namespace and CA paths, `KUBERNETES_ALLOW_INSECURE_TRANSPORT`), no longer from kubeconfig or Fabric8 system properties; the token only over `https`; inactive in test mode unless bypassed.
* an unknown scope name in a `SCOPE:path` entry is skipped with a WARNING instead of being used as a plain path.
* the Fabric8 Kubernetes storage uses the JDK `HttpClient` (`kubernetes-httpclient-jdk`) instead of OkHttp, and brings Jackson 2.18.x; applications that relied on OkHttp arriving through it must declare it themselves.
* in test mode, Vault and AWS Secrets Manager sources added with `addSource()` stay inactive unless the module's `BYPASS_TEST` feature is set (`VaultFeatures.BYPASS_TEST`, `AwsFeatures.BYPASS_TEST`), as for the discovered storages. Tests reach real endpoints only when intended.
* Vault: an explicitly configured token (`builder().withToken(...)`, or `token` in `vault.properties`) is used as given; the automatic Kubernetes login only happens when no token is configured. Before, a ServiceAccount token file in the pod took precedence.
* the AWS Secrets Manager module no longer brings the AWS SDK's asynchronous Netty client (`netty-nio-client`); the module itself uses only the synchronous client. Applications that use the async SDK client must declare it themselves.

**Fixes**
* Vault and AWS Secrets Manager (MLIB-136): sources added with their `builder()` and `addSource()` now work (they read nothing before); new SPI method `ConfigStorageInterface.isInitializedWhenAddedAsSource()`, deprecated for removal from the start (stopgap until the storage SPI changes in 0.9, MLIB-155). Vault reads from KV version 2 work (wrong path before). With Kubernetes auth, Vault logs in again when a read is refused (HTTP 403).
* unavailable secret sources no longer fall back silently (MLIB-152): Vault, AWS Secrets Manager, Kubernetes and secrets providers log a WARNING and record the new config event `SOURCE_UNAVAILABLE` naming the location. A failing secrets provider is reported once, and again after it has recovered, not on every lookup.
* Vault: a read refused with HTTP 403 while the token is still valid is reported as a policy denial; no new login (each login creates another Vault token).
* scope prefixes in `SCOPE:path` entries are recognised independently of the default locale (in a Turkish locale, lower-case `session:`, `runtime:`, `policy:`, `application:` and `organization:` failed).
* `ConfigMapper.saveTo(config, file, scopes)` honours `scopes` (MLIB-138); `ConfigSchemaException` keeps the parser's message; `clone()` of three storages no longer returns `null`.
* `mConfigFormatJsonSchema` no longer registers a schema factory that cannot create schemas (with the module on the classpath, `ConfigSchemaFactory.create().createSchema()` could return `null`); it honours `x-mconfig-secret` and the other `x-mconfig-*` extensions, `pattern` and `format` (an unused code path had them; the active one ignored them).

**Dependencies**: Jackson 3.2.4, one version for the build via the Jackson BOM; `mConfigFormatJsonSchema` on Jackson 3 only, with `json-schema-validator` 3.0.8 (Jackson 2 removed); slf4j pinned to 2.0.20 for the whole build. Known CVEs in transitive dependencies fixed: ZooKeeper module with ZooKeeper 3.9.7, Netty 4.1.140.Final and Guava 33.8.0-jre; Fabric8 module with Fabric8 6.13.5 and Jackson 2.18.12; no Netty in the AWS module.

### 0.8.15 (not published separately; released as part of 0.8.17)
**Behaviour changes**
* security (MLIB-136): the Vault storage is inactive unless `address` is set (the default `http://127.0.0.1:8200` is gone). Kubernetes login only over `https` (`auth.allowInsecureTransport=true` for development); the role defaults to the application name; `auth.kubernetes.mount` is honoured, new `auth.kubernetes.tokenPath`; `VAULT_ADDR` and `~/.vault-token` are no longer read.
* security (MLIB-138): the Kubernetes storage sends the ServiceAccount token only to a verified `https` endpoint. Tests against `http` mock servers need the new `KUBERNETES_ALLOW_INSECURE_TRANSPORT`.
* self-configuration per component (MLIB-134): new file `.config/<company>/<application>/mconfig.properties`, applying only to factories of that component. Code now wins over files. Self-configuration is read in core during `build()`, so `forbidTestMode()` / `PERMIT_TEST_MODE` also cover test mode set in a file; `SelfConfigurationComponent` is removed. The global `.config/metabit/mConfig/mconfig.properties` is deprecated and will be removed before 0.9.0.
* security (MLIB-134): features have setting levels (`CODE_ONLY`, `COMPONENT`, `ANY`; new API `ConfigFeatureInterface.getSettingLevel()`); refused values are ignored with a WARNING. `MCONFIG_RUNTIME_MODULES` is refused. POLICY locations registered by the application fail at `build()` unless `ALLOW_APPLICATION_POLICY_LOCATIONS` is set in code.
* with `SCHEMA_STRICT_MODE`, the mConfigUtil adapters (`withOverrides`, `remapped`) refuse keys the schema does not define.
* the filesystem storage skips search directories and `.d` fragments whose names contain control characters (WARNING).
* CLI (MLIB-137, MLIB-150, MLIB-151): `propose-schema` is disabled until its rewrite; `kubernetes-rbac` is experimental (`-X`) and documented as a generic template, not least-privilege RBAC.

**Security**
* secret values no longer leave their own storage (MLIB-130): `ConfigMapper.saveTo()` omits them, the `mconfig` CLI shows `[REDACTED]` in every output format.
* the filesystem storage escapes outside text (file names, OS- and environment-derived paths) in log messages (CWE-117).

**Fixes**
* secrets (MLIB-136): `SecretValue.getChars()` / `getValueAsChars()` decode UTF-8 correctly; `erase()` no longer wipes the caller's array; entries from a `ConfigCursor` keep their secret flag; hex decoding in `getBytes()` is strict.
* keys not defined in the schema no longer cause a `NullPointerException`; the `mconfig` CLI loads schemas; configuration names `.` and `..` are rejected (MLIB-138).

**New**
* `mconfig get <key> --reveal` shows a single secret value in plain text; experimental CLI commands accept `-X` after the command name.
* schema loading warns about `FLAGS` values that have no effect (MLIB-146). Only `MANDATORY` is enforced; `"FLAGS": ["SECRET"]` does not protect a value, use `"SECRET": true`.

**Documentation**: where secret values may appear; self-configuration, setting levels and POLICY locations in Config Features; test mode corrections; why the Kubernetes bootstrap reads SESSION and RUNTIME; `ConfigUtil.copy…ToJavaProperties()` copies secrets as plain text by design.

### 0.8.14
**Behaviour changes**
* API: `Configuration.limitScopes()` is removed. Storages receive a `BootstrapConfigContext` in `postInit()` and read their bootstrap settings through `getRestrictedConfig()`; this removes the circular-reference risk in the Vault, AWS Secrets Manager and ZooKeeper bootstrap. Affects custom storage implementations.
* system properties feed only mConfig's own `MCONFIG_RUNTIME_*` settings (as `mconfig.runtime.*`), and only with `ALLOW_MCONFIG_RUNTIME_SETTINGS`; other properties are no longer merged.

**Security**
* path traversal hardening in `mConfigSourceFilesystem` and the schema exporter: environment-derived base paths must be absolute, `..` segments are rejected, export names are checked against an allowlist, `LOCAL_SCHEMA_DIRECTORY` must be absolute.
* secrets: improved memory safety and erasing.

**New**
* Kubernetes modules `mConfigSourceKubernetes` and `mConfigSourceKubernetesFabric8`.

**Fixes**
* change-checker threads no longer leak: daemon threads, stopped on close, none started when `UPDATE_CHECK_FREQUENCY_MS` is 0 (synchronous checks on access, not "off").
* schema validation of string values from flat sources (e.g. `.properties`); `JsonStreamParser` accepts a comma directly after a number.
* Kubernetes, Fabric8 and ZooKeeper bootstrap log invalid values instead of swallowing them; lookup messages moved from INFO to TRACE.

**Documentation**: Javadocs; `getSearchList()` vs `getSourceLocations()`. CI workflows updated to v6.

### 0.8.13
* security: replaced vulnerable dependencies; Apache Curator (ZooKeeper) downgraded from 5.7.0 to 5.6.0.
* Jackson-based format modules (JSON, YAML, TOML) upgraded to Jackson 3.x.
* build: Javadoc for Maven Central; CI workflows updated to v5.

### 0.8.12
* internal refactoring reducing the core footprint: unified configuration leaf representation, simplified core API, centralised type conversion.

### 0.8.11
* **behaviour change:** modules renamed: `mConfigStandard` to `mConfigBasic`, `mConfigFull` to `mConfigStandard`, `mConfigBase` to `mConfigBasicBinary`.
* new integration modules for HashiCorp Vault and AWS Secrets Manager.
* self-configuration: fixed type handling in `mconfig.properties`.

### 0.8.10
* **behaviour change:** the schema file extension is `.mconfig-schema.json`; `.schema.json` and `.scheme.json` are no longer discovered.
* additional initialization phase (`postInit()`) for storages, secrets providers, components and loggers.
* CLI tool (`mconfig`): better error reporting and configuration discovery.

### 0.8.9
* restored dynamic discovery of new configuration files in search paths.
* expanded default search locations on Linux and Windows.
* improved robustness of manual configuration instantiation.

### 0.8.8
* Jackson upgraded to 2.21.1 in all Jackson-based format modules.
* CLI tool and configuration writing: "Moderate Whitesmiths" indentation fixes; `show` output format fixed.
* metadata and documentation: JSON-LD module descriptions, project URL and module links.

### 0.8.7
* `ConfigEvent` mechanism for lifecycle events (parse failures, discovery skips), with capped, de-duplicated retention; `getEvents()` on `Configuration` and `ConfigFactory`.
* CLI tool (`mconfig`): comments, timestamped "monitor" mode with source tracking, better error messages, flexible argument order.
* fixes: JAR source filters by path; nesting in TOML and INI writers; hierarchical `.mconfig-schema.json` structure.
* metadata: JSON-LD descriptions in `README.md` and several modules.

### 0.8.6
* "Scheme" renamed to "Schema" throughout modules, APIs and documentation.
* new `mConfigSchema` module with SPI-based schema discovery (`ConfigSchemaProvider`) and validators for ports, e-mail addresses, durations, sizes and dates/times (with `now`).
* new `mConfigFormatJsonSchema` module for standard JSON Schema (json-schema.org); not to be confused with `mConfigSchema`.
* `ConfigSchemaExporterComponent` exports registered schemas to the local filesystem.
* legacy `*.scheme.json` and `*.schema.json` files still discovered (removed in 0.8.10).

### 0.8.5
* improved SnakeYAML module to persist comments in YAML files.
* improved mConfig TOML module to fully persist comments
* improved mConfig INI module to persist comments
* enabled write support via ConfigCursor.

### 0.8.4
* new standalone TOML module (mConfigFormatTOML).
* improved GitHub CI workflows for publication.
* miscellaneous documentation fixes and build improvements.

### 0.8.3
* fixes for publication workflow; source unchanged.

### 0.8.0
* public release moved to github.

### 0.7.x

* substantial changes to the API
* adding many modules.
* schemes, change notification, etc.
* adding support for JPMS and Java 11+; 
* public releases via maven central 

### 0.6.0
* overhaul, separate modules
* compiles separately for JDK8, and JDK9+

## 0.5.3
first public release

The first implementation goes back to 1996, when Java 1 was still fresh.