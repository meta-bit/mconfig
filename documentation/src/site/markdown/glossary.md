---
description: "Glossary of mConfig terms such as scope, storage, location, layer, format, feature and module, each with the one meaning used in docs and API."
---
# 4.5 Glossary

The terms mConfig uses, in the order an application developer meets them: first what you read and write,
then how mConfig finds it, then the parts that extend mConfig. Each term has one meaning in this
documentation and in the API; where everyday English or another library uses the same word differently,
the last column says so.

Terms marked *planned* describe the design of an upcoming release; the API for them does not exist yet.

## Reading configuration

| Term | Meaning | Example | Not to be confused with |
|---|---|---|---|
| **Configuration** | A named set of entries an application reads, assembled from layers in scope order. | `factory.getConfig("network")` | mConfig settings (features) |
| **Entry / key** | One value with its metadata. The key is hierarchical, with `/` as separator: a relative path, the same in every storage. A dot is part of the key (names such as `db.password` or `tls.crt` contain dots). | `server/port` | – |
| **Scope** | One of the 10 priority tiers, from POLICY (highest) to PRODUCT (lowest). See [Scopes](scopes.md). | HOST, USER | – |
| **Schema** | Declares a configuration's keys: type, default, validation, `SECRET`. See [Configuration Schemas](configuration-schemas.md). | `network.mconfig-schema.json` | – |
| **Event** | A record of something noteworthy during the factory's life, kept in the factory's event list. See [Config Events](config-events.md). | `SOURCE_UNAVAILABLE` | log lines |

## Where configuration comes from

