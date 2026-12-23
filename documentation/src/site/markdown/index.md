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
The [mConfig Tool](41_mconfig_tool.md) is a powerful companion for exploring and managing these configurations from the command line.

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

**Quick Start**: [What is mConfig?](11_what_is_mconfig.md) → [Getting Started](13_getting_started.md)

**Architecture**: [Design Consolidated](44_design_consolidated.md)

## Part 1: Introduction & Basics
- [1.1 What is mConfig?](11_what_is_mconfig.md)
- [1.2 Features and Use Cases](12_features_and_use_cases.md)
- [1.3 Getting Started](13_getting_started.md)
- [1.4 Regular Use](14_regular_use.md)
- [1.5 Test Mode](15_test_mode.md)
- [1.6 Configuring mConfig and its Modules](16_configuring_mconfig.md)

## Part 2: Core Concepts
- [2.0 Scopes](20_scopes.md)
- [2.1 How it Works](21_how_it_works.md)
- [2.2 Priorities and Hierarchies](22_priorities_and_hierarchies.md)
- [2.3 Configuration Schemas](23_configuration_schemas.md)
- [2.4 Comment Handling](24_comment_handling.md)
- [2.5 Config Features](25_config_features.md)
- [2.6 Secrets Concept](26_secrets_concept.md)

## Part 3: Advanced Topics
- [3.1 Writing Configurations](31_writing_configurations.md)
- [3.2 Updates](32_updates.md)
- [3.3 Getting Information](33_getting_information.md)
- [3.4 Definitions and Valid Values](34_definitions_and_valid_values.md)
- [3.5 Config Events](45_events.md)
- [3.6 Handling Secrets](35_handling_secrets.md)
- [3.7 Windows Registry Access](36_windows_registry.md)
- [3.8 Extensions and Advanced Use](37_extensions_and_advanced_use.md)
- [3.9 Utilities and Adapters](39_utilities_and_adapters.md)
- [3.10 Better Practice: Replace This With That](38_code_improvements.md)
- [3.11 Experimental POJO Mapping](https://github.com/meta-bit/mconfig/blob/master/mConfigMapper/README.md)

## Part 4: Reference
- [4.1 mConfig Tool](41_mconfig_tool.md)
- [4.2 Logging](42_logging.md)
- [4.3 FAQ](43_faq.md)
- [4.4 Design Consolidated](44_design_consolidated.md)
- [4.5 Versions](46_versions.md)
- [4.6 Glossary](47_glossary.md)
- [4.7 Snippets Reference](snippets.md) (code templates to copy: [examples/snippets.md](https://github.com/meta-bit/mconfig/blob/master/examples/snippets.md))
- [4.8 Migrating to 0.9](48_migrating_to_0_9.md)
- [Examples](examples/index.md)

## Part 5: Project
- [5.1 Contributing](50_contributing.md)
- [5.2 Legal](51_legal.md)
- [5.3 AI Guidance (Notes for Code-Generating Tools)](52_ai_guidance.md)
- [5.4 Links and References](53_links.md)
