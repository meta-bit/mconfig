---
description: "Configure mConfig settings via builder flags, mconfig.properties, or runtime overrides, and set up Vault, AWS, ZooKeeper, and K8s modules."
---
# 1.6 Configuring mConfig and its modules

Your application reads *its* configuration through mConfig; [Getting Started](getting-started.md) and
[Regular Use](regular-use.md) show how. This page is about the other side: how to configure **mConfig itself** and
its optional **modules** (Vault, AWS Secrets Manager, Kubernetes, ZooKeeper, …): which file, where it goes, what
goes into it.

The examples use the company `acme` and the application `shop`, i.e. a factory built with
`ConfigFactoryBuilder.create("acme", "shop")`.

## Three kinds of configuration

| Kind                                  | What it is for                                                                                       | Where it lives                                                                                                     | Example                                    |
|---------------------------------------|------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------|--------------------------------------------|
| **Your configuration**                | your application's own values                                                                        | `<config>.<ext>` in the usual locations ([Getting Started](getting-started.md#resource-placement-the-config-folder)) | `network.properties`: `server/port=8080`   |
| **mConfig settings** (features)       | how mConfig behaves: formats, logging, test mode, size limits, modules switched off                  | code (`setFeature()`), the component file `mconfig.properties`, runtime settings                                   | `FILES_MAX_SIZE=4194304`                   |
| **Module bootstrap configurations**   | a module's connection: server address, region, token file, paths                                     | an ordinary configuration of your application, named after the module: `vault`, `aws`, `zookeeper`, `kubernetes`   | `aws.properties`: `region=eu-central-1`    |

Rule of thumb: `mconfig.properties` holds only mConfig setting names, in upper case (`FILES_MAX_SIZE`,
`VAULT_BYPASS_TEST`). Settings of a module carry its prefix (`FILES_` for the filesystem module, `VAULT_`); in code
they are constants of the module's `…Features` class. A module's connection keys (`address`, `region`, `apiEndpoint`) never go there; they go into
the module's bootstrap configuration.

## mConfig settings

Three ways, highest precedence first:

1. **Code**, on the builder. Always wins.

   ```java
   ConfigFactory factory = ConfigFactoryBuilder.create("acme", "shop")
           .setFeature(ConfigFeature.EXCEPTION_WHEN_CONFIGURATION_NOT_FOUND, true)  // a core setting
           .setFeature(FilesystemFeatures.MAX_SIZE, 4 * 1024 * 1024)               // the filesystem module's
           .build();
   ```

