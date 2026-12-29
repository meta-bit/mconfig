<!--
<script type="application/ld+json">
{
  "@context": "https://schema.org",
  "@type": "SoftwareSourceCode",
  "name": "mConfigSourceEnvVar",
  "description": "mConfig module for accessing environment variables and controlling library behavior at runtime. Supports secure wiping of environment overrides.",
  "programmingLanguage": {
    "@type": "ComputerLanguage",
    "name": "Java",
    "url": "https://www.java.com"
  },
  "isPartOf": {
    "@type": "SoftwareApplication",
    "name": "mConfig",
    "url": "https://github.com/meta-bit/mconfig"
  },
  "keywords": "environment-variables, runtime-control, debugging-tools, memory-safety"
}
</script>
-->

# mConfigSourceEnvVar

This is a mConfig module for accessing environment variables for configuration purposes.

The default naming scheme is `<application name>_<config name>_<config key>`.

The environment variable name is **converted to UPPER CASE** before lookup.
Within the config key, the hierarchy separator `/` is mapped to `_`,
and any literal `_` already in the key is doubled to `__`.

So for `ConfigFactoryBuilder.create("myco", "myapp")`, configuration `network`,
key `server/host`, the environment variable looked up is:

```
MYAPP_NETWORK_SERVER_HOST
```

A key with an underscore of its own, `max_connections`, is looked up as:

```
MYAPP_NETWORK_MAX__CONNECTIONS
```

Up to 0.8.16 the underscore was not doubled, contrary to this description, so `max_connections`
and `max/connections` shared one variable. Since 0.8.17 `MYAPP_NETWORK_MAX_CONNECTIONS` stands for
`max/connections` only. 0.8.17 logged a WARNING for a variable still in the old naming; since 0.9.0
there is no such notice, so rename such variables.

Limits of the mapping:

* Three or more underscores in a row are ambiguous: `a_/b` and `a/_b` both give `A___B`.
  Avoid key parts that start or end with an underscore.
* The variable name does not keep the case of the key. Lookup of `maxConnections` works;
  when keys are listed, it appears as `maxconnections`.
* Application and configuration name are put into the prefix as they are, in upper case.

Note that environment variables are case-sensitive on Linux and macOS:
a lowercase `myapp_network_server_host` will *not* be found there.

The ConfigScope the environment variables are seen in is `SESSION`.
(more specific than USER, so they can override USER settings.)
No code change is needed: with this module on the class or module path, the variables are read.
Within SESSION, a value put by code wins over environment variables, which win over SESSION files
(`./.config/<app>/` below the working directory); the order follows `STORAGE_TYPE_PRIORITIES`.

### Test mode

Environment variables are read in test mode too: the environment is set by whoever starts the tests,
such as a CI job or a container. A test can add its own with `ConfigFactoryBuilder.setTestEnvironment(Map)`
(variable name to value); these win over real variables of the same name, and are ignored outside test mode.

