# mConfigSourceZooKeeper

<!--
<script type="application/ld+json">
{
  "@context": "https://schema.org",
  "@type": "SoftwareSourceCode",
  "name": "mConfigSourceZooKeeper",
  "description": "Experimental mConfig module providing an Apache ZooKeeper configuration storage. Supports real-time updates via watchers.",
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
  "keywords": "zookeeper, distributed-configuration, real-time-updates"
}
</script>
-->

> [!WARNING]
> This module is currently **EXPERIMENTAL**. The API and configuration structure may change in future releases. Feedback and bug reports are welcome.

This module provides an Apache ZooKeeper configuration storage for mConfig. It allows for hierarchical configuration management within a ZooKeeper cluster with real-time updates through watchers.

## Configuration

> Where these files go, with examples, and how they differ from `mconfig.properties`:
> [1.6 Configuring mConfig and its modules](../documentation/src/site/markdown/configuring-mconfig.md).

The module reads its connection settings from the application's configuration named `zookeeper` (changeable with `ZOOKEEPER_BOOTSTRAP_CONFIG_NAME`). It is an ordinary mConfig configuration of the application, resolved through the usual layers and storages within the scopes the module reads (PRODUCT, HOST, USER, APPLICATION): bundled defaults (`src/main/resources/.config/<company>/<application>/zookeeper.properties`), host- or user-wide files, other storages, and values the application stores there itself for later starts. It is *not* read from mConfig's internal `.config/metabit/mConfig/` namespace. Settings are read once, when the factory is built.

The module bundles the schema of this configuration (since 0.9.0): defaults and types below apply to every use of the configuration, also when it was renamed.

### Bootstrap configuration `zookeeper`

| Key                | Type   | Default    | Description                                                                         |
|--------------------|--------|------------|-------------------------------------------------------------------------------------|
| `connectString`    | STRING | -          | ZooKeeper connect string, e.g. `zk1:2181,zk2:2181`. Without it the storage stays inactive. |
| `rootPath`         | STRING | `/mconfig` | Root znode; CLUSTER reads `<rootPath>/cluster`, ORGANIZATION `<rootPath>/organization`. |
| `keyedLocations`   | BOOLEAN | `true`    | Read the nodes keyed by facts: `<rootPath>/hosts/<host>`, `/roles/<role>`, `/zones/<zone>` (since 0.9.2). |
| `sessionTimeoutMs` | NUMBER | `60000`    | Session timeout in milliseconds.                                                    |
| `retryBaseSleepMs` | NUMBER | `1000`     | Base sleep time of the exponential back-off retry policy, in milliseconds.          |
| `retryMaxRetries`  | NUMBER | `3`        | Maximum number of retries.                                                          |

Before 0.9.0 the keys carried a `zookeeper/` prefix (`zookeeper/connectString`), and the same values could also be set
as mConfig settings (`ZOOKEEPER_CONNECT_STRING`, `ZOOKEEPER_ROOT_PATH`, `ZOOKEEPER_SESSION_TIMEOUT_MS`,
`ZOOKEEPER_RETRY_BASE_SLEEP_MS`, `ZOOKEEPER_RETRY_MAX_RETRIES`). Both are gone: the keys have no prefix, and the
settings are removed.

### mConfig settings (features)

| Key                               | Type    | Default     | Description                                                       |
|-----------------------------------|---------|-------------|-------------------------------------------------------------------|
| `ZOOKEEPER_BOOTSTRAP_CONFIG_NAME` | STRING  | `zookeeper` | Name of the bootstrap configuration.                              |
| `ZOOKEEPER_BYPASS_TEST`           | BOOLEAN | `false`     | If true, allows the ZooKeeper storage to be active in `TEST_MODE`. |

## Precedence and Scope

