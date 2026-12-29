---
description: "Define type-safe configuration contracts, default values, mandatory keys, and regex or range validation rules with mConfig JSON schemas."
---
# 2.4 Configuration Schemas

Configuration schemas define the contract for a set of configuration entries. 
They specify what keys are expected, their data types, default values, validation rules, and other metadata.

## Overview

A schema ensures that the configuration data used by the application is valid and consistent. 
When a configuration is loaded (e.g., via `getConfig(name)`), mConfig attempts to bind it to a matching schema.

### Benefits of using Schemas
- **Validation**: Automatically check if values match expected types and patterns.
- **Defaults**: Provide fallback values if none are found in any configuration layer.
- **Documentation**: Automatically generate documentation for configuration entries.
- **Type Safety**: Preserve data types (e.g., Integer, Boolean) throughout the configuration stack.
- **Security**: Identify which entries contain sensitive data (secrets).

## Example

Minimal example (single schema entry with a default):
```json
[
  { "KEY": "server/port", "TYPE": "NUMBER", "DEFAULT": 8080, "DESCRIPTION": "Listening port" }
]
```

Named schema example (multiple entries):
```json
{
  "NAME": "my-app-config",
  "ENTRIES": [
    { "KEY": "server/host", "TYPE": "STRING", "DEFAULT": "127.0.0.1" },
    { "KEY": "server/port", "TYPE": "NUMBER", "DEFAULT": 8080 }
  ]
}
```

## Schema Structure

Schemas are typically defined in JSON format. A schema file can contain a single schema or multiple named schemas.

A named schema object may carry, next to `NAME` and `ENTRIES`:

- `VERSION`: the revision of your own contract (a string, e.g. `"1.2.0"`); mConfig stores it and does not interpret it.
- `EDITION` (since 0.9.0): the edition of the schema file format, a positive integer; absent means 1. mConfig 0.9
  reads edition 1. A schema with a higher edition, or with an `EDITION` that is not a positive integer, is refused
  with `ConfigSchemaException`: a newer edition may change what properties mean, and a schema is not loaded half
  understood. Leave it out unless a tool wrote it; the plain entry array is always edition 1.

### Schema Entry Properties

Each entry in a schema (within the `ENTRIES` list) can have the following properties:

| Property         | Type    | Description                                                                                                                                                                                |
|:-----------------|:--------|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `KEY`            | String  | The hierarchical path of the entry (e.g., `database/host`).                                                                                                                                |
| `TYPE`           | String  | The data type: `STRING`, `NUMBER`, `BOOLEAN`, `BYTES`, `MULTIPLE_STRINGS`, `ENUM`, `ENUM_SET`, `URI`, `FILEPATH`, `DATE`, `TIME`, `DATETIME`, `DURATION`. (Optional, defaults to `STRING`) |
| `DESCRIPTION`    | String  | Human-readable description or Resource Bundle key for localized description. (Optional)                                                                                                    |
| `DEFAULT`        | (any)   | The default value used if no other value is provided. (Optional)                                                                                                                           |
| `PATTERN`        | String  | A validation pattern (Regex, range specification, or enum list). (Optional)                                                                                                                |
| `SECRET`         | Boolean | If `true`, the entry holds a cryptographic secret or credential: it is redacted in logs, kept out of the JVM String pool, and retrieved via `getSecret()`. (Optional, defaults to `false`) |
| `HIDDEN`         | Boolean | If `true`, the entry is hidden from automatic documentation. (Optional, defaults to `false`)                                                                                               |
| `FLAGS`          | Array   | Declarative markers for the entry: `MANDATORY` (enforced); `SENSITIVE` (planned); `SECRET` only next to `"SECRET": true`; `READ_ONLY`, `WRITE_ONLY` dropped. See below.                   |
| `ARITY`          | String  | The number of allowed occurrences (e.g., `1`, `0..1`, `1..*`). (Optional; see defaults below)                                                                                              |
| `MANDATORY`      | Object  | (Optional) Block for future-proofing and strict requirements; holds the path checks and the temporal checks `AFTER`, `BEFORE`, `REQUIRE_OFFSET`. Note this is the *block*, distinct from the `MANDATORY` entry in `FLAGS`. See below. |
| `ON_INVALID`     | String  | (Optional, since 0.9.0) `FALLBACK` or `FAIL`: what happens when a configured value fails validation. See [Invalid values](#invalid-values-on_invalid). Any other value fails the schema load.         |

Property names are matched case-insensitively, so `"KEY"` and `"key"` are equivalent. Upper case is the canonical
form, used throughout this documentation and in the files mConfig writes.

A property with a value of the wrong kind refuses the schema, naming the entry and the property (since 0.9.1):
`SECRET` and `HIDDEN` take a JSON boolean only, so `"SECRET": "yes"` is refused instead of meaning `false` and leaving
the value unprotected; `TYPE`, `FLAGS`, `WRITE_SCOPE` and `ON_INVALID` take one of their listed values; `ARITY` takes
one of the forms below; `DEFAULT` takes a single value or a list of single values, not an object; `PATTERN` must
compile where it is a regular expression (see [Validation Patterns](#validation-patterns-pattern)); `NAME` is
a string. Where a whole number is expected (`ARITY`, `MINARITY`, `MAXARITY`, `EDITION`), `2.0` counts as `2`, as
in JSON itself; `2.5` is refused.

`SCOPES`, a list of the scopes an entry may be set in, is not enforced yet: a value would be read from any scope. A
schema using it is refused (since 0.9.1; before, it was accepted and had no effect), so it does not promise a
restriction mConfig does not apply. Enforcing it is planned.

#### The type of a value

The `TYPE` an entry declares is the type of its value, wherever the value comes from (since 0.9.1). A `.properties`
file or an environment variable stores every value as text; a value `true` of a key declared `BOOLEAN` is still a
boolean: `ConfigEntry.getType()` answers `BOOLEAN`, the `mconfig` tool shows `Type: BOOLEAN`, and its JSON, YAML and
TOML output carry `true`, not `"true"`. The type as stored stays visible: `ConfigEntry.getStoredType()` (0.9.1:
`getStorageType()`) answers `STRING`, and `mconfig get` adds `Stored as: STRING` when the two differ (always with `-v`). An entry without
`TYPE` declares `STRING`. Configurations without a schema keep the type their storage delivers.

A `DEFAULT` is converted to the declared type when the schema is loaded: `"DEFAULT": 5` of a `NUMBER` is a number,
a `BYTES` default is the bytes its text stands for (Base64, else hex). A `BYTES` value stored as text, such as a
Base64 line in a `.properties` file, is decoded the same way when read, `getSecret()` included.

A `DEFAULT` that does not match its own entry (a `NUMBER` with `"DEFAULT": "TBD"`, a value outside its `PATTERN`)
is reported with a warning when the schema is loaded, and it is not used: reading the key then needs a configured
value, and `validate()` / `validateAll()` report it as `VALUE_REJECTED`. From 0.9.10 such a schema is to be refused
as a whole.

#### Boolean values

An entry of `TYPE` `BOOLEAN` accepts `true/false`, `yes/no`, `on/off` and `1/0`, in any case and with
surrounding blanks; a `DEFAULT` of `"on"` is valid. Any other value, an empty one included, does not match the
schema. Such a value is rejected and reported (see [Invalid values](#invalid-values-on_invalid)): by default the next layer,
or finally the `DEFAULT`, applies, so a typing error in one file does not switch a feature off. Writing such a value through `put()` is rejected. (Up to 0.8.16 the check
accepted `true` and `false` only.)

Without a schema, `getBoolean()` uses the first value found and throws `ConfigException` (`CONVERSION_FAILURE`) if
it is not one of these literals. See [`LENIENT_BOOLEAN_CONVERSION`](config-features.md) for the plain Java
behaviour.

#### Confidentiality markers: `SECRET` and `SENSITIVE`

These mark two different kinds of confidentiality, and most entries that are `SECRET` are also
`SENSITIVE` — though rarely the reverse. In short: `SECRET` is for cryptographic secrets and
passwords, `SENSITIVE` for information that must not leak into view, such as personal data.
See [Secret and Sensitive](secrets-concept.md#secret-and-sensitive) for the full model,
including which storage places will accept which kind of data.

Both markers suppress disclosure of the *value* only. The storage location of a marked entry
stays traceable through `getScope()`, `getLocation()` and `getURI()`, so protected data remains
findable, correctable and erasable.

#### Which markers are enforced today

The `FLAGS` array is accepted and parsed, but the library does not yet act on every marker in it:

| Marker       | Enforced? | Notes                                                                       |
|:-------------|:----------|:----------------------------------------------------------------------------|
| `MANDATORY`  | yes       | via `FLAGS`; drives default arity and presence validation                   |
| `SECRET`     | yes       | **only via the `SECRET` property**, not via `FLAGS` (see the warning below) |
| `SENSITIVE`  | no        | planned (personal data, 0.9.3); a schema using it is refused until then     |
| `READ_ONLY`  | no        | dropped (not supported); a schema using it is refused                       |
| `WRITE_ONLY` | no        | dropped (not supported); a schema using it is refused                       |

`READ_ONLY` and `WRITE_ONLY` were dropped in 0.9.2, as they have no use case in mConfig's model: where an entry may be
set is planned as the property `SCOPES`, which keys a tool may change is the tool's own setting, and "can be set,
never shown back" is what `"SECRET": true` does in output.

> **Warning:** `"FLAGS": ["SECRET"]` does **not** currently mark an entry as secret. The flag is
> stored but is not consulted by the secrets handling, which reads only the separate `SECRET`
> property. Always write `"SECRET": true`. Using the flag alone means the value is *not*
> protected — no redaction, no `SecretValue`, no wiping.

Since 0.9.0, a schema with an entry that uses a marker without effect is **refused as a whole**: `SECRET` in
`FLAGS` without `"SECRET": true` (the value would not be protected), `SENSITIVE` (not enforced yet), and `READ_ONLY`
or `WRITE_ONLY` (not supported). A schema is a contract, just like code; one that promises protection mConfig does not give fails
at load, with all such entries named in one message, so a test run finds them all at once (see
[why](#why-a-schema-is-refused-instead-of-loaded-with-a-warning)). `SECRET` in `FLAGS` next to
`"SECRET": true` is redundant and accepted. (0.8.15 to 0.8.17 only logged a WARNING.)

### Arity (`ARITY`)

The `ARITY` property defines the constraints on the number of elements for an entry. This is especially useful for `MULTIPLE_STRINGS` and `ENUM_SET` types.

- **Exact number**: `"ARITY": "3"` (exactly 3 items required).
- **Range**: `"ARITY": "1..5"` (minimum 1, maximum 5 items).
- **Open-ended**: `"ARITY": "1..*"` or `"ARITY": "1..n"` (at least 1 item, no upper limit).
- **Defaults**:
    - Mandatory entries: `1`
    - Optional entries: `0..1`
    - List types (`MULTIPLE_STRINGS`, `ENUM_SET`): `0..*` (optional) or `1..*` (mandatory).

### Validation Patterns (`PATTERN`)

Validation patterns depend on the `TYPE` of the entry:

- **`STRING`**: A Java Regular Expression. Compiled with `Pattern.UNICODE_CHARACTER_CLASS` by default, supporting Unicode property escapes like `\p{L}`.
- **`NUMBER`**:
    - **Mathematical Interval Notation**: Supports `[min, max]`, `(min, max)`, `[min, max)`, and `(min, max]`. Example: `[1024, 65535]`.
    - **Predefined Aliases**:
        - Unsigned: `uint8` (0-255), `uint16`, `uint32`, `uint64`.
        - Signed: `int8` (-128 to 127), `int16`, `int32`, `int64`, and custom bit-widths like `int7`, `int15`, `int31`, `int63`.
- **`ENUM` / `ENUM_SET`**: A pipe-separated list of valid options. Example: `DEBUG|INFO|WARN|ERROR`.
- **`URI`**: A valid URI string (RFC 3986).
- **`FILEPATH`**: A valid path on the filesystem.
    - **Path Validation Flags**: Can be placed inside the `MANDATORY` block for semantic checks:
        - `EXISTS`: `true` (path must exist)
        - `IS_DIRECTORY`: `true` (path must be a directory)
        - `IS_FILE`: `true` (path must be a regular file)
        - `CAN_WRITE`: `true` (path must be writable)
- **`DATE` / `TIME` / `DATETIME`**: Temporal types in ISO-8601 format.
    - **Temporal Validation Flags**: Placed inside the `MANDATORY` block (directly on the entry they are ignored,
      with a WARNING):
        - `AFTER`: Value must be chronologically after this (e.g., `"2020-01-01"`, `"now"`).
        - `BEFORE`: Value must be chronologically before this.
        - `REQUIRE_OFFSET`: (For `DATETIME` only) If `true`, requires the presence of a time zone offset (e.g., `+05:00` or `Z`).

Apart from the named formats (`port`, `email`, `size`, `duration`), the pattern of every type other than `ENUM` and
`ENUM_SET` is a Java regular expression, and so is a `NUMBER` pattern that is neither an interval nor an alias. One
that does not compile refuses the schema, with a reason naming the entry and `PATTERN` (since 0.9.1).

<a id="invalid-values"></a>
### Invalid values (`ON_INVALID`)

A configured value that fails its entry's checks (type, `PATTERN`, named format, arity, path or temporal flags) is
**rejected**. Since 0.9.0 a rejected value is never dropped silently:

- **Reported**, once per location and key until that location changes: a WARNING in the log and a
  `VALIDATION/VALUE_REJECTED` event ([Config Events](config-events.md#example-rejected-values)) with key, scope, location,
  reason, rule and what is used instead. The value is shown as `[REDACTED]` for `SECRET` entries; exception messages
  never contain it.
- **Then handled** as `ON_INVALID` says, or, for entries without it, as
  [`EXCEPTION_ON_INVALID_ENTRY`](config-features.md) says (default `false` = `FALLBACK`):

| `ON_INVALID` | Effect when the value is read                                                                         |
|:-------------|:------------------------------------------------------------------------------------------------------|
| `FALLBACK`   | ignored as if not set: a valid value from a lower-precedence location applies, else the `DEFAULT`     |
| `FAIL`       | `ConfigException` with reason `INVALID_VALUE` at once; lower locations and the `DEFAULT` are not used |

If nothing valid remains under `FALLBACK`, `EXCEPTION_ON_MISSING_ENTRY` decides: `true` (default) throws
`INVALID_VALUE` naming the rejected location(s), `false` returns `null`. `NO_MATCHING_ENTRY` is kept for keys
that are not configured at all.

Use `FAIL` for settings where a quiet fallback is worse than not starting, e.g. a token length or a database type:

```json
[
  { "KEY": "token.length",  "TYPE": "NUMBER", "PATTERN": "[22, 256]", "DEFAULT": 34, "ON_INVALID": "FAIL" },
  { "KEY": "database.type", "TYPE": "ENUM", "PATTERN": "embedded|mariadb|postgres", "DEFAULT": "embedded" }
]
```

**Checking at start-up.** A rejected value otherwise shows only when its key is read. `Configuration.validate()`
checks one configuration, `ConfigFactory.validateAll()` every configuration with a known schema, opened or not; both
check all locations and return the `VALUE_REJECTED` events (empty if everything passes) without throwing:

```java
List<ConfigEvent> rejected = factory.validateAll();
if (!rejected.isEmpty())
    {
    rejected.forEach(ev -> log.error(ev.getMessage()));
    throw new IllegalStateException(rejected.size()+" invalid configuration values");
    }
```

mConfig reads its schemas only in the format described on this page. Standard JSON Schema files
([json-schema.org](https://json-schema.org)) are not loaded at run time; converting them to mConfig schemas (and
back) with the `mconfig` tool is planned, through the module `mconfigformatjsonschema`. In that conversion, the
JSON Schema property `"x-mconfig-on-invalid"` stands for `ON_INVALID`.

> **Older versions:** mConfig before 0.9.0 ignores unknown schema properties, `ON_INVALID` included, without notice:
> it falls back silently. Require 0.9.0 or later where `FAIL` matters.

### Internationalization (I18N)

The `DESCRIPTION` property can be a plain string or a key in a Resource Bundle.
- mConfig looks for Resource Bundles named `messages` in the same locations as schemas (e.g., `.config/messages.properties`).
- If a matching key is found in the bundle for the current locale (configured via `ConfigFeature.PREFERRED_LANGUAGE`), the localized string is used.
- Otherwise, the raw `DESCRIPTION` string is used as a fallback.

## ConfigSchemaFactory

For 1.0 and better multi-language support (JNI/Rust/Python), use `ConfigSchemaFactory` to create schemas and entries programmatically:

```java
ConfigSchemaFactory factory = ConfigSchemaFactory.create();
ConfigSchema schema = factory.createSchema();
ConfigSchemaEntry entry = factory.createEntry("port", ConfigEntryType.NUMBER)
    .setValidationPattern("uint16")
    .setDefault("8080");
schema.addSchemaEntry(entry);
```

## Future-Proofing with the `MANDATORY` block

To ensure that future extensions to the schema format do not break older versions of the library, or conversely, that newer schemas can demand features that older versions must respect, mConfig uses a `MANDATORY` sub-item.

If a schema entry contains a `MANDATORY` block, the library MUST understand all keys within that block. If any key inside `MANDATORY` is unknown to the current version of mConfig, the schema loading will fail with an `UNKNOWN_MANDATORY_FEATURE` error.

The keys mConfig 0.9 understands in the block are the path checks `EXISTS`, `IS_DIRECTORY`, `IS_FILE` and
`CAN_WRITE` (for `FILEPATH`, each `true` or `false`), and the temporal checks `AFTER`, `BEFORE` (strings) and
`REQUIRE_OFFSET` (`true` or `false`); see [Validation Patterns](#validation-patterns-pattern). A value of the
wrong kind, such as `"EXISTS": "true"`, refuses the schema (since 0.9.1; before, it counted as `false` and the check
did not happen). So does a check on a type it does not apply to, such as `EXISTS` on a `STRING` entry (or one without
`TYPE`), or `REQUIRE_OFFSET` on a `DATE`: it used to be ignored. `"MANDATORY": true` refuses the schema too: the block is an object; for an entry that must be
present, write `"FLAGS": ["MANDATORY"]`. Up to 0.9.0 the keys `SCHEME` and `REQUIRE_PATH` were accepted in the block
but never checked; since 0.9.1 they are unknown and refuse the schema, as a key mConfig does not check must.

**Example:**
```json
{
  "KEY": "network/timeout",
  "TYPE": "NUMBER",
  "MANDATORY": {
    "UNIT": "milliseconds"
  }
}
```
In this example, if a future version of mConfig introduces a `UNIT` feature and it's placed inside `MANDATORY`, an older version that doesn't know about `UNIT` will refuse to load the schema, preventing potential misconfiguration (e.g., interpreting milliseconds as seconds).

Keys outside the `MANDATORY` block that are unknown to the library are optional: they are ignored with a WARNING,
so a schema written for a newer mConfig still loads. Since 0.9.0 there are two exceptions, which refuse the schema:

- a key that looks like a typing error of a known key (`SECERT`, `DEFUALT`, `KEYS`); the message names the key it
  probably means. A mistyped `SECRET` would otherwise leave a credential unprotected without a word. The check
  compares spelling (one or two letters off); any key containing `SECRET` (`IS_SECRET`, `SECRET_KEY`) counts as
  meaning `SECRET` too;
- `SENSITIVE`, `READ_ONLY` or `WRITE_ONLY` written as a property: they exist only as `FLAGS` values; `SENSITIVE` is
  not enforced yet, the other two are not supported.

Keys starting with `x-` or `$` (`"x-owner"`, `"$comment"`) are your own annotations and pass silently.

### Why a schema is refused instead of loaded with a warning

A schema is a contract, just like code. A program that does not compile is not run with a warning; a schema that
promises something mConfig would not do (protect a value marked with an unenforced flag, apply a mistyped
`DEFAULT`) is not loaded either. Every problem of a file is named in one message, so a single test run or CI job
finds them all.

To check schema files before they ship, without starting the application, run
`mconfig schema check <file|dir>…` (since 0.9.1): it reads them with the same rules and parser as mConfig at run
time, lists each problem on its own line and ends with exit code 1 if a file would be refused (`--strict`: also for
warnings). See [4.1 The mconfig tool](mconfig-tool.md#subcommands).

Editors and JSON validators can check schema files while you write them, with the meta-schema (a JSON Schema,
draft-07) at `https://meta-bit.github.io/mconfig/schemas/mconfig-schema.meta.json` (since 0.9.1; also in the
`mconfigschema` JAR as `META-INF/mconfig/mconfig-schema.meta.json`). Every file it accepts, mConfig accepts too; it
also flags what mConfig reads leniently, such as lower-case property names. It is listed in the
[SchemaStore](https://www.schemastore.org/) catalog, so IntelliJ IDEA, VS Code and other editors using that catalog
apply it to every `*.mconfig-schema.json` file on their own, without any setting. For other editors and validators,
a named schema can point to it with `"$schema": "<URL>"` next to `NAME`; for the plain entry array, assign the
meta-schema to `*.mconfig-schema.json` in the tool's settings. One limit: mConfig reads `PATTERN` as a Java
regular expression, so a validator using JavaScript regular expressions may accept a rare pattern mConfig refuses;
`mconfig schema check` has the final word.

## Formats

mConfig supports several JSON structures for defining schemas:

### Named Schema Object
`NAME`, `ENTRIES` and the other schema properties stand at the top of the file. Wrapped in a further object keyed by
the name, as earlier versions of this page showed, the schema is not read: mConfig refuses the file as a schema without
entries.
```json
{
  "NAME": "my-app-config",
  "ENTRIES": [
    { "KEY": "port", "TYPE": "NUMBER", "DEFAULT": 8080 }
  ]
}
```

### List of Entries (Anonymous Schema)
If a JSON file contains only a list of entries, it is treated as a schema for the configuration matching the filename (excluding `.mconfig-schema.json`).
```json
[
  { "KEY": "port", "TYPE": "NUMBER", "DEFAULT": 8080 }
]
```

## Discovery

Schemas are automatically discovered from multiple locations:

1.  **Classpath**: `<configName>.mconfig-schema.json` next to the configuration's defaults, at the levels the
    configuration files are read from, most specific first: `.config/<company>/<application>/`, `.config/<application>/`,
    then `.config/` itself (with `SUB_PATH`, its subdirectory of the first two). The most specific level wins. Since
    0.9.0 schemas below other companies' or applications' directories do not apply: each component that uses mConfig
    gets only its own schemas. When a configuration is opened and no schema is known for it, mConfig also looks for the
    file by its exact name, so a schema is found in a JAR built without directory entries too (where listing
    `.config/` finds nothing). Modules' own schemas are not found here; they are declared in the module descriptor.
2.  **Filesystem (Local Repository)**: Scanned in prioritized OS-specific locations to allow system-wide sharing and hardening. Schemas are stored under an app-scoped subdirectory:
    *   `[<company>/]<application>/<configName>.mconfig-schema.json`
    *   If company is blank/null/whitespace, the company segment is omitted (app-only paths).
    *   **Windows**: `%APPDATA%\mconfig\schemas`, `%PROGRAMDATA%\mconfig\schemas`.
    *   **Unix/Linux/Mac**: `~/.config/mconfig/schemas`, `/etc/mconfig/schemas`, `/usr/local/share/mconfig/schemas`.
3.  **Manual**: Provided via `ConfigFactoryBuilder.setSchemas()`.

### Precedence and Control
By default, schemas found in the filesystem take precedence over those found on the classpath. This allows administrators to override or harden configuration contracts without modifying the application binaries.

This behavior can be controlled via `ConfigFeature`:
*   `ALLOW_LOCAL_SCHEMA_OVERRIDE` (default `true`): Set to `false` to ignore filesystem schemas and lock the application to bundled contracts. Deprecated since 0.8.17: 0.9.6 replaces it with an allowlist of schema sources, 0.9.10 removes it. It keeps working until then.
*   `LOCAL_SCHEMA_DIRECTORY`: Can be used to specify a custom directory for schema discovery instead of the OS defaults.



## Developer Notes
For internals/parsing/validation details, see project `devdocs/config_schemas_internals.md` (not included in public docs).
