---
description: "Official documentation for mConfig, a modular Java configuration library with hierarchical scopes, schema validation, and CLI tools."
---
# mConfig Documentation

<!--
<script type="application/ld+json">
{
  "@context": "https://schema.org",
  "@type": "WebPage",
  "name": "mConfig Documentation",
  "description": "Comprehensive documentation for mConfig, a modular Java library for unified, portable configuration management.",
  "breadcrumb": "Home > Documentation",
  "mainEntity": {
    "@type": "SoftwareSourceCode",
    "name": "mConfig",
    "description": "A 10-tier hierarchical configuration architecture and Java library.",
    "url": "https://github.com/meta-bit/mconfig"
  }
}
</script>
-->

mConfig is a modular Java library for unified, portable configuration management. It abstracts OS-specific locations (e.g., `~/.config/`, `/etc/`, Windows Registry), multiple sources (files, env vars, JAR resources, ZooKeeper), and formats (JSON, YAML, TOML, Properties, etc.).
The [mConfig Tool](mconfig-tool.md) is a powerful companion for exploring and managing these configurations from the command line.

**Core Principle**: Layered resolution stack prioritizes scopes (highest first):

```mermaid
graph LR
  POLICY[POLICY<br/>Enforced/GPO] --> RUNTIME[RUNTIME<br/>Volatile RAM]
  RUNTIME --> SESSION[SESSION<br/>Env/CLI]
  SESSION --> USER[USER<br/>~/.config/]
  USER --> APPLICATION[APPLICATION<br/>Portable/Install]
  APPLICATION --> HOST[HOST<br/>/etc/, HKLM]
  HOST --> CLUSTER[CLUSTER<br/>ZK/Networks]
  CLUSTER --> CLOUD[CLOUD<br/>Providers]
  CLOUD --> ORGANIZATION[ORGANIZATION<br/>Licensee]
  ORGANIZATION --> PRODUCT[PRODUCT<br/>JAR Defaults]

  classDef high fill:#ff9999
  class POLICY,RUNTIME high
```

Ties within scope: Later-added > earlier; storage prio: RAM > secrets > files > registry > JAR.

**Quick Start**: [What is mConfig?](what-is-mconfig.md) → [Getting Started](getting-started.md)

**Architecture**: [Design Consolidated](design.md)

## Part 1: Introduction & Basics
- [1.1 What is mConfig?](what-is-mconfig.md)
- [1.2 Features and Use Cases](features-and-use-cases.md)
- [1.3 Getting Started](getting-started.md)
- [1.4 Regular Use](regular-use.md)
- [1.5 Test Mode](test-mode.md)
- [1.6 Configuring mConfig and its Modules](configuring-mconfig.md)

## Part 2: Core Concepts
- [2.1 Scopes](scopes.md)
- [2.2 How it Works](how-it-works.md)
- [2.3 Priorities and Hierarchies](priorities-and-hierarchies.md)
- [2.4 Configuration Schemas](configuration-schemas.md)
- [2.5 Secrets Concept](secrets-concept.md)
- [2.6 Security Model](security-model.md)
- [2.7 Context Facts](context-facts.md)
- [2.8 Design Consolidated](design.md)

## Part 3: Using mConfig
- [3.1 Writing Configurations](writing-configurations.md)
- [3.2 Comment Handling](comment-handling.md)
- [3.3 Updates](updates.md)
- [3.4 Config Events](config-events.md)
- [3.5 Getting Information](getting-information.md)
- [3.6 Logging](logging.md)
- [3.7 Handling Secrets](handling-secrets.md)
- [3.8 Windows Registry Access](windows-registry.md)
- [3.9 Utilities and Adapters](utilities-and-adapters.md)
- [3.10 Extensions and Advanced Use](extensions-and-advanced-use.md)
- [3.11 Better Practice: Replace This With That](code-improvements.md)
- [3.12 Experimental POJO Mapping](https://github.com/meta-bit/mconfig/blob/master/mConfigMapper/README.md)

## Examples
- [Examples](examples/index.md)

## Part 4: Reference
- [4.1 mConfig Tool](mconfig-tool.md)
- [4.2 Config Features](config-features.md)
- [4.3 API Quick Reference](api-quick-reference.md) (code templates to copy: [examples/snippets.md](https://github.com/meta-bit/mconfig/blob/master/examples/snippets.md))
- [4.4 Definitions and Valid Values](definitions-and-valid-values.md)
- [4.5 Glossary](glossary.md)
- [4.6 FAQ](faq.md)

## Part 5: Versions and Upgrades
- [5.1 Versions](versions.md)
- [5.2 Migrating to 0.9](migrating-to-0-9.md)

## Part 6: Project
- [6.1 Contributing](contributing.md)
- [6.2 Legal](legal.md)
- [6.3 AI Guidance (Notes for Code-Generating Tools)](ai-guidance.md)
- [6.4 Links and References](links.md)