2. **Runtime settings**: environment variables `MCONFIG_RUNTIME_…` and system properties, for a few settings
   (debug level, test mode, disabled modules, file size limit). Read only if the application allows it in code
   (`ALLOW_MCONFIG_RUNTIME_SETTINGS`); see [Runtime overrides](config-features.md#runtime-overrides).

3. **The component file**, a class-path resource of your application:

   ```
   src/main/resources/.config/acme/shop/mconfig.properties
   ```

   ```properties
   # mConfig settings for the factories of acme/shop only
   FILE_FORMAT_READING_PRIORITIES=YAML,properties
   DISABLED_MODULE_IDS=source-winregistry
   VAULT_BOOTSTRAP_CONFIG_NAME=vault-prod
   ```

   Keys are setting names, values strings, lists comma-separated. The file applies only to factories with this
   company and application name, so a library using mConfig under its own name keeps its own settings. It is read
   from the class path only, not from `/etc` or the home directory.

Some settings can only be set in code (e.g. `ALLOW_MCONFIG_RUNTIME_SETTINGS`), and some limits may only be lowered
from outside code (`FILES_MAX_SIZE`). Details, and every setting: [Config Features](config-features.md).

## Module bootstrap configurations

A module that talks to an external system reads its connection settings from a configuration of **your
application**, named after the module:

| Module                                                       | Configuration (rename with)                       | Keys (module README)                                       |
|--------------------------------------------------------------|---------------------------------------------------|------------------------------------------------------------|
| Vault (`mConfigSourceVault`)                                 | `vault` (`VAULT_BOOTSTRAP_CONFIG_NAME`)           | `address`, `engine`, `auth/kubernetes/role`, …             |
| AWS Secrets Manager (`mConfigSourceAwsSecretsManager`)       | `aws` (`AWS_SECRETS_BOOTSTRAP_CONFIG_NAME`)       | `region`, `pollIntervalMs`                                 |
| ZooKeeper (`mConfigSourceZooKeeper`)                         | `zookeeper` (`ZOOKEEPER_BOOTSTRAP_CONFIG_NAME`)   | `connectString`, `rootPath`, …                             |
| Kubernetes (`mConfigSourceKubernetes`, `…KubernetesFabric8`) | `kubernetes` (`KUBERNETES_BOOTSTRAP_CONFIG_NAME`) | `apiEndpoint`, `namespace`, `configDirs`, `secretsDirs`, … |

It is an ordinary mConfig configuration: any format mConfig reads (`aws.properties`, `aws.yaml`, …), resolved
through the usual scopes, so a host-wide file can set the region for every user and a bundled file can carry your
defaults. Each module bundles a schema for it with types and defaults: set only what differs. Keys have no module
prefix, use `/` for groups and camelCase (`auth/kubernetes/tokenPath`, `pollIntervalMs`).

**Where the files go.** The module reads its bootstrap configuration once, when the factory is built, and only
from some scopes, so it never depends on a source that is not running yet:

| Scope                 | Example location (`acme`/`shop`)                                                                 | Vault, AWS, ZooKeeper | Kubernetes |
|-----------------------|--------------------------------------------------------------------------------------------------|:---------------------:|:----------:|
| PRODUCT (bundled)     | `src/main/resources/.config/acme/shop/aws.properties` (in your JAR)                              | yes                   | yes        |
| HOST                  | Linux `/etc/opt/acme/shop/`, Windows `%ProgramData%\acme\shop\`                                  | yes                   | yes        |
| USER                  | Linux `~/.config/acme/shop/`, Windows `%AppData%\acme\shop\`                                     | yes                   | yes        |
| APPLICATION           | next to the application (Windows, macOS)                                                         | yes                   | yes        |
| SESSION               | environment variables (`SHOP_KUBERNETES_NAMESPACE`), `./.config/shop/`                           | no                    | yes        |
| RUNTIME               | in-memory overrides from code                                                                    | no                    | yes        |

All paths per operating system: [Filesystem search paths](how-it-works.md#filesystem-search-paths-fileconfigstorage).
Kubernetes reads SESSION as well because in a pod the environment is deployment configuration set by the pod spec.

**Examples**

AWS Secrets Manager
```properties
# /etc/opt/acme/shop/aws.properties: one region for every user of this host
region=eu-central-1
```

HashiCorp Vault
```properties
# src/main/resources/.config/acme/shop/vault.properties: bundled default
address=https://vault.internal.example:8443
auth/kubernetes/role=shop
```

Kubernetes
```bash
# Kubernetes, in the pod spec: <APP>_<CONFIG>_<KEY>, '/' as '_', upper case (needs mconfigsourceenvvar)
SHOP_KUBERNETES_NAMESPACE=team-a
SHOP_KUBERNETES_SERVICEACCOUNT_TOKENPATH=/var/run/secrets/tokens/shop
```

**Sources added in code.** `VaultSource`, `AwsSource` and similar builders add a source with
`ConfigFactoryBuilder.addSource()`. What you give there (`AwsSource.inRegion("eu-west-1")`) applies to that source;
everything else still comes from the bootstrap configuration.

**Module-wide switches** are mConfig settings, not bootstrap keys: the configuration name, `…_BYPASS_TEST`, size
limits. They go into code or the component file ([mConfig settings](#mconfig-settings)).

## Did it take effect?

The [`mconfig` tool](mconfig-tool.md) answers this without writing code:

```bash
mconfig search-paths acme:shop        # where mConfig looks for files, per scope
mconfig modules acme:shop             # which modules are active, and why one is not
mconfig acme:shop:aws show -v         # the bootstrap configuration as resolved, with the source of each value
```

`show` lists every scope; the module itself reads only those in the table above. Compare the key names with the
module's README: they are case-sensitive.