The storage serves two scopes: `CLUSTER` (`<rootPath>/cluster/<config>`) and `ORGANIZATION`
(`<rootPath>/organization/<config>`). Each znode holds one configuration; content starting with `{` or `[` is read as
JSON, anything else as Java properties.

Since 0.9.2 it also reads nodes keyed by facts (`factory.getFacts()`), so one ensemble holds the configuration of many
hosts, roles and zones, each reading its own:

| Scope     | Node                                  | Fact                                                    |
|-----------|---------------------------------------|---------------------------------------------------------|
| `HOST`    | `<rootPath>/hosts/<host>/<config>`    | `host`: the full name and the short name, the full one ranking higher |
| `CLUSTER` | `<rootPath>/roles/<role>/<config>`    | `role`; ranks above `<rootPath>/cluster`                |
| `CLOUD`   | `<rootPath>/zones/<zone>/<config>`    | `zone`                                                  |

Node names are the facts' key forms: lower case, host-name characters only (`web01.example.com`, `web01`). A fact
nobody set or detected, or one in conflict, reads no node. The host is detected; role and zone come from code
(`ConfigFactoryBuilder.setFact(ConfigFactKey.ROLE, "billing")`), the component file (`facts/role=billing`), the
environment (`MCONFIG_ROLE`, if the application allows runtime settings) or other modules.

ZooKeeper is shared storage: a keyed node is written only if its fact is `STABLE`, i.e. asserted (code, `MCONFIG_*`).
A detected host name is `UNKNOWN`, so `put(..., HOST)` does not create `/hosts/<name>` for it; this keeps instances
that come and go from leaving nodes behind. Switch the keyed nodes off with `keyedLocations=false`.

1. **Scope Priority**: A value in a higher scope (e.g., `USER`) always overrides a value in a lower scope (e.g., `CLUSTER`).
2. **Storage Priority**: If two sources share a scope, mConfig ranks them by storage category and `STORAGE_TYPE_PRIORITIES`.

## Usage

Add the module as a dependency to your project; mConfig finds it through its module descriptor. Configure the
connection in the bootstrap configuration, e.g. `src/main/resources/.config/<company>/<application>/zookeeper.properties`:

```properties
connectString=zk1.internal:2181,zk2.internal:2181,zk3.internal:2181
rootPath=/apps/myApp
```

For detailed information on how mConfig resolves values across different storages and scopes, refer to the [mConfig Core documentation](../documentation/src/site/markdown/priorities-and-hierarchies.md).

## Security and Memory Safety

The ZooKeeper module adheres to mConfig's security standards for distributed environments:

- **Format detection**: the module looks at the first byte of the `byte[]` content (JSON or properties), without
  making a `String` of the whole content first.
- **Redaction**: Configuration entries marked as secrets in the Schema are automatically redacted in all logging and diagnostic outputs.

## Testing and Test Mode

By default, the ZooKeeper source is **disabled** when `ConfigFeature.TEST_MODE` is set to `true`. 
This prevents unit tests from accidentally connecting to real ZooKeeper clusters, 
which can cause slow timeouts or unintended side effects.

### Using Mocks in Tests

To use ZooKeeper in a test environment (e.g., with a mock cluster or a local container), you must:

1.  Enable test mode: `builder.setFeature(ConfigFeature.TEST_MODE, true)`
2.  Bypass the test safety check: `builder.setFeature(ZooKeeperFeatures.BYPASS_TEST, true)`
3.  Point to your test server with `connectString` in the test's bootstrap configuration, e.g.
    `src/test/resources/.config/<company>/<application>/zookeeper.properties`. The module's own tests use Curator's
    in-process `TestingServer` (`curator-test`), no container.

```java
ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "testApp")
    .setTestMode(true)
    .setFeature(ZooKeeperFeatures.BYPASS_TEST, true)
    .build();
```

## License

This module is licensed under the Apache License, Version 2.0 (see `LICENSE`). It depends on mConfig core, which has its own license (`mConfigCore/LICENSE.md`).
