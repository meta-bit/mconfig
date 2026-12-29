---
description: "Extend mConfig with your own settings via ConfigFeatureBase, write custom extensions, and control data types, schema formats and priorities."
---
# 3.10 Extensions and Advanced Use

## Extensions and Advanced Features

mConfig allows you to extend its functionality by adding new configuration features without modifying the core library. This is useful for building custom storage backends or format providers.

### ConfigFeatureBase

To create a new feature, use `ConfigFeatureBase`. It provides a standard implementation of `ConfigFeatureInterface` that defines the feature name, value type, and optional default value.

```java
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureBase;
import org.metabit.platform.support.config.ConfigFeatureInterface;

public class MyModuleFeatures {
    public static final ConfigFeatureInterface MY_SETTING = 
        new ConfigFeatureBase("MY_MODULE_SETTING", ConfigFeature.ValueType.STRING, "default_val");

    public static final java.util.List<ConfigFeatureInterface> ALL = java.util.List.of(MY_SETTING);
}
```

Since 0.9.0 the module declares its features in its module descriptor, with a capability whose prefix starts
every feature name (no static registration block; `ConfigFeatureRegistry` is deprecated):

```java
public final class MyModule implements ConfigModuleInterface {
    @Override
    public ConfigModuleDescriptor describe() {
        return ConfigModuleDescriptor.builder("my-module")
                .capability("my-module", "MY_MODULE_")
                .features(MyModuleFeatures.ALL)
                .build();
    }
}
```

Register `MyModule` in `META-INF/services/org.metabit.platform.support.config.interfaces.ConfigModuleInterface`
(and with `provides` in `module-info.java`). Declaring the feature enables the library to:
1. Validate values set via string names: `builder.setFeature("MY_MODULE_SETTING", "custom_val")`.
2. Access the feature without a direct dependency on the module's feature class.
3. Support "self-configuration" via the component's `.config/<company>/<application>/mconfig.properties`
   (module features are level `COMPONENT` unless the module overrides `getSettingLevel()`).
4. Provide case-insensitive lookups (ignoring underscores and case).

For example, a user of your module could configure it without importing `MyModuleFeatures`:

```java
ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("ACME", "App")
    .setFeature("MY_MODULE_SETTING", "some-value");
```

### Writing Custom Extensions

For details on implementing a custom storage (`ConfigStorageProvider` and `ConfigStorageInstance`) or `ConfigFormatInterface`, please refer to the developer documentation in project `devdocs/library_development.md` (not included in public docs).

For common utility adapters (Properties, Overrides, Remapping), see [3.9 Utilities and Adapters](utilities-and-adapters.md).

## Advanced use

Why perform

* parameter validation, 
* checks for presence of mandatory settings,
* generation of parameter documentation
yourself? mConfig has a built-in facility for this and more. 

You describe all the entries your configuration can have,
and mConfig takes care of the checking. 


## Data types
### Config schema formats
#### Internal format 0: single ConfigSchemaEntry
    {
    "key":"mandatory key / configuration entry name",
    "TYPE":"mandatory type",
    "DEFAULT":"optional default value; any JSON type matching TYPE (string, number, boolean, array)",
    "DESCRIPTION":"optional description, for the documentation",
    "DESCRIPTION":{"en":"English description", "de":"Deutsche Beschreibung"},
    "PATTERN":"optional validation pattern",
    "SCOPES":[ "optional", "scopes", "this", "is", "valid", "in"],
    "FLAGS":["flags"],
    "SECRET":false,
    "HIDDEN":false
    }

Multi-language descriptions are supported by providing a map of language codes to description texts. When requested via `getDescription(Locale)`, the library will first check this map, then fall back to standard `ResourceBundle` lookup (using `.config/messages.properties`), and finally fall back to the single string description if provided.

**PLAN**: For FLAGS, in the future we may choose an alternative form – each being a pair with string
key and boolean value.

#### Internal format 1: ConfigSchemas, in an array. internal use only!
    [ 
    SCHEME_ENTRIES,
    GO_HERE,
    DEFINED_AS_IN_FORMAT_1
    ]

#### Format 2: full single ConfigSchema
    {
     "name":"mandatory name the Configuration is identified by",
     "entries":[ ENTRIES_AS_DEFINED_IN_FORMAT_2 ],
    }

#### Format 3: multiple full ConfigSchemas
    [
      FULL_CONFIG_SCHEMA_AS_DEFINED_IN_FORMAT_3
    ]

```mermaid
stateDiagram-v2
    direction LR
    [*] --> UNDECIDED
    UNDECIDED --> ARRAY : on [
    UNDECIDED --> SCHEME: on {
    SCHEME --> SCHEME_ENDED : on }
    SCHEME --> ENTRY_KEY: on string
    ENTRY  --> SCHEME: on next value

```

### configure priorities
#### File Type Priority
You can control the resolution priority between different file types (e.g. JSON, YAML) using the `FILE_TYPE_PRIORITIES` feature. This re-orders the search list within each scope.

#### Storage Type Priority

You can control the resolution priority between different storage types (e.g. Files vs. Registry) using the `STORAGE_TYPE_PRIORITIES` feature. This re-orders the search list within each scope.

```java
ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("company", "app")
        .setFeature(ConfigFeature.STORAGE_TYPE_PRIORITIES, List.of("files", "registry", "registryjni", "JAR"));
try (ConfigFactory factory = builder.build()) 
        {
        // ...
        }
```
mConfig's own storage IDs include `RAM`, `envvar`, `files`, `registry`, `registryjni`, `vault`, `aws-secrets`,
`kubernetes`, `JAR`. Since 0.9.0 a list you set may name only some storages; the others follow in the order of
their [storage categories](how-it-works.md#default-scope-and-source-hierarchy).

Additional directories provided via features like `FILES_ADDITIONAL_USER_DIRECTORIES` are typically **prepended** to the search list for their scope. This makes them the preferred location for creating new configuration files, while still allowing default files in standard locations to provide values (unless the same key is defined in the additional directory).