| Term | Meaning | Example | Not to be confused with |
|---|---|---|---|
| **Storage** | A *kind* of place where configuration is kept. Technical term; the documentation also says **source** informally, as in `addSource()` and the module names `mConfigSource…`. Each storage has a storage ID; the features `STORAGE_TYPE_PRIORITIES` and `STORAGE_TYPE_ALLOW_ALL_STORAGES` take lists of storage IDs. | files, JAR resources, environment variables, Windows registry, Vault, ZooKeeper | location (a place *within* a storage) |
| **Format** | How stored data is written. | properties, YAML, JSON, TOML | storage |
| **Location** | A specific place within a storage, with a scope. A *search location* may yield several *layer locations*. Locations stay traceable for every entry, secret ones included. | `/etc/opt/acme/shop/` (HOST), one file in it | storage |
| **Search list** | The ordered list of search locations a factory reads. | `mconfig <company>:<app> search-paths` | – |
| **Layer** | The entries read from one layer location. | the contents of one `network.yaml` | – |
| **Storage provider** (since 0.9.0) | The plug-in for one kind of storage, implemented as `ConfigStorageProvider`: it decides whether the storage may run, proposes default instances, and creates instances. "Provider" in the sense of a Terraform or OAuth provider. A storage with exactly one instance uses `SingleInstanceStorageProvider`. | the Vault provider | a ServiceLoader "service provider" (Java's term for any implementation found through `META-INF/services`) |
| **Storage instance** (since 0.9.0) | One configured use of a storage, implemented as `ConfigStorageInstance` and created by its provider; its parameters are a `StorageInstanceSpec`. | Vault at `https://vault.example.com:8200` | storage (the kind) |
| **Storage category** (since 0.9.0) | What kind of source a storage is. Within one scope, the category sets a storage's rank; mConfig defines the categories and their order. See [storage categories](how-it-works.md#default-scope-and-source-hierarchy). | `DEPLOYMENT` (environment variables, Kubernetes), `SECRET_STORE_SHARED` (Vault) | scope (ranks locations across the hierarchy; the category ranks storages within one scope) |
| **Secret store** | An external system that keeps secrets and controls access to them. Commonly also called a *secrets provider*; that word means the same here. | Vault, AWS Secrets Manager, Kubernetes Secrets, an OS credential store, an HSM | the `SECRET` schema property (marks an entry; see [Secrets Concept](secrets-concept.md)) |
| **Connector** | A module that gives mConfig access to an external system, such as a secret store. | `mConfigSourceVault`, `mConfigSourceAwsSecretsManager`, the Kubernetes modules | the external system itself |
| **Direct / mediated access** | Who does the secret access. *Direct*: mConfig reads the secret itself, with nothing external in between. *Mediated*: an external system, library or protocol sits in between and guards the secret; mConfig reaches it through a connector. | direct: mounted Kubernetes Secret volumes, Java KeyStore / PKCS#12 files and encrypted values (both planned); mediated: Vault, AWS Secrets Manager, the Kubernetes API, OS credential stores (planned) | storage vs. secret access (*how* values are delivered, not *who* does the access) |
| **Secret access** (since 0.9.1) | The interface for single secrets looked up on request, for direct or mediated access: `ConfigSecretAccess`, its instances `ConfigSecretAccessInstance` (in 0.9.0 named `ConfigSecretsProvider` / `ConfigSecretsInstance`). `mconfigsecrets` presents each one as a storage provider and each instance as a storage instance. No module uses it yet; planned: OS credential stores, Java KeyStore / PKCS#12. | an OS credential store (planned) | a storage provider: the Vault, AWS Secrets Manager and Kubernetes connectors deliver whole configurations as storages |

## Setting up mConfig itself

| Term | Meaning | Example | Not to be confused with |
|---|---|---|---|
| **Feature** (mConfig setting) | A setting that controls **mConfig itself**, not the application. Set in code, through runtime settings, or in the component file; each has a setting level that limits where it may be set. See [Config Features](config-features.md). | `TEST_MODE`, `VAULT_BYPASS_TEST` | application configuration; "feature" in the sense of functionality |
| **Component** | A program or library that uses mConfig under its own company and application name. Its **component file** `.config/<company>/<app>/mconfig.properties` sets features for its own factories only. | an application, or a library inside it that builds its own factory | factory hook |
| **Bootstrap configuration** | An ordinary configuration *of the application* that a module reads to set itself up, through the usual layers. | `vault.properties` with the Vault address | features |
| **Fact** (*since 0.9.2*) | Something mConfig knows about the **environment it runs in**: host name, user, operating system; in clouds also role, zone, region, tenant. Detected by mConfig, published by modules, or set explicitly; read-only once final. Used to find HOST to ORGANIZATION locations in shared storages. See [Context Facts](context-facts.md). | `host = web-3.example.com`, `zone = eu-central-1a` | feature |

**Rule of thumb:** a feature says how mConfig should behave (you set it); a fact says where mConfig is
(it finds out).

## Extending mConfig

| Term | Meaning | Example | Not to be confused with |
|---|---|---|---|
| **Module** | A JAR that plugs into mConfig. Since 0.9.0 it announces itself through `ConfigModuleInterface`. | `mConfigSourceVault`, `mConfigFormatYAMLwithJackson` | a Java module (JPMS); a module JAR may or may not be a JPMS module |
| **Module descriptor** (*since 0.9.0*) | The data a module returns about itself, without side effects: ID, capabilities, features, contributions, bootstrap configurations, and since 0.9.2 the fact keys it publishes. | `ConfigModuleDescriptor` | – |
| **Contribution** | One thing a module adds to a factory. | a storage, a format, a logger, a factory hook, a schema provider, a secret access | – |
| **Factory hook** | A contribution that takes part in the factory's life cycle (initialise, post-initialise, close). Implemented through the interface `ConfigFactoryHook` (called `ConfigFactoryComponent` before 0.9.0). "Hook" in the sense of a hook point: core calls the registered code at given moments. It intercepts or replaces nothing. | the secrets adapter in `mConfigSecrets`, the schema exporter in `mConfigSourceFilesystem` | component |
| **Capability** (*since 0.9.0*) | A job that **exactly one module may do at a time**, with an ID and a feature-name prefix. Implementations of the same job share the capability and exclude each other: if two are present, both are refused with a WARNING that names the fix (`DISABLED_MODULE_IDS`). | `kubernetes` (prefix `KUBERNETES_`; implemented with the JDK HTTP client or with Fabric8), `windows-registry` (jnr-ffi or JNI) | feature (a capability *owns* feature names); the fact `role` |
| **Bring-up** (*planned, 0.9.3*) | Starting the storage instances in dependency order. Each **step** brings one instance to READY or UNAVAILABLE. A **bootstrap read** sees only the scopes it asks for, and only instances that are READY. The order is the **bootstrap graph**. | file → OS credential store → Vault → AWS | `init()` / `postInit()` of the 0.8 storages |
| **Context** | The object mConfig hands to a module during set-up: `ConfigFactoryContext` when a storage instance, format or factory hook is initialised, `BootstrapConfigContext` when a storage instance reads its bootstrap configuration (`postInit`). | `ctx.getRestrictedConfig("vault", scopes)` | facts |

## Words used loosely

- **source**: informal for storage, or for one of its locations; used in `addSource()` and module names.
- **provider**: in mConfig, the plug-in for one kind of external system (storage provider).
- **secrets provider**: in everyday use a secret store, or the connector to one; Vault, AWS Secrets Manager and
  Kubernetes are secrets providers in this sense, and mConfig supports them. mConfig's documentation says secret store
  or connector. (In 0.9.0 the per-key interface was named `ConfigSecretsProvider`; renamed to `ConfigSecretAccess`
  in 0.9.1 because of this clash.)
  The schema provider (`ConfigSchemaProvider`) is a looser use: it supplies schemas, not connections.
  Java's ServiceLoader calls every implementation found through `META-INF/services` a "service provider";
  that is not an mConfig term.
