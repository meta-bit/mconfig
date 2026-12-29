---
description: "Advanced mConfig examples: scoped writes, format order, strict schemas, missing values, update subscriptions and storage priorities."
---
# Advanced Configuration Handling

This page collects higher-level patterns for controlling how mConfig resolves, validates, and writes configuration data.


## 1. Write with scope control
Writes are scoped and follow a "least surprise" policy:

```java
Configuration cfg = factory.getConfig("network");

cfg.put("server/port", 8081, ConfigScope.USER);
```


## 2. Control file format order
Reading and writing can use different format orders:

```java
ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("ACME", "ourApp")
        .setFeature(ConfigFeature.FILE_FORMAT_READING_PRIORITIES,
            List.of("TOML", "YAML", "JSON", "properties"))
        .setFeature(ConfigFeature.FILE_FORMAT_WRITING_PRIORITIES,
            List.of("TOML", "YAML", "JSON"));
```

## 3. Use strict schemas
To reject unknown keys, turn on strict mode:

```java
ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("ACME", "ourApp")
        .setFeature(ConfigFeature.SCHEMA_STRICT_MODE, true);
```

## 4. Missing values behavior
Schema defaults apply without any setting: a key with a `DEFAULT` in the schema returns it. If a key
with neither value nor default should return `null` instead of throwing:

```java
ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("ACME", "ourApp")
        .setFeature(ConfigFeature.EXCEPTION_ON_MISSING_ENTRY, false);
```

## 5. Subscribe to updates
React when values change at runtime:

```java
Configuration cfg = factory.getConfig("network");

cfg.subscribeToUpdates(location -> {
    System.out.println("Config changed in scope: " + location.getScope());
});
```

NB: The changes are automatically propagated to the mConfig Configurations anyhow.
If you take the values from the Configurations directly, they will be up-to-date.
Above subscription is to support triggering actions when the configuration changes,
e.g. thread restarts.

## 6. Read from some scopes only
A read goes through all scopes, highest priority first, down to the schema default. To look at some scopes only,
pass them with the read:

```java
Configuration cfg = factory.getConfig("network");
// only the user's own setting and the bundled default, nothing set host-wide or by policy
ConfigEntry entry = cfg.getConfigEntryFromFullKey("server/port", EnumSet.of(ConfigScope.USER, ConfigScope.PRODUCT));
String port = (entry != null) ? entry.getValueAsString() : null;
```

The setting `FALLBACKS_ACROSS_SCOPES`, shown here until 0.9.1, has no effect: mConfig does not read it.

## 7. Prioritize storage types
If multiple storage backends are available, change their priority within a scope:

```java
try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "ourApp")
        .setFeature(ConfigFeature.STORAGE_TYPE_PRIORITIES,
            List.of("files", "registry", "JAR"))
        .build())
    {
    // Files override registry, registry overrides JAR defaults.
    }
```

## 8. Use secret stores
Secrets marked `"SECRET": true` in a schema are read from the ordinary storages. Secret stores (secrets providers)
such as Vault, AWS Secrets Manager and Kubernetes (API and mounted Secret volumes) are reached through connector
modules, which deliver entries already marked secret
([Where secrets come from](../handling-secrets.md#where-secrets-come-from)). A module's `ConfigSecretAccess`
(since 0.9.1; `ConfigSecretsProvider` in 0.9.0; needs `mconfigsecrets`) supplies single secrets on request, e.g. from an OS credential store. mConfig has no such
module yet, so the ID below stands for your own or a third-party one. Add an instance as a source:

```java
ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("ACME", "ourApp")
        .addSource(SourceSpec.of(ConfigScope.USER,
                                 StorageInstanceSpec.builder("<accessID>").build(),
                                 null));
```

See [Handling secrets](../handling-secrets.md).

Related docs:
- [Config Features](../config-features.md)
- [Priorities and Hierarchies](../priorities-and-hierarchies.md)
- [Writing Configurations](../writing-configurations.md)
