---
description: "Discover mConfig's core features—10-tier scope hierarchy, schema validation, secret handling, comment preservation—and real-world use cases."
---
# 1.2 Features and Use Cases

mConfig decouples your application code from configuration storage backends and file formats. It provides a structured, predictable way to resolve, validate, and manage configuration across platforms and deployment environments.

---

## Key Features

### 1. 10-Tier Scope Hierarchy
Configuration is resolved through a strict 10-tier precedence stack, ensuring predictable overrides from top-level enterprise policy down to bundled JAR defaults:
1. `POLICY` (Enforced enterprise/GPO settings)
2. `RUNTIME` (In-memory volatile overrides)
3. `SESSION` (Environment variables & CLI flags)
4. `USER` (Per-user configs: `~/.config/`, `%AppData%`)
5. `APPLICATION` (App-specific portable root)
6. `HOST` (System-wide configs: `/etc/opt/`, `%ProgramData%`, HKLM)
7. `CLUSTER` (Distributed systems: ZooKeeper)
8. `CLOUD` (Cloud providers & shared clusters)
9. `ORGANIZATION` (Organization-wide shared configs)
10. `PRODUCT` (Hardcoded defaults bundled in JAR)

*See [2.0 Scopes](20_scopes.md) and [2.2 Priorities and Hierarchies](22_priorities_and_hierarchies.md).*

### 2. Complete Storage & Format Decoupling
* **Storage Agnostic**: Read from local filesystems, JAR resources, environment variables, Windows Registry, HashiCorp Vault, AWS Secrets Manager, Kubernetes ConfigMaps & Secrets, mounted Secret volumes, and Apache ZooKeeper.
* **Format Agnostic**: Seamlessly parse Java Properties, JSON, JSON5, YAML, TOML, INI, and raw text/binary data without changing application code.
* **OS-Compliant Path Discovery**: Automatically discovers standard configuration directories across Linux (XDG), macOS (`~/Library/Preferences`), and Windows (`%AppData%`, `%ProgramData%`).

### 3. Comment & Structure Preservation
Unlike standard `java.util.Properties` or data-binding serializers that strip formatting on write, mConfig preserves comments, whitespace, and entry ordering when writing back `.properties`, INI, YAML, and TOML files.

*See [2.4 Comment Handling](24_comment_handling.md) and [3.1 Writing Configurations](31_writing_configurations.md).*

### 4. Contract-Driven Validation (Schemas)
Define expected keys, data types, default values, arity, regex patterns, and mandatory constraints centrally in `<config>.mconfig-schema.json`.
* Eliminates boilerplate manual parsing and fallback checks (`if (val == null) ...`) at call sites.
* Fails fast at startup (`validateAll()`) or on access (`ON_INVALID: FAIL`) when configuration values violate constraints.

*See [2.3 Configuration Schemas](23_configuration_schemas.md).*

### 5. Confidentiality & Secret Protection
* Native `getSecret()` returns memory-safe `SecretValue` handles with explicit wiping (`erase()`).
* Automatic redaction (`[REDACTED]`) in logs, diagnostic dumps, and CLI output prevents accidental credential leaks.
* Direct integration with HashiCorp Vault, AWS Secrets Manager, and Kubernetes Secrets.

*See [2.6 Secrets Concept](26_secrets_concept.md) and [3.6 Handling Secrets](35_handling_secrets.md).*

### 6. Live Updates & Hot Reloading
* Storage backends notify running configurations of changes on the fly.
* Applications can read fresh values on demand or listen to update events with `subscribeToUpdates()`.

*See [3.2 Updates](32_updates.md) and [3.5 Config Events](45_events.md).*

### 7. Hermetic Test Mode
* `setTestMode(true)` isolates test runs completely from host-level and user-level configuration files (`/etc`, `~/.config/`, Windows Registry).
* Supply mock environment variables with `setTestEnvironment(Map)` for reproducible CI/CD testing.

*See [1.5 Test Mode](15_test_mode.md).*

### 8. CLI & Diagnostic Tools
* Inspect value provenance with `mconfig <company>:<app>:<config> get <key> -v`.
* Live-tail active configuration changes and audit loaded layers.

*See [4.1 mConfig Tool](41_mconfig_tool.md).*

---

## Common Use Cases

| Use Case                            | How mConfig Solves It                                                                                                                                                                                                  |
|:------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Cross-Platform Desktop Apps**     | Resolves user preferences in `~/.config/` (Linux), `~/Library/Preferences` (macOS), or `%AppData%` (Windows), falling back to host-wide defaults in `/etc/opt/` or `%ProgramData%`.                                    |
| **Container & Cloud Deployments**   | Ships bundled defaults in JAR resources (`PRODUCT` scope) while allowing per-deployment overrides via environment variables (`<APP>_<CONFIG>_<KEY>`) or mounted Kubernetes ConfigMaps/Secrets without code changes.    |
| **Enterprise Policy Enforcement**   | Administrators enforce mandatory security settings (e.g., TLS endpoints, proxy rules, audit flags) via Windows GPO or `/etc/mconfig/policy` (`POLICY` scope) that cannot be overridden by user or application configs. |
| **Microservices & Dynamic Secrets** | Ingests database credentials and API tokens dynamically from HashiCorp Vault or AWS Secrets Manager with automatic log redaction and hot reload upon secret rotation.                                                  |
| **Reliable CI/CD & Unit Tests**     | Runs unit tests safely with `setTestMode(true)` so tests never read developer machines' local settings or contaminate host files.                                                                                      |
| **Interactive CLI & Admin Tools**   | Programmatically updates local configuration files while keeping comments, layout, and structure intact for human editors.                                                                                             |

---

## Next Steps

* **Getting Started**: Follow [1.3 Getting Started](13_getting_started.md) to add mConfig to your project.
* **Code Examples**: Explore copy-paste templates in [examples/snippets.md](https://github.com/meta-bit/mconfig/blob/master/examples/snippets.md).
* **Migration & Best Practices**: Learn how to replace ad-hoc config loading in [3.10 Better Practice: Replace This With That](38_code_improvements.md).