To keep the real environment (e.g. variables exported in a developer's shell) out of the tests, set
`ENVVAR_REAL_ENVIRONMENT_IN_TEST_MODE=false`: in code with
`setFeature(EnvVarFeatures.REAL_ENVIRONMENT_IN_TEST_MODE, false)`, or in the component's
`src/test/resources/.config/<company>/<app>/mconfig.properties`. Then only the variables from
`setTestEnvironment()` are read.

In test mode, the variables a configuration reads are named in an INFO line (names only, never values).

## How this compares to other conventions

There is no RFC or other standard for mapping configuration keys to environment variable names.
The only standard on the names themselves is POSIX
([IEEE 1003.1, Base Definitions, chapter 8](https://pubs.opengroup.org/onlinepubs/9699919799/basedefs/V1_chap08.html)):
portable names consist of upper-case letters, digits and `_`, and do not start with a digit.
Every tool maps its keys into that small alphabet in its own way. Three customs are common:

| Custom                                   | Rule                                                        | Examples                                                                                                                                                                                                                                                                         |
|:-----------------------------------------|:------------------------------------------------------------|:---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `_` separates, nothing is escaped        | every character outside the alphabet becomes `_` (or is dropped) | Spring Boot relaxed binding, [MicroProfile Config / Quarkus](https://quarkus.io/guides/config-reference), Grafana (`GF_...`)                                                                                                                                                     |
| `_` separates, a literal `_` is doubled  | separator becomes `_`, `_` becomes `__`                     | **mConfig**, [Elasticsearch](https://www.elastic.co/docs/deploy-manage/deploy/self-managed/install-elasticsearch-docker-configure) (`ES_SETTING_BOOTSTRAP_MEMORY__LOCK`), [Confluent Platform images](https://docs.confluent.io/platform/current/installation/docker/config-reference.html) |
| `__` separates, a single `_` is literal  | separator becomes `__`                                      | [.NET configuration](https://learn.microsoft.com/aspnet/core/fundamentals/configuration/) (`Logging__LogLevel__Default`), Airflow (`AIRFLOW__CORE__EXECUTOR`)                                                                                                                    |

What follows from this for mConfig:

* **Coming from .NET, Airflow or similar:** the double underscore means the opposite here.
  `MYAPP_NETWORK_DB__HOST` is the key `db_host`, not `db/host`; write `MYAPP_NETWORK_DB_HOST`
  for `db/host`.
* **Coming from Spring Boot or MicroProfile:** names for keys without an underscore look the
  same. A key with an underscore needs the doubled form, since mConfig keeps `db_host` and
  `db/host` apart.
* **Keys with `-` or `.`:** only `/` and `_` are mapped. Other characters go into the variable
  name as they are, so the variable for `server/read-timeout` is `MYAPP_NETWORK_SERVER_READ-TIMEOUT`.
  A POSIX shell cannot `export` such a name; `env`, Docker and Kubernetes (1.32 and later, by
  default) can set it. Prefer keys without these characters where environment variables are to
  override them.
* **Kubernetes service links:** unless the pod sets `enableServiceLinks: false`, Kubernetes puts
  variables such as `REDIS_SERVICE_HOST`, `REDIS_PORT` and `REDIS_PORT_6379_TCP_ADDR` into every
  container, for each Service of the namespace. An application whose name equals a Service name,
  with a configuration named `port` or `service`, would read them as configuration values.
  Choose different names, or switch the service links off.

## Security and Memory Safety

While environment variables are naturally persistent in the OS, the mConfig module provides **Memory Safety** within the JVM:

- **Explicit Wiping**: The module implements the `erase()` lifecycle. When the configuration handle is closed, the module clears its internal cache of environment overrides to minimize their presence in the JVM heap.
- **Redaction**: Environment variables marked as secrets in the Schema are automatically redacted in logs and diagnostic outputs.
- **Runtime Control Safety**: Features that allow runtime changes to mConfig operation (via `MCONFIG_RUNTIME_` variables) must be explicitly activated in code using `ALLOW_MCONFIG_RUNTIME_SETTINGS`.

-----

In addition to accessing environment variables,
this is a special module: It allows runtime changes to mConfig operation.
This makes it useful for debugging and development purposes;
but it could also be seen as a security risk. Because of this, you have to
activate the mConfig runtime changes feature explicitly with
`ALLOW_MCONFIG_RUNTIME_SETTINGS` set to `true`.

These settings start with "MCONFIG_RUNTIME_", and are:

* `MCONFIG_RUNTIME_DEBUG_LEVEL` with values `off|0`, `error|1`, `warn|2`, `info|3`, `debug|4`, `trace|5`,  
* `MCONFIG_RUNTIME_DEBUG_OUTPUT` with values `"stderr"`, `"stdout"`, `"quiet"`, `"file:"+path`;
`"syslog"` considered for future extension.
The file is appended to if it exists, created if not; a relative path is resolved against the working directory, and
the resolved path is logged. Since 0.9.2 a target that exists but is not a regular file (a directory, device or FIFO)
is refused; that, and a file that cannot be opened, is reported as a WARNING and another logger is used.
Internally, this is handled by `InternalLogger`.

* `MCONFIG_RUNTIME_DISABLE_MODULES` with a "," separated list of module IDs to disable.
if takes precedence over the module loading
* `MCONFIG_RUNTIME_MODULES` list which is a "," separated list of module IDs and/or
module file paths. @SECURITY adding modules at runtime is a security risk;
another feature which needs to be activated explicitly in code! (Not implemented yet)

### Facts from the environment (since 0.9.2)

With `ALLOW_MCONFIG_RUNTIME_SETTINGS` on, the operator can tell mConfig where it runs (`factory.getFacts()`):

| Variable              | Fact          |
|-----------------------|---------------|
| `MCONFIG_HOSTNAME`    | `host`        |
| `MCONFIG_ROLE`        | `role`        |
| `MCONFIG_CLUSTER`     | `cluster`     |
| `MCONFIG_ENVIRONMENT` | `environment` |

They count like `ConfigFactoryBuilder.setFact()`: asserted and `STABLE`, above what modules publish and what mConfig
detects. If code asserts the same fact with another value, the fact is conflicted (a WARNING; locations keyed by it are
skipped) rather than one of them winning silently. Without the setting, the variables are ignored. In test mode they
come from `setTestEnvironment()` like all others.

### Writing to Environment Variables
mConfig never writes environment variables: this module's layer is read-only, and writes pass it by.
Environment variables are considered a read-only configuration source for the process lifetime.

`put(key, value, ConfigScope.SESSION)` goes to another writable SESSION layer:

* a key that a writable SESSION file (`./.config/<app>/` below the working directory) already holds is
  updated **in that file**, in place. An environment variable for the same key still wins over it;
* any other key goes to the in-memory SESSION layer, which ranks above environment variables.

For an override from code that stays in memory and wins over environment variables, write to
`ConfigScope.RUNTIME` (the same in-place rule applies there, if a file from `FILES_ADDITIONAL_RUNTIME_DIRECTORIES`
holds the key).

```java
config.put("server/port", 8080, ConfigScope.RUNTIME);   // in memory only; wins over env vars and files
config.put("server/port", 8080, ConfigScope.SESSION);   // in memory, or into a SESSION file that holds the key
```

Uses `System.getenv()` and `System.getenv(name)`.