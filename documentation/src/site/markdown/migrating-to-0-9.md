---
description: "Upgrade to mConfig 0.9: who is affected, removed and renamed API, module bootstrap configurations, schemas, internal packages, behaviour changes."
---
# 5.2 Migrating to 0.9

0.9.0 collects most incompatible changes of the 0.9 line; the later 0.9.x releases may change the API too, wherever
that gets users the functionality they need, and each such change is listed on this page with the steps to take (see
[Versions](versions.md)). 0.9.1 has two, listed under [Changes in 0.9.1](#changes-in-091); 0.9.2 moves six
filesystem settings into the filesystem module ([Changes in 0.9.2](#changes-in-092)). Most applications need
no change at all. Why things changed: the overview of 0.9.0 in the CHANGELOG.

Who has to do what:

- **Every application:** recompile against 0.9, and read [Behaviour changes to check](#behaviour-changes-to-check):
  some changes alter which value is used without any change in your code (environment variables, `/etc/<app>/`,
  schemas, storage order).
- **Code that uses only `ConfigFactoryBuilder`, `ConfigFactory`, `Configuration` and `ConfigEntry`** needs no change
  beyond renamed settings ([Removed and renamed](#removed-and-renamed)).
- **Applications using Vault, AWS Secrets Manager, ZooKeeper or Kubernetes:** the keys of their connection settings
  changed ([Bootstrap configurations](#bootstrap-configurations-of-the-modules)).
- **Authors of own storages, formats, factory hooks or secrets providers:** the module interface is new
  ([Own modules](#own-modules-storages-formats-layers)).

The table below goes into detail.

## Are you affected?

| Your code …                                                                                                                                                                          | Affected?                                                            |
|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------|
| only uses `ConfigFactoryBuilder`, `ConfigFactory`, `Configuration` and `ConfigEntry`: typed getters, `put`, settings (features), schemas                                             | **No**, apart from renamed settings (below). Recompile against 0.9.  |
| uses locations beyond reading them: `ConfigSource`, `ConfigLocation.getStorage()`, `getStorageInstanceHandle()`, `derive(…)`, or casts a `ConfigLocation` to an implementation class | Yes: [Locations](#locations-are-read-only)                           |
| imports from `org.metabit.platform.support.config.impl…` (other than `impl.format.jsonschema`) or `…config.source.core`                                                              | Yes: these are internal; see [Internal packages](#internal-packages) |
| ships its own storage, format, layer, secrets provider or factory component                                                                                                          | Yes: [Own modules](#own-modules-storages-formats-layers)             |
| names `InMemoryLayerSource`, `RuntimeInMemoryLayerSource` or `SessionInMemoryLayerSource`                                                                                            | Yes: renamed to `…LayerStorage`                                      |
| uses `setTestParameters()` or the settings `REGISTRY_BASE_PATH`, `AWS_BYPASS_TEST`, `AWS_BOOTSTRAP_CONFIG_NAME`, `KUBERNETES_ALLOW_ENV_SECRETS`                                      | Yes: [Removed and renamed](#removed-and-renamed)                     |
| ships a `.config/metabit/mConfig/mconfig.properties`, or names `SettingLevel.ANY`                                                                                                    | Yes: [Removed and renamed](#removed-and-renamed)                     |
| has a `module-info.java` that `requires` mConfig modules                                                                                                                             | Maybe: [Module names](#module-names)                                 |
| imports `KubernetesFeatures` or `KubernetesFabric8Features`                                                                                                                          | Yes: [Removed and renamed](#removed-and-renamed)                     |
| uses `mconfigbasicbinary` on the module path                                                                                                                                         | Yes: [mConfigBasicBinary](#mconfigbasicbinary-is-class-path-only)    |
| depends on `mconfigloggingslf4j` directly (groupId `…config.logging`), or uses `DEFAULT_ON_MISSING_ENTRY`                                                                            | Yes: [Removed and renamed](#removed-and-renamed)                     |
| ships a schema (`*.mconfig-schema.json`) under `.config/` in a directory other than its own company/application | Yes: [Schemas on the class path](#schemas-on-the-class-path) |
| configures Vault, AWS Secrets Manager, ZooKeeper or Kubernetes through `vault.*`, `aws.*`, `zookeeper.*`, `kubernetes.*`, `ZOOKEEPER_…` or `KUBERNETES_…` settings | Yes: [Bootstrap configurations](#bootstrap-configurations-of-the-modules) |
| names `ConfigFeature.ADDITIONAL_RUNTIME_DIRECTORIES`, `ADDITIONAL_USER_DIRECTORIES`, `NO_DEFAULT_DIRECTORIES`, `FILE_MAX_SIZE` or `FILE_HOST_CREATE_LOCATION` (0.9.2) | Yes, an import: [Changes in 0.9.2](#changes-in-092) |

**Quick check on your sources** (adapt the file types):

```bash
grep -rnE "support\.config\.(ConfigSource|impl\.|source\.core\.)|getStorageInstanceHandle|\.getStorage\(\)|\.derive\(|LayerSource|setTestParameters|TESTMODE_PARAMETERS|REGISTRY_BASE_PATH|AWS_BYPASS_TEST|AWS_BOOTSTRAP_CONFIG_NAME|ALLOW_ENV_SECRETS|MAX_KEY_SIZE|DEFAULT_ON_MISSING_ENTRY|ADDITIONAL_MODULE_PATHS|SECRETS_PROVIDER_|ADDITIONAL_SECRETS_PROVIDERS|addSecretsProvider|setSecretsProviderConfig|ConfigSecretsProvider|VaultConfigSource|AwsSecretsManagerConfigSource|ZooKeeperConfig(Source|Location)|ConfigFactoryComponent|ConfigStorageInterface|(prepend|append)SearchEntry|copySchemeDefinedEntries|SettingLevel\.ANY|allowsGlobalFile" \
     --include=*.java --include=*.kt --include=*.scala --include=*.groovy --include=*.properties .
```

Every hit is a candidate; `.derive(` and `.getStorage()` may also match unrelated code. The changes of 0.9.1 and
0.9.2 have their own sections below. With binaries only:
`jdeps -verbose:class your-app.jar | grep -E "support\.config\.(ConfigSource|impl\.|source\.core\.)"`.
Or simply build against 0.9 and run your tests: the compile errors point to the places listed below.
The lists on this page were checked against a japicmp comparison of every published module with 0.8.17 (internal
packages left out).

## Locations are read-only

`ConfigLocation`, as handed to update listeners and returned by `getSearchList()`, `getSourceLocations()` and
`ConfigEntry.getLocation()`, now only tells where data comes from:

| Still there | Gone from `ConfigLocation` | Instead |
|---|---|---|
| `getScope()`, `isWriteable()`, `toLocationString()`, `getURI(key, fragment)`, `toString()` | `getStorage()`, `getStorageInstanceHandle()`, `derive(…)`, setters | nothing for applications; storages and formats use the SPI type `interfaces.ConfigStorageLocation` (`getStorage()`, `getHandle()`, `getStorageFormat()`, `getParent()`, `child()`, `derive()`) |

`ConfigSource` is removed. Two locations are equal when they have the same storage and handle; the scope does not
count, so one file found at two scopes is one place.

**New, and often the reason code used the storage before:**
- `Configuration.getEntryTrace(key)`: every entry for a key, highest priority first, rejected values marked.
- `Configuration.findWriteTarget(key, scope)`: where a `put()` would write, without writing.
- `ConfigEntry.getURI()` points at the entry inside JSON, YAML and TOML files (`…/net.json#/server/port`).

## `ConfigFactory` without internal methods

`ConfigFactory` no longer offers `prependSearchEntry()`, `appendSearchEntry()`, `initialize()`,
`evaluateRequirements()` or `notifyConfigurationClosed()`. Applications never needed them; the factory is set up by
`ConfigFactoryBuilder`. Additional locations come in with `ConfigFactoryBuilder.addSource(…)` or settings.

## Removed and renamed

| 0.8.x                                                                             | 0.9                                                                                                                                                     |
|-----------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------|
| `ConfigFactoryBuilder.setTestParameters(…)`, setting `TESTMODE_PARAMETERS`        | removed; nothing read them. Test environment variables: `setTestEnvironment(Map)`                                                                       |
| `setTestMode()`, `setTestConfigPaths()` returned `void`                           | return the builder. Source-compatible; **recompile** (binary incompatible)                                                                              |
| `REGISTRY_BASE_PATH`                                                              | `WINDOWS_REGISTRY_BASE_PATH`                                                                                                                            |
| `AWS_BYPASS_TEST`                                                                 | `AWS_SECRETS_BYPASS_TEST`                                                                                                                               |
| `AWS_BOOTSTRAP_CONFIG_NAME`                                                       | `AWS_SECRETS_BOOTSTRAP_CONFIG_NAME`                                                                                                                     |
| groupId `org.metabit.platform.support.config.logging` of `mconfigloggingslf4j`     | `org.metabit.platform.support.config`, like all other modules; via `mconfigstandard` nothing changes                                                    |
| `ConfigFeature.DEFAULT_ON_MISSING_ENTRY`                                          | removed; it never had an effect. Delete the line; schema `DEFAULT` values apply as before                                                               |
| `InMemoryLayerSource`, `RuntimeInMemoryLayerSource`, `SessionInMemoryLayerSource` | `InMemoryLayerStorage`, `RuntimeInMemoryLayerStorage`, `SessionInMemoryLayerStorage`; storage IDs unchanged                                             |
| storage ID `defaults` of the schema defaults                                      | `schema-defaults` (visible in diagnostics only)                                                                                                         |
| `VaultConfigSource.builder()…withToken(String)`                                   | `VaultSource.at(address).token(secretValueOrChars).path(…).build()`, then `addSource(…)`; a token only as `SecretValue` or `char[]`. `VaultSource.configured()` for the server of `vault.properties` |
| `…config.impl.secrets.SecretConfigEntryLeaf` (in `mConfigSecrets`)                | `…config.spi.SecretConfigEntryLeaf` (in core); use the constructor with `ConfigEntryMetadata`                                                            |
| `AwsSecretsManagerConfigSource.builder()…withRegion(…)`                           | `AwsSource.inRegion(region).secret(…).build()` (or `AwsSource.configured()`), then `addSource(…)`                                                        |
| `ConfigFactoryBuilder.addSecretsProvider(id, config, scope)`, `setSecretsProviderConfig(map)` | removed; add an instance of a secrets provider with `addSource(SourceSpec.of(scope, StorageInstanceSpec.builder("<providerID>").parameter(…).build(), null))`. Credentials in the spec only as `SecretValue`; the factory erases them at close |
| settings `SECRETS_PROVIDER_ID`, `SECRETS_PROVIDER_CONFIG`, `ADDITIONAL_SECRETS_PROVIDERS` | removed; the provider's own parameters go into the `StorageInstanceSpec`, the scope into `SourceSpec` |
| `ConfigSecretsProviderInterface` (own secrets provider) | `ConfigSecretsProvider` and `ConfigSecretsInstance` (core, `config.interfaces`), contributed with `.secretsProvider(id, category, supplier)` in the module descriptor; the module depends on `mconfigsecrets`. Since 0.9.1: `ConfigSecretAccess` and `ConfigSecretAccessInstance`, `.secretAccess(…)`. See "Own modules" |
| `ZooKeeperConfigLocation`, `ZooKeeperConfigSource`                                | removed; the storage uses ordinary locations                                                                                                            |
| `…config.impl.source.kubernetes.KubernetesFeatures`                               | `…config.source.kubernetes.KubernetesFeatures`; most settings moved into the bootstrap configuration, see [Bootstrap configurations](#bootstrap-configurations-of-the-modules) |
| `…config.impl.source.kubernetes.fabric8.KubernetesFabric8Features`                | `…config.source.kubernetes.fabric8.KubernetesFabric8Features`; likewise                                                                               |
| setting `KUBERNETES_ALLOW_ENV_SECRETS` (`ALLOW_ENV_SECRETS`), both Kubernetes modules | removed; it never had an effect. Delete it                                                                                                          |
| setting `KUBERNETES_MAX_KEY_SIZE` (Java `MAX_KEY_SIZE`), both Kubernetes modules  | `KUBERNETES_MAX_VALUE_SIZE` (`MAX_VALUE_SIZE`), no alias; it may only be lowered. See [Behaviour changes](#behaviour-changes-to-check), Kubernetes mounted volumes |
| global file `.config/metabit/mConfig/mconfig.properties`                          | no longer read (a WARNING names each copy); move its settings to `.config/<company>/<application>/mconfig.properties`                                  |
| setting `ADDITIONAL_MODULE_PATHS` (`MCONFIG_RUNTIME_MODULES`)                     | removed; nothing read it. Delete it                                                                                                                     |
| `ConfigUtil.copySchemeDefinedEntriesToJavaProperties()`                           | `copySchemaDefinedEntriesToJavaProperties()`; the old name stays, deprecated, until 0.9.10                                                             |
| `ConfigFeature.SettingLevel.ANY`, `SettingLevel.allowsGlobalFile()`               | removed; use `COMPONENT` (the default; same channels except the former global file)                                                                     |

The old setting names do not work in 0.9: in a component file or the runtime settings they are reported as unknown
(WARNING) and ignored. Rename them. The Java constants `WinRegistryFeatures.REGISTRY_BASE_PATH` and
`WinRegistryJNIFeatures.REGISTRY_BASE_PATH` are gone too; use `WINDOWS_REGISTRY_BASE_PATH`.

## Bootstrap configurations of the modules

Modules that connect to an outside system read their settings from a **bootstrap configuration** of the application
(`vault`, `aws`, `zookeeper`, …): an ordinary configuration, e.g. `src/main/resources/.config/<company>/<app>/vault.properties`.
Since 0.9.0 each module bundles the schema of that configuration and declares it in its module descriptor, so its
defaults, types and `SECRET` markings apply everywhere, on the module path too, and also when the configuration is
renamed (`*_BOOTSTRAP_CONFIG_NAME`). With that, the keys follow one style: no module prefix, `/` for groups, camelCase,
durations with their unit. Settings that duplicated these keys are removed; the bootstrap configuration is the one place.

| Module | 0.8.x key or setting | 0.9 key |
|---|---|---|
| Vault | `auth.kubernetes.role`, `auth.kubernetes.mount`, `auth.kubernetes.tokenPath` | `auth/kubernetes/role`, `auth/kubernetes/mount`, `auth/kubernetes/tokenPath` |
| Vault | `auth.allowInsecureTransport` | `auth/allowInsecureTransport` |
| Vault | token file from `KUBERNETES_SA_TOKEN_PATH` when `auth.kubernetes.tokenPath` was unset | `auth/kubernetes/tokenPath` only (default: the standard ServiceAccount token) |
| Vault, AWS Secrets Manager | `pollInterval` | `pollIntervalMs` |
| ZooKeeper | `zookeeper/connectString`, setting `ZOOKEEPER_CONNECT_STRING` | `connectString` |
| ZooKeeper | `zookeeper/rootPath`, setting `ZOOKEEPER_ROOT_PATH` | `rootPath` |
| ZooKeeper | `zookeeper/sessionTimeoutMs`, setting `ZOOKEEPER_SESSION_TIMEOUT_MS` | `sessionTimeoutMs` |
| ZooKeeper | `zookeeper/retryBaseSleepMs`, `zookeeper/retryMaxRetries`, settings `ZOOKEEPER_RETRY_BASE_SLEEP_MS`, `ZOOKEEPER_RETRY_MAX_RETRIES` | `retryBaseSleepMs`, `retryMaxRetries` |
| Kubernetes (both) | setting / key `KUBERNETES_API_ENDPOINT`, runtime setting `MCONFIG_RUNTIME_KUBERNETES_API_ENDPOINT` | `apiEndpoint` |
| Kubernetes (both) | `KUBERNETES_NAMESPACE` (Fabric8) | `namespace` (both modules) |
| Kubernetes (both) | `KUBERNETES_CONFIG_DIR_PATHS`, `KUBERNETES_SECRETS_DIR_PATHS`, runtime settings `…_CONFIG_DIR`, `…_SECRETS_DIR` | `configDirs`, `secretsDirs` (comma-separated) |
| Kubernetes (both) | `KUBERNETES_SA_TOKEN_PATH`, `KUBERNETES_SA_NAMESPACE_PATH`, `KUBERNETES_SA_CA_CERT_PATH`, runtime settings `…_SA_*_PATH` | `serviceAccount/tokenPath`, `serviceAccount/namespacePath`, `serviceAccount/caCertPath` |
| Kubernetes (both) | `KUBERNETES_ALLOW_INSECURE_TRANSPORT` | `allowInsecureTransport` |
| Kubernetes (both) | configuration name fixed to `kubernetes` | renamable: `KUBERNETES_BOOTSTRAP_CONFIG_NAME` |

Kubernetes keeps the settings `KUBERNETES_BYPASS_TEST`, `KUBERNETES_MAX_VALUE_SIZE` (a limit that may only be
lowered) and `KUBERNETES_TRUST_ALL_CERTIFICATES` (code only). In a pod spec, set the keys as environment variables
`<APP>_KUBERNETES_APIENDPOINT`, `<APP>_KUBERNETES_CONFIGDIRS`, … (with `mconfigsourceenvvar`: `/` becomes `_`, upper
case). Code using the removed Java constants (`KubernetesFeatures.API_ENDPOINT`, …) no longer compiles. Whether the
module runs is decided by the standard ServiceAccount token path; outside a pod set `KUBERNETES_BYPASS_TEST`.

Old keys are ignored without a message, like any key a module does not read (with `SCHEMA_STRICT_MODE`, reading an
undefined key is reported); the removed settings get the unknown-name WARNING. In a YAML or JSON file the new group
keys nest: `auth: { kubernetes: { role: myapp } }`. In a `.properties` file write them as they are:
`auth/kubernetes/role=myapp`.

Quick check: `grep -rnE "auth\.kubernetes\.|auth\.allowInsecure|pollInterval[^M]|zookeeper/|ZOOKEEPER_(CONNECT|ROOT|SESSION|RETRY)" src/ deploy/`.

If the application ships its own schema for a bootstrap configuration (`.config/<company>/<app>/vault.mconfig-schema.json`,
`setSchemas()`, `addSchemaJson()`), that schema replaces the module's as a whole, with a WARNING. Copy the module's
schema (`META-INF/mconfig/<module ID>.mconfig-schema.json` in its JAR) as a starting point.

## Schemas on the class path

A schema in a JAR now applies only to the component it belongs to: it is found next to the configuration's defaults,
at `.config/<company>/<app>/`, `.config/<app>/` or `.config/`, the most specific level first (MLIB-184). Before, every
`<name>.mconfig-schema.json` anywhere below `.config/` applied to configuration `<name>` of every component. If a
schema of yours sits under another company's or application's directory, move it next to the configuration file it
describes. Nothing changes for schemas already in their component's directory; they are now also found in JARs built
without directory entries.

## Module names

Only for code on the module path: JPMS module names now follow one pattern, `metabit.mconfig.<kind>.<name>`.
Adapt the `requires` lines of your `module-info.java`. Unchanged: `metabit.mconfig.core`, `.schema`, `.secrets`,
`.util`, `.mapper`, `.format.javaproperties`, `.format.ini`, `.format.toml`, `.format.jsonschema`.

| 0.8.x                                                            | 0.9                                                                            |
|------------------------------------------------------------------|--------------------------------------------------------------------------------|
| `metabit.mconfig.modules.format.raw`                             | `metabit.mconfig.format.raw`                                                   |
| `metabit.mconfig.modules.jsonwithjackson`                        | `metabit.mconfig.format.json.jackson`                                          |
| `metabit.mconfig.modules.tomlwithjackson`                        | `metabit.mconfig.format.toml.jackson`                                          |
| `metabit.mconfig.modules.yamlwithjackson`                        | `metabit.mconfig.format.yaml.jackson`                                          |
| `metabit.mconfig.modules.yamlwithsnakeyaml`                      | `metabit.mconfig.format.yaml.snakeyaml`                                        |
| `metabit.mconfig.modules.mConfigLoggingSlf4j`                    | `metabit.mconfig.logging.slf4j`                                                |
| `metabit.mconfig.modules.envvar`                                 | `metabit.mconfig.source.envvar`                                                |
| `metabit.mconfig.modules.filesystem`                             | `metabit.mconfig.source.filesystem`                                            |
| `metabit.mconfig.modules.jar`                                    | `metabit.mconfig.source.jar`                                                   |
| `org.metabit.platform.support.config.source.aws`                 | `metabit.mconfig.source.aws`                                                   |
| `org.metabit.platform.support.config.source.vault`               | `metabit.mconfig.source.vault`                                                 |
| `metabit.mconfig.winregistry`, `metabit.mconfig.winregistry.jni` | `metabit.mconfig.source.winregistry`, `metabit.mconfig.source.winregistry.jni` |
| `mConfigTools.main`                                              | `metabit.mconfig.tools`                                                        |

Most applications need only `requires metabit.mconfig.core;`: the storage and format modules are found through
`ServiceLoader` and need no `requires`.

## mConfigBasicBinary is class-path only

`mconfigbasicbinary` is the single shaded JAR for setups without the module path. It no longer contains a
`module-info`: before, the one JAR claimed to be a module while holding several. On the module path, depend on
`mconfigbasic` with `<type>pom</type>` (or the single modules) instead. Its POM no longer lists the bundled mConfig
modules either; if you added exclusions to avoid duplicate classes, you can drop them.

## Internal packages

Every package now says its API stability in its Javadoc; see the table on the [Versions](versions.md) page.
Packages marked **internal** (every `…impl…` package except `impl.format.jsonschema`, `config.source.core`) are for
mConfig's own modules. Code that
imports them should move to the public API; tell us what you were missing.

On the module path, these are no longer exported: `config.schema.impl`, `config.schema.impl.ext`,
`config.util.impl` (use `ConfigUtil.remapped()`, `withOverrides()`, `fromProperties()` instead), the
implementation packages of the INI, TOML and YAML formats, and core's internal packages `…config.impl`,
`…impl.entry`, `…impl.logging` and `…source.core`. mConfig's own modules use only the public API
(`config`, `config.interfaces`, `config.spi`); a build check keeps it so. A few internal packages of other modules
that mConfig's own modules share (the JSON parser in `mconfigschema`, the JSON-Jackson format, the secret entries of
`mconfigsecrets`) stay exported, marked internal. On the class path nothing is enforced; the Javadoc marker is the
warning.

What to use instead of core's internals:

| 0.8.x (internal) | 0.9 (public) |
|---|---|
| `new ConfigFactorySettings()` and setters | `FactorySettings.of(Map.of(feature, value, …))` |
| `new ConfigFactoryInstanceContext(settings)`, to run a format, schema or storage on its own | `ConfigToolContexts.standalone(settings, logger)` or `ConfigToolContexts.builder()…build()` (`config.spi`) |
| `((DefaultConfigFactory) factory).ctx.getSettings()` | `ConfigFactoryDiagnostics.settingsOf(factory)` (read-only) |
| `NullLogging.getSingletonInstance()`, `new ConsoleLogging()` | `ConfigLoggers.none()`, `ConfigLoggers.console()` (`config.spi`) |
| `((LayeredConfiguration) cfg).getLayers()` in a storage | `LayeredConfigurationInterface.getLayers()` |
| `((LayeredConfiguration) cfg).getConfigEntryFromFullKey(key, scopes)` | `cfg.getEntryTrace(key, scopes)` |
| `impl.PolicyLocationGuard` | `config.spi.PolicyLocationGuard`, for storages that take locations from settings |
| `new InMemoryLayerStorage()` as a stand-in storage for a file | `ConfigStorageLocations.detached(scope, file, format)` |

## Own modules (storages, formats, layers)

If you ship your own storage, format or layer:
- methods take `ConfigStorageLocation` instead of `ConfigLocation`/`ConfigSource`; `getStorageInstanceHandle()` is
  `getHandle()`;
- `ConfigLayerInterface.getSource()` is `getLocation()`;
- a format may supply an entry's URI fragment: `ConfigFormatInterface.fragmentFor(key)` (optional);
- the helper classes moved from internal packages to the public package `org.metabit.platform.support.config.spi`
  (class names and methods unchanged; adapt the imports):

| 0.8.x | 0.9 |
|---|---|
| `…config.impl.entry.GenericConfigEntryLeaf`, `ConfigEntryMetadata`, `AbstractConfigEntry`, `ConfigEntryFactory`, `BasicSecretValue`, `BooleanLiterals`, `SecretRedaction`, `SecretConfigEntry` | `…config.spi.…` |
| `…config.source.core.InMemoryLayer` | `…config.spi.InMemoryLayer` |
| `…config.impl.logging.LogSafe` | `…config.spi.LogSafe` |
| `…config.impl.ParseProblemReporter`, `EventRecorder`, `UriFragments` | `…config.spi.…` |
| `new …config.impl.ConfigLocationImpl(scope, storage, format, handle)` | `ConfigStorageLocations.of(scope, storage, format, handle)` (`config.spi`); locations below it with `child()` / `derive()` as before |
| a stand-in storage (e.g. `new InMemoryLayerStorage()`) for a location of a file outside any factory | `ConfigStorageLocations.detached(scope, file, format)` (`config.spi`) |
| `…config.impl.ConfigEventImpl.builder()…build()` | `ConfigEventBuilder.create()…build()` (`config.spi`); `build()` returns `ConfigEvent` |
| `…config.impl.logging.NullLogging.getSingletonInstance()` | `ConfigLoggers.none()` (`config.spi`) |

**One module descriptor per module.** mConfig no longer reads per-kind service files
(`META-INF/services/…ConfigStorageInterface`, `…ConfigFormatInterface`, `…ConfigLoggingInterface`,
`…ConfigFactoryComponent`, `…ConfigSchemaProvider`, `…ConfigSecretsProviderInterface`); a module whose only
registration is such a file is not loaded, with a WARNING naming this page. Instead:
1. Write one class implementing `ConfigModuleInterface`. Its `describe()` returns a `ConfigModuleDescriptor` with
   the module ID, the module's features (if any), and its contributions, each with an ID and a supplier:

   ```java
   public final class AcmeModule implements ConfigModuleInterface
   {
       @Override
       public ConfigModuleDescriptor describe()
           {
           return ConfigModuleDescriptor.builder("acme-store")
                   .capability("acme-store", "ACME_STORE_")     // only if the module has features
                   .features(AcmeStoreFeatures.ALL)
                   .storage("acme", StorageCategory.SHARED, ()->new AcmeConfigStorage())
                   .format("ACMEFMT", ()->new AcmeFormat())
                   .build();
           }
   }
   ```
   Pick the storage category by what the source is
   ([categories](how-it-works.md#default-scope-and-source-hierarchy)). Write suppliers as lambdas, not
   constructor references (`X::new`), so a class that can't be loaded refuses only that contribution.
2. Register that class in `META-INF/services/org.metabit.platform.support.config.interfaces.ConfigModuleInterface`
   and, with a `module-info.java`, as `provides …ConfigModuleInterface with …AcmeModule;`. Remove the per-kind
   service files and `provides` lines.
3. Features no longer register themselves from a static block; the descriptor's `features(…)` does it.
4. A module that reads its own settings from a bootstrap configuration and ships a schema for it (formerly a
   `.config/metabit/mConfig/<name>.mconfig-schema.json`, found only by the class-path scan) declares it:
   `.bootstrapConfig(AcmeFeatures.BOOTSTRAP_CONFIG_NAME, "/META-INF/mconfig/<module ID>.mconfig-schema.json")`
   and moves the file there. Core loads it through the module's class (module path included) and applies it under
   the configuration's current name, also to the read in `postInit()`.

**Secrets providers.** `ConfigSecretsProviderInterface` is replaced, without a deprecation period, by `ConfigSecretsProvider`
and `ConfigSecretsInstance` (renamed in 0.9.1 to `ConfigSecretAccess` and `ConfigSecretAccessInstance`; see the CHANGELOG). Lookups are per configuration name (`lookup(configName, key)`); null means absent, an
exception means unavailable; instances are read-only unless `isWriteable()` says otherwise, and are closed with the
factory. Contribute the provider in the module descriptor and let the module depend on `mconfigsecrets`; without
`mConfigSecrets` on the class path the provider is refused with a WARNING and a `SOURCE_UNAVAILABLE` event (detail
code `SECRETS_ADAPTER_MISSING`). A backend that delivers whole configurations belongs in the storage SPI instead.

**Factory hooks.** The interface `ConfigFactoryComponent` is renamed `ConfigFactoryHook` (same package,
`config.interfaces`), and its `getComponentID()` is renamed `getHookID()`; `initialize` takes a
`ConfigFactoryContext` (was the internal `ConfigFactoryInstanceContext`); `postInit` and `close` are unchanged. Rename
both in your class; it is registered with `.factoryHook(id, supplier)` in the module descriptor, as before.

**No internal types in SPI signatures.** Every SPI method that took one of core's internal classes now takes its
public interface. Change the parameter types in your implementation (and the imports):

| 0.8.x | 0.9 |
|---|---|
| `ConfigLoggingInterface.init(ConfigFactorySettings)` (own logger) | `init(FactorySettings)` |
| `ConfigFormatInterface.testComponent(ConfigFactorySettings, logger)`, `initialize(ConfigFactoryInstanceContext)` | `testComponent(FactorySettings, logger)`, `initialize(ConfigFactoryContext)` (now optional, a default method) |
| `ConfigSchemaProvider.discoverSchemas(ConfigFactoryInstanceContext)` | `discoverSchemas(ConfigFactoryContext)` |
| `ConfigSchema.fromJSON(json, ConfigFactoryInstanceContext)`, `ConfigSchemaFactory.createSchemasFromJSON(json, …)`, `ConfigSchema.init(…)` | the same with `ConfigFactoryContext`; outside a factory, `ConfigToolContexts.standalone(settings, logger)` gives you one |
| `ConfigSchema.transferDefaults(DefaultLayer)` | `transferDefaults(DefaultsSink)` |
| `LayeredConfigurationInterface.add(layer, ConfigLocation)`, `getContext()` returning `ConfigFactoryInstanceContext` | `add(layer, ConfigStorageLocation)`; `getContext()` returns `ConfigFactoryContext` |

The storage classes of mConfig's own modules (`EnvVarConfigStorage`, `JARConfigSource`, `VaultConfigStorage`,
`AwsSecretsManagerConfigStorage`, `ZooKeeperConfigStorage`, the Windows registry storages) implement
`ConfigStorageInstance` now; the constructors of the Vault and AWS storages are no longer public, and their
`setAddressOverride()`, `setTokenOverride()` and `setRegionOverride()` are gone: use `VaultSource` / `AwsSource`.

**Storages.** `ConfigStorageInterface` is removed. A storage is now a `ConfigStorageProvider` (one kind of storage:
`test`, `defaultInstances`, `createInstance`) and its `ConfigStorageInstance`s (`init`, `getDefaultLocations`,
`postInit`, data access, `close`), contributed with `.storage(id, category, supplier)`. A storage with one instance
wraps it in `SingleInstanceStorageProvider`. An instance returns its locations from `getDefaultLocations()` instead of
registering them in `init()`. `isInitializedWhenAddedAsSource()` is gone, and so is
`ConfigFactoryBuilder.addSource(ConfigStorageLocation)`: an application no longer creates storage instances itself.
It adds a `SourceSpec` (`addSource(SourceSpec)`, or a module's spec builder such as `VaultSource`, `AwsSource` or
`FilesSource`); the factory creates the instance, or shares one with equal parameters, and runs and closes it.

To migrate a third-party storage:
1. Split the class in two: a `ConfigStorageProvider` (the kind of storage, no connection) and a
   `ConfigStorageInstance` (the data access).
2. Move `test(...)` to the provider: `test(FactorySettings, ConfigLoggingInterface)` (was `ConfigFactorySettings`),
   once per factory.
3. Provider: `getStorageID()` and `getStorageName()` replace the old methods of the same name. The instance
   names itself with `getProviderID()` (the provider's storage ID) and `getInstanceID()` (printable, stable,
   unique among the provider's instances, no credentials).
4. Return the default instances from `defaultInstances(BootstrapConfigContext)` and create each in
   `createInstance(StorageInstanceSpec, ConfigFactoryContext)`.
5. Instance: `init` now takes a `ConfigFactoryContext`. Do not register locations in it; return them from
   `getDefaultLocations()`. Locations that depend on the bootstrap configuration come from
   `getPostInitLocations()`, asked after `postInit(BootstrapConfigContext)`.
6. `exit()` becomes `close()`; it must not throw.
7. `createConfigurationLayer(...)` takes a `LayeredConfigurationInterface`; `updateBlobConfigurations(...)` takes a
   `BlobSink`.
8. Contribute the storage with `.storage(id, category, supplier)` in the module descriptor; the supplier creates the
   provider. A storage with one instance and no parameters uses
   `new SingleInstanceStorageProvider(id, name, supplier)` instead of a provider class.
9. Instance parameters (address, region, credentials) go in a `StorageInstanceSpec`; credentials as `SecretValue`.
   Offer a typed spec builder that returns a `SourceSpec` for `ConfigFactoryBuilder.addSource(...)`, as
   `VaultSource` and `AwsSource` do.

Details and the life cycle: the Javadoc of `ConfigStorageProvider` and `ConfigStorageInstance` (package
`org.metabit.platform.support.config.interfaces`).

**Formats: streams only.** `ConfigFileFormatInterface.readFile(File, location)` is removed. The storage opens the
content and the format parses it:
- **Format:** implement `readStream(stream, location)` only. The `location` you get is the layer's own location,
  already made by the storage; give it to your layer unchanged. Where your layer did
  `location.child(format, path)`, it now stores `location` as is. If the layer needs the file (to write back,
  or to check it is writeable), take it from `location.getHandle()`: for files it is a `Path`. `createFile(path,
  location)` and `writeFile(layer)` are unchanged; `createFile` still makes the child location itself.
- **Storage:** open the content, make the layer's location with `location.child(format, handle)`, call
  `readStream(stream, thatLocation)`, then close the stream. The handle is what you need later, e.g. the file's
  `Path`, or `null`.

## Changes in 0.9.1

Two deliberate changes of the API, made now rather than at 1.0 ([Versions](versions.md)):

- **`put()` returns a `ConfigWriteResult`** instead of nothing: where the value was written, whether a file was
  created for it, and whether reads now return it, or which location wins instead (`isEffective()`,
  `getShadowingLocation()`). Your source compiles unchanged; you may ignore the result.
  - **Recompile** everything that calls `put()`, including libraries you use that were built against 0.9.0. Code
    compiled against 0.9.0 fails at its first `put()` with `NoSuchMethodError` when run with 0.9.1.
  - **Own implementations or wrappers of `Configuration`** (and test doubles of it): change the return type of the
    `put` methods and return the wrapped call's result.
  - An empty set of scopes (`put(key, value, EnumSet.noneOf(…))`) now throws `ConfigException` with
    `ARGUMENT_INVALID`; before, it was ignored silently. So does a `null` value written to a BLOB configuration.
- **The interface for single secrets on request is renamed** (`ConfigSecretsProvider` → `ConfigSecretAccess`); see
  the CHANGELOG, "For module authors".

## Changes in 0.9.2

### 0.9.2: Filesystem settings moved to the filesystem module

Six settings that only the filesystem storage reads moved from core's `ConfigFeature` into the filesystem module
(`mconfigsourcefilesystem`, part of `mconfigbasic` and `mconfigstandard`), class
`org.metabit.platform.support.config.source.filesystem.FilesystemFeatures`. Their names got the module's prefix
`FILES_`:

| Before 0.9.2 (`ConfigFeature.…`, name)  | Since 0.9.2: Java constant                          | Name (component file, runtime settings) |
|-----------------------------------------|-----------------------------------------------------|-----------------------------------------|
| `ADDITIONAL_RUNTIME_DIRECTORIES`        | `FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES` | `FILES_ADDITIONAL_RUNTIME_DIRECTORIES`  |
| `ADDITIONAL_USER_DIRECTORIES`           | `FilesystemFeatures.ADDITIONAL_USER_DIRECTORIES`    | `FILES_ADDITIONAL_USER_DIRECTORIES`     |
| `NO_DEFAULT_DIRECTORIES`                | `FilesystemFeatures.NO_DEFAULT_DIRECTORIES`         | `FILES_NO_DEFAULT_DIRECTORIES`          |
| `FILE_MAX_SIZE`                         | `FilesystemFeatures.MAX_SIZE`                       | `FILES_MAX_SIZE`                        |
| `FILE_HOST_CREATE_LOCATION`             | `FilesystemFeatures.HOST_CREATE_LOCATION`           | `FILES_HOST_CREATE_LOCATION`            |

(`FILES_SYSTEMD_CONFIGURATION_DIRECTORY`, new in 0.9.2, is in `FilesystemFeatures` from the start.)

- **Java code:** import `FilesystemFeatures` and use it instead of `ConfigFeature` for these constants; values and
  method calls stay the same:
  ```java
  import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;

  builder.setFeature(FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES, List.of("HOST:/etc/demoapp"));
  ```
  With `import static …ConfigFeature.*`, add `import static …FilesystemFeatures.*` and write `MAX_SIZE` and
  `HOST_CREATE_LOCATION` for the two renamed constants.
- **Build and `module-info.java`:** code that names these constants needs the filesystem module at compile time.
  With `mconfigbasic` or `mconfigstandard` nothing changes. If you depend on `mconfigsourcefilesystem` with
  `runtime` scope (Gradle: `runtimeOnly`), make it `compile` (`implementation`); a `module-info.java` needs
  `requires metabit.mconfig.source.filesystem;`.
- **Component files, runtime settings, `setFeature(String, …)`:** the old names keep working until 0.9.10, with a
  deprecation WARNING naming the new one; `MCONFIG_RUNTIME_FILE_MAX_SIZE` / `-Dmconfig.runtime.file.max.size` too.
  Switch to the `FILES_` names at your convenience.
- **Without the filesystem module** on the class path (a JAR-only setup), the names are unknown: a component file
  gets a WARNING for them, as for any unknown setting. Before, they were accepted and had no effect.

Quick check (with the removed `FILENAME_EXTENSION_MAPPINGS`, below): `grep -rnE "ConfigFeature\.(ADDITIONAL_(RUNTIME|USER)_DIRECTORIES|NO_DEFAULT_DIRECTORIES|FILE_MAX_SIZE|FILE_HOST_CREATE_LOCATION|FILENAME_EXTENSION_MAPPINGS)" .`

### 0.9.2: other changes to check

- **macOS, FreeBSD, OpenBSD, NetBSD, DragonFly BSD, Solaris, HP-UX, QNX:** mConfig now recognises these systems and
  searches their usual directories ([How it works](how-it-works.md#filesystem-search-paths-fileconfigstorage));
  before, they got the fallback paths `~/.<app>/` and `./.config/<app>/`. Files kept there are still read; check
  whether a file in one of the newly searched directories now overrides them. AIX keeps its paths; its fact `os` is
  `AIX` now instead of `LINUX`.
- **Operating system names mConfig does not know get the fallback paths**, rather than a guess: "Darwin" no longer
  counts as macOS (runtimes on iOS reported it too), MINIX and other names containing "nix" no longer count as Linux.
  If you relied on the old paths there, assert the system in code: `setFact(ConfigFactKey.OS, "LINUX")`.
- **Windows, macOS: the APPLICATION folder is the installation's folder**, the folder the program was started from
  ([How it works](how-it-works.md#filesystem-search-paths-fileconfigstorage)), no longer the folder of mConfig's
  filesystem JAR. With a single ("fat") JAR nothing changes. In a `bin/` + `lib/` layout, move configuration from
  `<root>/lib/.config/<app>/` (or `<root>/lib/<app>/`) to `<root>/.config/<app>/` (or `<root>/<app>/`); on Windows a
  WARNING names configuration still found at the old place. Programs started from a class folder, inside a container
  or from a jlink image have no APPLICATION folder; to keep one, set `FILES_APPLICATION_DIRECTORY` to the folder.
- **A `SecretValue` written to a key the schema marks `SECRET` is copied.** Erasing your object after the write no
  longer wipes the stored secret, and closing the configuration no longer erases your object; mConfig erases its
  copy when the configuration is closed.
- **`Configuration` has two new methods**, `put(key, SecretValue, scope)` and `put(key, SecretValue, scopes)`, as
  default methods that refuse the write (`NOT_WRITEABLE`). Own implementations or wrappers of `Configuration` compile
  unchanged; a wrapper should pass them on to the wrapped configuration.
- **The log file of `LOGGING_REDIRECT_TARGET` must be a regular file** or a symbolic link to one, whichever way it is
  set (code, `MCONFIG_RUNTIME_DEBUG_OUTPUT`, component file). A device is refused with a WARNING and another logger
  takes over: replace `file:/dev/null` with `quiet` and `file:/dev/stderr` with `stderr`. Relative paths keep working.
- **The logger settings in the component file take effect** (`LOGGING_TO_USE_IN_CONFIGLIB`,
  `LOGGING_REDIRECT_TARGET`); before, they were ignored. Check that a component file does not hold a forgotten value
  there; code still wins over it.
- **Deeply nested input** (more than 128 levels) is refused as a parse error. No real configuration nests that deep.
- **Bundled defaults: every class path level is read.** If you ship a configuration file at more than one of
  `.config/<company>/<app>/`, `.config/<app>/` and `.config/`, keys missing from the most specific file now come from
  the less specific one; before, only the most specific file was read and missing keys took the schema `DEFAULT`.
  Check that a less specific file (perhaps a leftover, or one in another JAR at `.config/`) holds nothing you don't
  want. Diagnostics name the resource now (`config:[PRODUCT]:JAR:/.config/acme/app/network.properties` instead of
  `config:[PRODUCT]:JAR:/`), and each value appears once in `get -v` and in `validate()` results, not several times.
  See [How it works](how-it-works.md#bundled-defaults-on-the-class-path-jar-storage).
- **`ConfigFeature.FILENAME_EXTENSION_MAPPINGS` is removed.** mConfig never read it, so setting it had no effect.
  Delete it from code; in a component file it is now reported as an unknown setting. Which formats read which file
  extensions is set with `FILE_FORMAT_READING_PRIORITIES` and the installed format modules.
- **The `mconfig` CLI reports unknown options** and surplus arguments: exit code 2 and a message naming them. Before,
  they were ignored. Scripts that pass an option the tool does not know (often `-o JSON`, documented by mistake; the
  option is `-f JSON`) now fail instead of getting human-readable output. Correct the option.
- **`ConfigEntry.getStorageType()` is renamed `getStoredType()`.** The old name is deprecated and removed by 0.9.10.
  Replace calls; an own `ConfigEntry` implementation or wrapper overrides `getStoredType()` instead (until then,
  overriding the old name still works, as the new method asks it).
- **The fact-like settings are deprecated** (removed by 0.9.10). They keep working until then.

  | Before                                                        | Since 0.9.2                                                                                  |
  |:--------------------------------------------------------------|:---------------------------------------------------------------------------------------------|
  | `settings.getString(ConfigFeature.HOSTNAME)`                  | `factory.getFacts().get(ConfigFactKey.HOST).map(ConfigFact::getDisplayValue)`                 |
  | `settings.getString(ConfigFeature.CURRENT_USER_ID)`           | `factory.getFacts().get(ConfigFactKey.USER)…`                                                 |
  | `settings.getObject(CURRENT_PLATFORM_OS, OperatingSystem.class)` | `OperatingSystem.fromName(factory.getFacts().get(ConfigFactKey.OS)…)` (new `OperatingSystem`) |
  | `builder.setFeature(ConfigFeature.HOSTNAME, "web01")`         | `builder.setFact(ConfigFactKey.HOST, "web01")` (likewise `USER`, `OS`)                       |
  | in a module: `ctx.getSettings().getString(HOSTNAME)`          | `ctx.getFacts().get(ConfigFactKey.HOST)…` (`ConfigFactoryContext`, `BootstrapConfigContext`)  |

- **`org.metabit.platform.support.osdetection` is deprecated** (removed by 0.9.10). Import from
  `org.metabit.platform.support.config.facts` instead: `OperatingSystem` and `CPUArchitecture` keep their constants and
  numbers; `new PlatformDetector().getOs()` becomes `PlatformDetection.operatingSystem()`. The old enum converts with
  `osdetection.OperatingSystem.of(…)`.
- **The filesystem search paths follow the `os` fact.** Nothing changes unless the fact is asserted; if your component
  file has `facts/os=…` or your code calls `setFact(ConfigFactKey.OS, …)`, that operating system's directories are now
  searched.
- **`ConfigEntry.ConfigEntryFlags.READ_ONLY` and `WRITE_ONLY` are deprecated** (dropped; removed by 0.9.10). Schemas
  using them were already refused; only code naming the constants needs a change: remove it.
- **`ConfigFeature.AUTOMATIC_CONFIG_LOADING` and `CACHE_CONFIGS` are deprecated** (never read; removed in 0.9.3).
  Remove `setFeature(…)` calls and lines in component files that set them; nothing changes. From 0.9.3 code naming
  them no longer compiles, and a file setting them gets an "unknown setting" WARNING.

## Behaviour changes to check

Not API, but worth a look before upgrading; details in the CHANGELOG, section 0.9.0, "Upgrading: configuration and
deployment":
- values rejected by the schema are reported, and no longer look like missing values (`INVALID_VALUE`);
- environment variables now take effect in factories built the normal way: check what your deployments export;
  a variable for a key with an underscore must have it doubled (`..._MAX__CONNECTIONS` for `max_connections`, since
  0.8.17); the WARNING of 0.8.17 for the old naming is gone;
- Linux: `/etc/<app>/` is read again (lowest HOST location; ignored from 0.8.12 to 0.8.17). Files left there apply
  again; remove or move them if they should not;
- INI files are strict, INI and YAML are read as UTF-8;
- INI: a value starting with `"` is a quoted value now (`name = "My App"` reads as `My App`, without the quotes;
  `\n`, `\t`, `\"`, `\\` inside are escapes). mConfig writes values in quotes where needed, so a value with a line
  break, or with `;`/`#` after a space, no longer breaks the file or comes back cut off;
- YAML with SnakeYAML: `getString()` of an unquoted `yes`/`no`/`on`/`off` returns the text as written, no longer
  `true`/`false`; `getBoolean()` is unchanged;
- a schema using `FLAGS` other than `MANDATORY` (`READ_ONLY`, `WRITE_ONLY`, `SENSITIVE`, or `SECRET` without
  `"SECRET": true`) is refused as a whole: those flags were never enforced. Remove them; secrets need `"SECRET": true`.
  A mistyped entry key (`SECERT`, `DEFUALT`) or `"SENSITIVE": true` refuses the schema too; other unknown keys get a
  WARNING. Load your schemas once in a test to find all problems;
- two modules doing the same job (both Kubernetes modules, both registry modules) are refused together;
- **storage order within a scope** comes from storage categories
  ([How it works](how-it-works.md#default-scope-and-source-hierarchy)). Relevant only where storages share one
  scope:
  - Kubernetes values read through the API, and the mounted ConfigMap volumes (`kubernetes-mounts`), now
    rank as deployment sources; before, the API values ranked below all other storages and the volumes as `files`;
  - secrets providers (replacing `addSecretsProvider()`) rank by their declared category, normally above all other storages of the scope (`SECRET_STORE_LOCAL`, `SECRET_STORE_SHARED`); the former `secrets.<provider>` storages ranked second;
  - locations added with `addSource()` or by factory hooks are placed at their rank instead of always on top of their
    scope: a file location added in `SESSION` now ranks below the environment variables;
  - a `STORAGE_TYPE_PRIORITIES` you set ranks first as before; storages it does not name follow in category
    order;
- **Kubernetes mounted volumes** (MLIB-180):
  - both kinds moved from `CLUSTER` to `SESSION` scope, as they come from the pod spec. Local files (`USER`, `HOST`,
    `APPLICATION`, also values written with the `mconfig` CLI) no longer shadow them; to let a local directory win,
    add it at `RUNTIME` with `FILES_ADDITIONAL_RUNTIME_DIRECTORIES` (`ADDITIONAL_RUNTIME_DIRECTORIES` before 0.9.2). Within `SESSION`: Secret volume > environment variable >
    ConfigMap volume;
  - **Secret volumes have a new layout**: `<secrets dir>/<config>/<key>`, one file per key, mounted per Secret
    (`mountPath: /etc/secrets/network`). Files directly in the secrets directory (`/etc/secrets/network.properties`)
    are no longer read. Every entry is secret by source (`getSecret()` works without a schema); values are not
    parsed. Storage `kubernetes-secret-mounts`, `SECRET_STORE_LOCAL`, from the new module `mConfigSourceMountedSecrets`
    (the Kubernetes modules bring it along). Its README has the layout with both pod-spec variants;
  - `KUBERNETES_MAX_KEY_SIZE` is now `KUBERNETES_MAX_VALUE_SIZE` (Java: `MAX_VALUE_SIZE`), no alias. It may only be
    lowered: a value above 1 MiB, even from code, is ignored with a WARNING. Mounted secret values have their own
    limit, `MOUNTED_SECRETS_MAX_VALUE_SIZE` (1 MiB, lowering only);
  - code that used `MountedDirectoryStorage` from `…impl.source.filesystem` (an internal class) finds it in
    `mConfigSourceMountedSecrets`, package `…config.source.mounted`; `MountPoints` is a top-level interface there;
- `DISABLED_MODULE_IDS` now also covers factory hooks and secrets providers;
- a format or storage that can't be created (wrong Java version, missing dependency) is left out with a WARNING and
  a `SOURCE_UNAVAILABLE` event (`CONTRIBUTION_UNAVAILABLE`) instead of failing `build()`; the rest keeps working;
- per-kind service files (`META-INF/services/…ConfigStorageInterface`, `…ConfigFormatInterface`, …) are not read
  any more. A third-party module needs a module descriptor ([Own modules](#own-modules-storages-formats-layers));
  a per-kind file without one gets a WARNING;
- an unknown `MCONFIG_RUNTIME_…` runtime setting gets a WARNING; before, it was dropped silently;
- URI fragments are encoded per RFC 3986.
