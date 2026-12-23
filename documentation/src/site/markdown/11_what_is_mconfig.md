---
description: "Learn how mConfig abstracts OS-specific config paths, file formats, environment variables, and secret stores in modular Java apps."
---
# 1.1 What is mConfig?

**mConfig** is a modular, 10-tier hierarchical configuration architecture and Java library. It unifies configuration access across platforms and deployment environments without requiring application code to know the location or format settings are stored in.

## Key Capabilities

* **10-Tier Scope Hierarchy**: Strict, predictable precedence from top-level enterprise constraints down to bundled defaults (`POLICY` > `RUNTIME` > `SESSION` > `USER` > `APPLICATION` > `HOST` > `CLUSTER` > `CLOUD` > `ORGANIZATION` > `PRODUCT`).
* **Decoupled Architecture**: Strictly separates **Storages** (where configuration resides) from **Formats** (how data is parsed).
* **Storage Agnostic**: Supports local filesystem (XDG paths, `%AppData%`, `%ProgramData%`, `/etc/opt/`), classpath/JAR resources, environment variables, Windows Registry, HashiCorp Vault, AWS Secrets Manager, Kubernetes ConfigMaps & Secrets, mounted Secret volumes, and Apache ZooKeeper.
* **Format Agnostic**: Supports Java Properties, JSON, JSON5, YAML, TOML, INI, and raw text or binary data.
* **Comment & Structure Preservation**: Preserves user comments and entry order when writing `.properties`, INI, YAML, or TOML files.
* **Type-Safe Schemas**: Optional `<config>.mconfig-schema.json` contracts enforce types, validation patterns, defaults, arity, and mandatory flags centrally.
* **First-Class Secrets**: Automatic redaction (`[REDACTED]`) in logs and diagnostics, and memory-safe secret values (`getSecret()`).
* **Test Isolation**: Built-in test mode (`setTestMode(true)`) ensures unit and CI/CD tests never touch real host or user configuration files.

## Minimal Example

The standard way to bootstrap mConfig is via `ConfigFactoryBuilder`:

```java
try (ConfigFactory factory = ConfigFactoryBuilder.create("myCompany", "myApp").build())
    {
    Configuration config = factory.getConfig("network");

    String host = config.getString("server/host");
    int    port = config.getInteger("server/port");
    }
```

*Note: Use `/` as the separator for hierarchical keys (`server/port`).*

For quick prototyping, scripts, or single-line lookup, `ConfigUtil.quickConfig` is also available:

```java
Configuration config = ConfigUtil.quickConfig("myCompany", "myApp", "network");
int port = config.getInteger("server/port");
```

## Getting Started

* **Quick Start Guide**: Follow [1.3 Getting Started](13_getting_started.md) for build dependencies, resource placement in `.config/`, and starter templates.
* **Ready-to-Use Starters**: Clone minimal zero-config boilerplates for Maven, Gradle, or JPMS from [examples/starters](https://github.com/meta-bit/mconfig/blob/master/examples/starters/README.md).
* **Code Snippets**: Find copy-paste templates for common tasks (environment overrides, hot-reload, secrets, tests) in [examples/snippets.md](https://github.com/meta-bit/mconfig/blob/master/examples/snippets.md).

## Status & Licensing

* **Status**: mConfig is active and production-ready as of version 0.9.x, with API finalization targeted for 1.0.0.
* **License**: Provided free of charge for both private and commercial use under the [Polyform Shield License 1.0.0](https://polyformproject.org/licenses/shield/1.0.0/) with a commercial redistribution grant, transitioning to the Apache License 2.0 upon release 1.0.0 (see [5.2 Legal](51_legal.md) and the `LICENSE` file for details).

## Citing mConfig

If you use mConfig in research or technical documentation, please cite it as:

> metabit JWilkes. mConfig: Unified Configuration Access (2002–present). Available at: https://metabit.org

```bibtex
@misc{mConfig,
    author = { J.Wilkes, metabit },
    title  = {mConfig: Unified Configuration Access},
    year   = {2026},
    url    = {https://metabit.org/}
}
```
